package com.alpha.file.infrastructure.repository;

import com.alpha.core.exception.SystemException;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FileUsage;
import com.alpha.file.domain.model.FormParseTask;
import com.alpha.file.domain.model.SplitFileInfo;
import com.alpha.file.domain.port.FileObjectRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 基于 JdbcClient 的文件元数据、解析任务与传输审计仓储实现。
 */
@Repository
public class JdbcFileObjectRepository implements FileObjectRepository {

  private final JdbcClient jdbcClient;
  private final ObjectMapper objectMapper;

  public JdbcFileObjectRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
    this.jdbcClient = jdbcClient;
    this.objectMapper = objectMapper;
  }

  @Override
  public void save(FileObject fileObject) {
    String sql = """
        INSERT INTO file_object
          (file_id, storage_key, original_filename, content_type, file_size, sha256,
           file_usage, biz_type, biz_context_json, uploaded_by,
           parent_file_id, replaces_file_id, version_no, created_at)
        VALUES
          (:fileId, :storageKey, :originalFilename, :contentType, :fileSize, :sha256,
           :fileUsage, :bizType, :bizContextJson, :uploadedBy,
           :parentFileId, :replacesFileId, :versionNo, :createdAt)
        """;
    jdbcClient.sql(sql)
        .param("fileId", fileObject.id().value())
        .param("storageKey", fileObject.storageKey())
        .param("originalFilename", fileObject.originalFilename())
        .param("contentType", fileObject.contentType())
        .param("fileSize", fileObject.size())
        .param("sha256", fileObject.sha256())
        .param("fileUsage", fileObject.usage().name())
        .param("bizType", fileObject.bizType())
        .param("bizContextJson", toJson(fileObject.bizContext()))
        .param("uploadedBy", fileObject.uploadedBy())
        .param("parentFileId", fileObject.parentFileId())
        .param("replacesFileId", fileObject.replacesFileId())
        .param("versionNo", fileObject.versionNo())
        .param("createdAt", Timestamp.from(fileObject.createdAt()))
        .update();
  }

  @Override
  public Optional<FileObject> findById(FileId fileId) {
    String sql = """
        SELECT file_id, storage_key, original_filename, content_type, file_size, sha256,
               file_usage, biz_type, biz_context_json, uploaded_by,
               parent_file_id, replaces_file_id, version_no, created_at
        FROM file_object
        WHERE file_id = :fileId
        """;
    return jdbcClient.sql(sql)
        .param("fileId", fileId.value())
        .query((rs, rowNum) -> mapFileObject(rs))
        .optional();
  }

  @Override
  public Optional<FileObject> findFirstBySha256(String sha256) {
    if (sha256 == null || sha256.isBlank()) {
      return Optional.empty();
    }
    String sql = """
        SELECT file_id, storage_key, original_filename, content_type, file_size, sha256,
               file_usage, biz_type, biz_context_json, uploaded_by,
               parent_file_id, replaces_file_id, version_no, created_at
        FROM file_object
        WHERE sha256 = :sha
        ORDER BY created_at ASC
        LIMIT 1
        """;
    return jdbcClient.sql(sql)
        .param("sha", sha256)
        .query((rs, rowNum) -> mapFileObject(rs))
        .optional();
  }

  @Override
  public void saveParseTask(FormParseTask task) {
    jdbcClient.sql("""
        INSERT INTO file_parse_task
          (file_id, biz_type, parse_status, total_rows, error_count, split_count,
           error_report_file_id, error_message, started_at, finished_at)
        VALUES (:fid, :bt, :st, :tr, :ec, :sc, :errFid, :errMsg, :sa, :fa)
        ON DUPLICATE KEY UPDATE
          parse_status = VALUES(parse_status),
          total_rows = VALUES(total_rows),
          error_count = VALUES(error_count),
          split_count = VALUES(split_count),
          error_report_file_id = VALUES(error_report_file_id),
          error_message = VALUES(error_message),
          finished_at = VALUES(finished_at)
        """)
        .param("fid", task.fileId())
        .param("bt", task.bizType())
        .param("st", task.parseStatus())
        .param("tr", task.totalRows())
        .param("ec", task.errorCount())
        .param("sc", task.splitCount())
        .param("errFid", task.errorReportFileId())
        .param("errMsg", task.errorMessage())
        .param("sa", task.startedAt() != null ? Timestamp.from(task.startedAt()) : null)
        .param("fa", task.finishedAt() != null ? Timestamp.from(task.finishedAt()) : null)
        .update();

    if (task.splits() != null && !task.splits().isEmpty()) {
      jdbcClient.sql("DELETE FROM file_parse_split WHERE source_file_id = :fid")
          .param("fid", task.fileId())
          .update();
      for (SplitFileInfo s : task.splits()) {
        jdbcClient.sql("""
            INSERT INTO file_parse_split (source_file_id, split_key, split_file_id, row_count, error_count)
            VALUES (:src, :sk, :sf, :rc, :ec)
            """)
            .param("src", task.fileId())
            .param("sk", s.splitKey())
            .param("sf", s.parsedDataFileId())
            .param("rc", s.rowCount())
            .param("ec", s.errorCount())
            .update();
      }
    }
  }

  @Override
  public Optional<FormParseTask> findParseTask(String fileId) {
    return jdbcClient.sql("""
        SELECT file_id, biz_type, parse_status, total_rows, error_count, split_count,
               error_report_file_id, error_message, started_at, finished_at
        FROM file_parse_task
        WHERE file_id = :fid
        """)
        .param("fid", fileId)
        .query((rs, n) -> {
          List<SplitFileInfo> splits = jdbcClient.sql("""
              SELECT split_key, split_file_id, row_count, error_count
              FROM file_parse_split
              WHERE source_file_id = :fid
              ORDER BY id ASC
              """)
              .param("fid", fileId)
              .query((srs, sn) -> new SplitFileInfo(
                  srs.getString("split_key"),
                  srs.getString("split_file_id"),
                  srs.getInt("row_count"),
                  srs.getInt("error_count")))
              .list();
          Timestamp sa = rs.getTimestamp("started_at");
          Timestamp fa = rs.getTimestamp("finished_at");
          return new FormParseTask(
              rs.getString("file_id"),
              rs.getString("biz_type"),
              rs.getString("parse_status"),
              rs.getInt("total_rows"),
              rs.getInt("error_count"),
              rs.getInt("split_count"),
              rs.getString("error_report_file_id"),
              rs.getString("error_message"),
              sa != null ? sa.toInstant() : null,
              fa != null ? fa.toInstant() : null,
              splits);
        })
        .optional();
  }

  @Override
  public void recordTransferAudit(String fileId, String action, String operatorId, boolean dedupHit) {
    jdbcClient.sql("""
        INSERT INTO file_transfer_audit (file_id, action, operator_id, dedup_hit)
        VALUES (:fid, :act, :op, :dedup)
        """)
        .param("fid", fileId)
        .param("act", action)
        .param("op", operatorId)
        .param("dedup", dedupHit)
        .update();
  }

  private FileObject mapFileObject(ResultSet rs) throws SQLException {
    return FileObject.reconstitute(
        new FileId(rs.getString("file_id")),
        rs.getString("storage_key"),
        rs.getString("original_filename"),
        rs.getString("content_type"),
        rs.getLong("file_size"),
        rs.getString("sha256"),
        FileUsage.valueOf(rs.getString("file_usage")),
        rs.getString("biz_type"),
        fromJson(rs.getString("biz_context_json")),
        rs.getString("uploaded_by"),
        rs.getString("parent_file_id"),
        rs.getString("replaces_file_id"),
        rs.getInt("version_no"),
        rs.getTimestamp("created_at").toInstant());
  }

  private String toJson(Map<String, String> map) {
    try {
      return objectMapper.writeValueAsString(map == null ? Map.of() : map);
    } catch (Exception ex) {
      throw new SystemException(FileError.SERIALIZATION_FAILED, ex);
    }
  }

  private Map<String, String> fromJson(String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      return objectMapper.readValue(json, new TypeReference<>() {
      });
    } catch (Exception ex) {
      throw new SystemException(FileError.SERIALIZATION_FAILED, ex);
    }
  }
}
