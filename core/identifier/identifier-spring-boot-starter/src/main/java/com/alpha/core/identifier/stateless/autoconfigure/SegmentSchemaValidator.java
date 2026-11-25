package com.alpha.core.identifier.stateless.autoconfigure;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.core.IdDefinitionRegistry;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

final class SegmentSchemaValidator implements InitializingBean {

  private static final String VALIDATE_SQL = """
            SELECT seq_key, max_id, step, create_time, update_time
            FROM t_id_generator
            WHERE 1 = 0
            """;

  private final JdbcClient jdbcClient;

  private final IdDefinitionRegistry registry;

  private final SegmentProperties properties;

  SegmentSchemaValidator(
      JdbcClient jdbcClient,
      IdDefinitionRegistry registry,
      SegmentProperties properties) {

    this.jdbcClient = jdbcClient;
    this.registry = registry;
    this.properties = properties;
  }

  @Override
  public void afterPropertiesSet() {
    if (!properties.verifySchema()) {
      return;
    }

    boolean hasSegmentDefinition =
        registry.hasAlgorithm(IdAlgorithm.SEGMENT);

    boolean hasTemporaryDefinition =
        !properties.businessTypes().isEmpty();

    if (!hasSegmentDefinition && !hasTemporaryDefinition) {
      return;
    }

    try {
      jdbcClient.sql(VALIDATE_SQL)
          .query()
          .listOfRows();
    } catch (DataAccessException e) {
      throw new IllegalStateException(
          "ID号段表校验失败：需要 t_id_generator("
              + "seq_key, max_id, step, create_time, update_time)",
          e
      );
    }
  }
}
