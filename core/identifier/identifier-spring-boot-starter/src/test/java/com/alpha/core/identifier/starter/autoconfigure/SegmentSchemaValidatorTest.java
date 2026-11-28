package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.core.IdDefinitionRegistry;
import com.alpha.core.types.Identifier;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentSchemaValidatorTest {

  private static final String URL = "jdbc:h2:mem:schema_validator;DB_CLOSE_DELAY=-1";
  private static JdbcDataSource dataSource;

  @BeforeAll
  static void setUpDataSource() {
    dataSource = new JdbcDataSource();
    dataSource.setURL(URL);
  }

  private static void createTable() throws SQLException {
    try (Connection connection = dataSource.getConnection();
         Statement statement = connection.createStatement()) {
      statement.execute("CREATE TABLE IF NOT EXISTS t_id_generator ("
          + "seq_key VARCHAR(64) NOT NULL PRIMARY KEY, "
          + "max_id BIGINT NOT NULL DEFAULT 0, "
          + "step INT NOT NULL, "
          + "create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
          + "update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
    }
  }

  private static void dropTable() throws SQLException {
    try (Connection connection = dataSource.getConnection();
         Statement statement = connection.createStatement()) {
      statement.execute("DROP TABLE IF EXISTS t_id_generator");
    }
  }

  private SegmentSchemaValidator validator(boolean verifySchema, boolean withSegmentDefinition) {
    IdDefinitionRegistry registry = withSegmentDefinition
        ? IdDefinitionRegistry.from(List.of(SalesId.class))
        : IdDefinitionRegistry.from(List.of());
    return new SegmentSchemaValidator(JdbcClient.create(dataSource), registry,
        new SegmentProperties(true, 100, 16, verifySchema, Map.of()));
  }

  @Test
  void validationIsSkippedWhenNothingNeedsTheTable() throws SQLException {
    dropTable();
    assertThatCode(() -> validator(true, false).afterPropertiesSet()).doesNotThrowAnyException();
    assertThatCode(() -> validator(false, true).afterPropertiesSet()).doesNotThrowAnyException();
  }

  @Test
  void declaredSegmentDefinitionsWithoutTableFailStartup() throws SQLException {
    dropTable();
    assertThatThrownBy(() -> validator(true, true).afterPropertiesSet())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("t_id_generator");
  }

  @Test
  void declaredSegmentDefinitionsWithTablePassValidation() throws SQLException {
    dropTable();
    createTable();
    assertThatCode(() -> validator(true, true).afterPropertiesSet()).doesNotThrowAnyException();
  }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "order", businessKey = "sales")
  private record SalesId(String value) implements Identifier<String> {
  }
}
