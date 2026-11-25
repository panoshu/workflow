package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdGenerationException;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcSegmentAllocatorTest {

  private static final String URL = "jdbc:h2:mem:segment_allocator;MODE=MySQL;DB_CLOSE_DELAY=-1";
  private static JdbcDataSource dataSource;
  private static JdbcClient jdbcClient;
  private static JdbcSegmentAllocator allocator;

  @BeforeAll
  static void setUpDatabase() throws SQLException {
    dataSource = new JdbcDataSource();
    dataSource.setURL(URL);
    jdbcClient = JdbcClient.create(dataSource);
    allocator = new JdbcSegmentAllocator(jdbcClient,
        new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    createTable();
  }

  private static void createTable() throws SQLException {
    try (Connection connection = dataSource.getConnection();
         Statement statement = connection.createStatement()) {
      statement.execute("DROP TABLE IF EXISTS t_id_generator");
      statement.execute("""
          CREATE TABLE t_id_generator (
            seq_key VARCHAR(64) NOT NULL PRIMARY KEY,
            max_id BIGINT NOT NULL DEFAULT 0,
            step INT NOT NULL,
            create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
    }
  }

  private static long storedMaxId(String seqKey) {
    return jdbcClient.sql("SELECT max_id FROM t_id_generator WHERE seq_key = :seqKey")
        .param("seqKey", seqKey)
        .query(Long.class)
        .single();
  }

  @Test
  void firstAllocationReturnsStepAndSubsequentCallsAdvance() {
    assertThat(allocator.nextMaxId("order", 100)).isEqualTo(100);
    assertThat(allocator.nextMaxId("order", 100)).isEqualTo(200);
    assertThat(storedMaxId("order")).isEqualTo(200);
  }

  @Test
  void distinctKeysAllocateIndependentSequences() {
    assertThat(allocator.nextMaxId("payment", 50)).isEqualTo(50);
    assertThat(allocator.nextMaxId("refund", 50)).isEqualTo(50);
    assertThat(allocator.nextMaxId("payment", 50)).isEqualTo(100);
    assertThat(storedMaxId("refund")).isEqualTo(50);
  }

  @Test
  void stepMismatchWithStoredRowIsRejected() {
    allocator.nextMaxId("mismatch", 100);
    // 行内 step 已固定为 100，换一个步长取段时 UPDATE 匹配不到行，应给出步长不一致错误。
    assertThatThrownBy(() -> allocator.nextMaxId("mismatch", 30))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(SegmentIdErrors.ID_STEP_MISMATCH.code()));
  }

  @Test
  void exhaustedSequenceIsRejected() throws SQLException {
    try (Connection connection = dataSource.getConnection();
         Statement statement = connection.createStatement()) {
      statement.execute(
          "INSERT INTO t_id_generator (seq_key, max_id, step) VALUES ('exhausted', 9223372036854775807, 100)");
    }
    assertThatThrownBy(() -> allocator.nextMaxId("exhausted", 100))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(SegmentIdErrors.ID_SEGMENT_EXHAUSTED.code()));
  }

  @Test
  void invalidArgumentsAreRejected() {
    assertThatThrownBy(() -> allocator.nextMaxId(null, 10)).isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> allocator.nextMaxId(" ", 10)).isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> allocator.nextMaxId("k".repeat(65), 10)).isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> allocator.nextMaxId("order", 0)).isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> allocator.nextMaxId("order", -1)).isInstanceOf(IdGenerationException.class);
  }
}
