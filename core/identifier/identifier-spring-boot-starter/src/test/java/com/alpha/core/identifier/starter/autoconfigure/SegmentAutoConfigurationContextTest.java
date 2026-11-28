package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdGenerationException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.identifier.segment.SegmentIdStrategy;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SegmentAutoConfiguration 全链路：H2 数据源 + 号段表 + 业务号生成。
 */
class SegmentAutoConfigurationContextTest {

  private static final String URL = "jdbc:h2:mem:segment_autoconfig;MODE=MySQL;DB_CLOSE_DELAY=-1";

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
      .withBean(DataSource.class, SegmentAutoConfigurationContextTest::newDataSource)
      .withConfiguration(AutoConfigurations.of(
          IdAutoConfiguration.class,
          SegmentAutoConfiguration.class));

  @BeforeAll
  static void createSchema() throws SQLException {
    createTable();
  }

  private static JdbcDataSource newDataSource() {
    JdbcDataSource dataSource = new JdbcDataSource();
    dataSource.setURL(URL);
    return dataSource;
  }

  private static void createTable() throws SQLException {
    try (Connection connection = newDataSource().getConnection();
         Statement statement = connection.createStatement()) {
      statement.execute("DROP TABLE IF EXISTS t_id_generator");
      statement.execute("CREATE TABLE t_id_generator ("
          + "seq_key VARCHAR(64) NOT NULL PRIMARY KEY, "
          + "max_id BIGINT NOT NULL DEFAULT 0, "
          + "step INT NOT NULL, "
          + "create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
          + "update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
    }
  }

  @AfterEach
  void ensureTableExists() throws SQLException {
    // 失败场景测试会删表，结束后必须恢复，避免影响其他用例
    createTable();
  }

  @Test
  void segmentStrategyIsWiredAndBusinessIdsAreGeneratedSequentially() {
    runner.withPropertyValues(
            "identifier.segment.step=5",
            "identifier.segment.business-types.ORDER.namespace=annuity",
            "identifier.segment.business-types.ORDER.business-key=order",
            "identifier.segment.business-types.ORDER.format=ANN%d-%s",
            "identifier.segment.business-types.ORDER.sequence-key-format=ORDER_%d",
            "identifier.segment.business-types.ORDER.sequence-length=8")
        .run(context -> {
          assertThat(context).hasSingleBean(SegmentIdStrategy.class);
          assertThat(context.getBean(SegmentProperties.class).step()).isEqualTo(5);

          IdGenerator generator = context.getBean(IdGenerator.class);
          assertThat(generator.nextBusinessId("ORDER")).matches("ANN\\d{8}-00000001");
          assertThat(generator.nextBusinessId("ORDER")).matches("ANN\\d{8}-00000002");

          assertThatThrownBy(() -> generator.nextBusinessId("NOT_CONFIGURED"))
              .isInstanceOf(IdGenerationException.class);
          // 本上下文未启用 ULID 策略
          assertThatThrownBy(() -> generator.nextId(IdAlgorithm.ULID))
              .isInstanceOf(IdGenerationException.class);
        });
  }

  @Test
  void segmentAutoConfigurationCanBeDisabledByProperty() {
    runner.withPropertyValues("identifier.segment.enabled=false")
        .run(context -> assertThat(context).doesNotHaveBean(SegmentIdStrategy.class));
  }

  @Test
  void missingTableFailsStartupWhenValidationIsEnabled() throws SQLException {
    try (Connection connection = newDataSource().getConnection();
         Statement statement = connection.createStatement()) {
      statement.execute("DROP TABLE IF EXISTS t_id_generator");
    }
    runner.withPropertyValues(
            "identifier.segment.business-types.ORDER.namespace=annuity",
            "identifier.segment.business-types.ORDER.business-key=order")
        .run(context -> {
          assertThat(context).hasFailed();
          // 必须是号段表校验导致的启动失败，而不是别的原因
          assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("t_id_generator");
        });
  }
}
