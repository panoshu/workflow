package com.alpha.auth.infrastructure;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Kona SM3 加盐口令编码器纯单元测试")
class KonaSm3PasswordEncoderAdapterTest {

  @Test
  void shouldEncodeWithRandomSaltAndRespectLegacySwitch() {
    KonaSm3PasswordEncoderAdapter strictEncoder = new KonaSm3PasswordEncoderAdapter(false);
    String hash1 = strictEncoder.encode("Secret@2026");
    String hash2 = strictEncoder.encode("Secret@2026");

    assertThat(hash1).startsWith("{sm3}$").isNotEqualTo(hash2);
    assertThat(strictEncoder.matches("Secret@2026", hash1)).isTrue();
    assertThat(strictEncoder.matches("Secret@2026", hash2)).isTrue();
    assertThat(strictEncoder.matches("WrongPwd", hash1)).isFalse();
    // 严格模式下拒绝历史明文密码
    assertThat(strictEncoder.matches("123456", "123456")).isFalse();

    // 过渡兼容模式下放行历史种子明文
    KonaSm3PasswordEncoderAdapter compatEncoder = new KonaSm3PasswordEncoderAdapter(true);
    assertThat(compatEncoder.matches("123456", "123456")).isTrue();
    assertThat(compatEncoder.matches("Secret@2026", hash1)).isTrue();
  }
}
