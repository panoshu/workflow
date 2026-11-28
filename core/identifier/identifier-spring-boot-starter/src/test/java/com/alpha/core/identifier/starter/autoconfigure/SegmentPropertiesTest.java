package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.segment.TemporarySegmentDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentPropertiesTest {

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
      .withUserConfiguration(PropsConfig.class);

  @Test
  void defaultsAreAppliedWhenPropertiesAreMissing() {
    runner.run(context -> {
      SegmentProperties properties = context.getBean(SegmentProperties.class);
      assertThat(properties.step()).isEqualTo(100);
      assertThat(properties.bufferCacheSize()).isEqualTo(1024);
      assertThat(properties.verifySchema()).isTrue();
      assertThat(properties.businessTypes()).isEmpty();
      assertThat(properties.temporaryDefinitions()).isEmpty();
    });
  }

  @Test
  void businessTypesBindToTemporaryDefinitions() {
    runner.withPropertyValues(
            "identifier.segment.step=50",
            "identifier.segment.business-types.ORDER.namespace=annuity",
            "identifier.segment.business-types.ORDER.business-key=order",
            "identifier.segment.business-types.ORDER.format=ANN%d-%s",
            "identifier.segment.business-types.ORDER.sequence-key-format=ORDER_%d",
            "identifier.segment.business-types.ORDER.date-pattern=yyyyMMdd",
            "identifier.segment.business-types.ORDER.sequence-length=8")
        .run(context -> {
          SegmentProperties properties = context.getBean(SegmentProperties.class);
          assertThat(properties.step()).isEqualTo(50);

          TemporarySegmentDefinition definition = properties.temporaryDefinitions().get("ORDER");
          assertThat(definition).isNotNull();
          assertThat(definition.namespace()).isEqualTo("annuity");
          assertThat(definition.businessKey()).isEqualTo("order");
          assertThat(definition.format()).isEqualTo("ANN%d-%s");
          assertThat(definition.sequenceKeyFormat()).isEqualTo("ORDER_%d");
          assertThat(definition.sequenceLength()).isEqualTo(8);
        });
  }

  @Test
  void nonPositiveStepOrBufferCacheSizeIsRejected() {
    assertThatThrownBy(() -> new SegmentProperties(false, 0, 16, true, Map.of()).validate())
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> new SegmentProperties(true, 10, 0, true, Map.of()).validate())
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void blankOrDuplicatedBusinessTypeKeysAreRejected() {
    SegmentProperties.BusinessType type =
        new SegmentProperties.BusinessType("ns", "bk", "%s", "", "yyyyMMdd", 0);

    SegmentProperties blankKey = new SegmentProperties(true, 10, 16, true, Map.of(" ", type));
    assertThatThrownBy(blankKey::temporaryDefinitions)
        .isInstanceOf(IllegalStateException.class);

    Map<String, SegmentProperties.BusinessType> colliding = new LinkedHashMap<>();
    colliding.put("ORDER", type);
    colliding.put(" ORDER ", type);
    SegmentProperties duplicates = new SegmentProperties(true, 10, 16, true, colliding);
    assertThatThrownBy(duplicates::temporaryDefinitions)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Duplicate");
  }

  @Configuration
  @EnableConfigurationProperties(SegmentProperties.class)
  static class PropsConfig {
  }
}
