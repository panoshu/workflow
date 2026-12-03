package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import com.tencent.kona.KonaProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Security;
import java.util.HexFormat;

/**
 * 基于 Tencent Kona SM3 的加盐口令编码器（存储格式：{sm3}$<16字节随机盐Hex>$<SM3摘要Hex>）。
 * 兼容过渡期旧明文种子密码受 alpha.auth.password.allow-legacy-plain 控制，生产环境设为 false 即可严格禁止明文。
 */
@Component
public class KonaSm3PasswordEncoderAdapter implements AuthModels.PasswordEncoderPort {

  private static final String PREFIX = "{sm3}$";
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final HexFormat HEX = HexFormat.of();

  static {
    if (Security.getProvider("Kona") == null) {
      Security.addProvider(new KonaProvider());
    }
  }

  private final boolean allowLegacyPlain;

  public KonaSm3PasswordEncoderAdapter() {
    this(true);
  }

  @Autowired
  public KonaSm3PasswordEncoderAdapter(
      @Value("${alpha.auth.password.allow-legacy-plain:true}") boolean allowLegacyPlain) {
    this.allowLegacyPlain = allowLegacyPlain;
  }

  private static byte[] sm3(byte[] salt, byte[] raw) {
    try {
      MessageDigest md = MessageDigest.getInstance("SM3", "Kona");
      md.update(salt);
      md.update(raw);
      return md.digest();
    } catch (Exception ex) {
      throw new IllegalStateException("SM3 摘要计算失败", ex);
    }
  }

  @Override
  public String encode(String rawPassword) {
    if (rawPassword == null || rawPassword.isBlank()) {
      throw new IllegalArgumentException("密码不能为空");
    }
    byte[] salt = new byte[16];
    RANDOM.nextBytes(salt);
    String saltHex = HEX.formatHex(salt);
    byte[] digest = sm3(salt, rawPassword.getBytes(StandardCharsets.UTF_8));
    return PREFIX + saltHex + "$" + HEX.formatHex(digest);
  }

  @Override
  public boolean matches(String rawPassword, String encodedHash) {
    if (rawPassword == null || encodedHash == null) {
      return false;
    }
    if (encodedHash.startsWith(PREFIX)) {
      String rest = encodedHash.substring(PREFIX.length());
      int sep = rest.indexOf('$');
      if (sep <= 0) {
        return false;
      }
      byte[] salt = HEX.parseHex(rest.substring(0, sep));
      byte[] expected = HEX.parseHex(rest.substring(sep + 1));
      byte[] actual = sm3(salt, rawPassword.getBytes(StandardCharsets.UTF_8));
      return MessageDigest.isEqual(actual, expected);
    }
    if (!allowLegacyPlain) {
      return false;
    }
    return MessageDigest.isEqual(
        rawPassword.getBytes(StandardCharsets.UTF_8),
        encodedHash.getBytes(StandardCharsets.UTF_8));
  }
}
