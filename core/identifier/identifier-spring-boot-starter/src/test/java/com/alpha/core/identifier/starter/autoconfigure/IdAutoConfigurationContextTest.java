package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.identifier.core.IdDefinitionRegistry;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * IdAutoConfiguration + ULID/UUID 自动装配的上下文行为。
 */
class IdAutoConfigurationContextTest {

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
      .withConfiguration(AutoConfigurations.of(
          IdAutoConfiguration.class,
          UlidAutoConfiguration.class,
          UuidV7IdAutoConfiguration.class));

  @Test
  void declaredIdsAreRegisteredAndGeneratedEndToEnd() {
    runner.withPropertyValues(
            "identifier.scan-packages[0]=com.alpha.core.identifier.stateless.autoconfigure")
        .run(context -> {
          assertThat(context).hasSingleBean(IdDefinitionRegistry.class);
          IdDefinitionRegistry registry = context.getBean(IdDefinitionRegistry.class);
          assertThat(registry.hasAlgorithm(IdAlgorithm.ULID)).isTrue();

          IdGenerator generator = context.getBean(IdGenerator.class);
          ScanUlidId id = generator.nextId(ScanUlidId.class);
          assertThat(id.value()).matches("[0-7][0-9A-HJKMNP-TV-Z]{25}");
          assertThat(generator.nextId(IdAlgorithm.ULID)).hasSize(26);
          assertThat(generator.nextId(IdAlgorithm.UUID_V7))
              .matches("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
        });
  }

  @Test
  void scanPackagesWithoutAnyMatchFailsTheContext() {
    runner.withPropertyValues(
            "identifier.scan-packages[0]=com.alpha.core.identifier.does.not.exist")
        .run(context -> assertThat(context).hasFailed());
  }

  @Test
  void registryIsCreatedEmptyAndTemporaryUlidStillWorks() {
    runner.run(context -> {
      assertThat(context).hasSingleBean(IdDefinitionRegistry.class);
      assertThat(context.getBean(IdDefinitionRegistry.class).size()).isZero();
      IdGenerator generator = context.getBean(IdGenerator.class);
      assertThat(generator.nextId(IdAlgorithm.ULID)).hasSize(26);
    });
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  record ScanUlidId(String value) implements Identifier<String> {
  }
}
