package com.alpha.file.infrastructure.repository;

import com.alpha.core.exception.SystemException;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FileUsage;
import com.alpha.file.domain.port.FileObjectRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Map;
import java.util.Optional;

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
           file_usage, biz_type, biz_context_json, uploaded_by, created_at)
        VALUES
          (:fileId, :storageKey, :originalFilename, :contentType, :fileSize, :sha256,
           :fileUsage, :bizType, :bizContextJson, :uploadedBy, :createdAt)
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
        .param("createdAt", Timestamp.from(fileObject.createdAt()))
        .update();
  }

  @Override
  public Optional<FileObject> findById(FileId fileId) {
    String sql = """
        SELECT file_id, storage_key, original_filename, content_type, file_size, sha256,
               file_usage, biz_type, biz_context_json, uploaded_by, created_at
        FROM file_object
        WHERE file_id = :fileId
        """;
    return jdbcClient.sql(sql)
        .param("fileId", fileId.value())
        .query((rs, rowNum) -> FileObject.reconstitute(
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
            rs.getTimestamp("created_at").toInstant()))
        .optional();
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
