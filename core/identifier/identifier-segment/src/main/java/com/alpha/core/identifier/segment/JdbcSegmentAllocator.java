package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdErrors;
import com.alpha.core.identifier.api.IdGenerationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

/**
 * MySQL/InnoDB segment allocator using an atomic row increment.
 */
public class JdbcSegmentAllocator implements SegmentAllocator {
  private static final long MAX_ID = Long.MAX_VALUE;

  private static final String ENSURE_ROW_SQL = """
      INSERT INTO t_id_generator (seq_key, max_id, step, create_time, update_time)
      VALUES (:seqKey, 0, :step, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
      ON DUPLICATE KEY UPDATE seq_key = seq_key
      """;

  private static final String ALLOCATE_SQL = """
      UPDATE t_id_generator
      SET max_id = max_id + step, update_time = CURRENT_TIMESTAMP
      WHERE seq_key = :seqKey
        AND step = :step
        AND max_id <= :maxId
      """;

  private static final String SELECT_MAX_ID_SQL = """
      SELECT max_id FROM t_id_generator WHERE seq_key = :seqKey
      """;

  private static final String SELECT_STATE_SQL = """
      SELECT max_id, step FROM t_id_generator WHERE seq_key = :seqKey
      """;

  private final JdbcClient jdbcClient;
  private final TransactionTemplate transactionTemplate;

  public JdbcSegmentAllocator(JdbcClient jdbcClient, TransactionTemplate transactionTemplate) {
    this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
    this.transactionTemplate = Objects.requireNonNull(transactionTemplate, "transactionTemplate");
  }

  @Override
  public long nextMaxId(String seqKey, int requestedStep) {
    if (seqKey == null || seqKey.isBlank() || seqKey.length() > 64 || requestedStep <= 0) {
      throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
          .withLogDetail("号段 seq_key 非法（为空或超过 64 字符）或步长 <= 0")
          .withContext("seqKey", seqKey)
          .withContext("requestedStep", requestedStep);
    }

    Long allocated = transactionTemplate.execute(status -> {
      jdbcClient.sql(ENSURE_ROW_SQL)
          .param("seqKey", seqKey)
          .param("step", requestedStep)
          .update();

      int updated = jdbcClient.sql(ALLOCATE_SQL)
          .param("seqKey", seqKey)
          .param("step", requestedStep)
          .param("maxId", MAX_ID - requestedStep)
          .update();

      if (updated != 1) {
        verifyFailure(seqKey, requestedStep);
        throw new IdGenerationException(SegmentIdErrors.ID_SEGMENT_EXHAUSTED);
      }

      // Same transaction/connection: read our own UPDATE result before another allocator can commit.
      return jdbcClient.sql(SELECT_MAX_ID_SQL)
          .param("seqKey", seqKey)
          .query(Long.class)
          .single();
    });

    if (allocated == null) {
      throw new IdGenerationException(SegmentIdErrors.ID_SEGMENT_EXHAUSTED);
    }
    return allocated;
  }

  private void verifyFailure(String seqKey, int requestedStep) {
    var state = jdbcClient.sql(SELECT_STATE_SQL)
        .param("seqKey", seqKey)
        .query((rs, rowNum) -> new SequenceState(rs.getLong("max_id"), rs.getInt("step")))
        .optional()
        .orElseThrow(() -> new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
            .withLogDetail("号段 seq_key 不存在")
            .withContext("seqKey", seqKey));

    if (state.step() != requestedStep) {
      throw new IdGenerationException(SegmentIdErrors.ID_STEP_MISMATCH)
          .withLogDetail("号段 seq_key 步长不匹配")
          .withContext("seqKey", seqKey)
          .withContext("dbStep", state.step())
          .withContext("requestedStep", requestedStep);
    }
    throw new IdGenerationException(SegmentIdErrors.ID_SEGMENT_EXHAUSTED)
        .withLogDetail("号段 seq_key 已耗尽")
        .withContext("seqKey", seqKey);
  }

  private record SequenceState(long maxId, int step) {
  }
}
