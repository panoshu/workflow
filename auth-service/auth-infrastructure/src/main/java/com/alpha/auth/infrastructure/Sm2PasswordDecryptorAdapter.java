package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import com.tencent.kona.KonaProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Security;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * 基于 Tencent Kona SM2 的登录密码字段解密器：
 * 当 alpha.crypto.sm2.require-encrypted=true（生产推荐）时，严格拒绝未带 "SM2:" 前缀的明文密码。
 */
@Component
public class Sm2PasswordDecryptorAdapter implements AuthModels.PasswordDecryptorPort {

  private static final Logger log = LoggerFactory.getLogger(Sm2PasswordDecryptorAdapter.class);
  private static final String PREFIX = "SM2:";

  static {
    if (Security.getProvider("Kona") == null) {
      Security.addProvider(new KonaProvider());
    }
  }

  private final PrivateKey privateKey;
  private final boolean requireEncrypted;

  public Sm2PasswordDecryptorAdapter(String base64PrivateKey) {
    this(base64PrivateKey, false);
  }

  @Autowired
  public Sm2PasswordDecryptorAdapter(
      @Value("${alpha.crypto.sm2.private-key:}") String base64PrivateKey,
      @Value("${alpha.crypto.sm2.require-encrypted:false}") boolean requireEncrypted) {
    this.privateKey = loadPrivateKey(base64PrivateKey);
    this.requireEncrypted = requireEncrypted;
  }

  private static PrivateKey loadPrivateKey(String base64) {
    if (base64 == null || base64.isBlank()) {
      return null;
    }
    try {
      byte[] der = Base64.getDecoder().decode(base64.trim());
      return KeyFactory.getInstance("EC", "Kona").generatePrivate(new PKCS8EncodedKeySpec(der));
    } catch (Exception ex) {
      throw new IllegalStateException("初始化 SM2 私钥失败", ex);
    }
  }

  @Override
  public String decryptIfEncrypted(String rawPassword) {
    if (rawPassword == null || !rawPassword.startsWith(PREFIX)) {
      if (requireEncrypted) {
        throw new IllegalArgumentException("密码必须使用 SM2 公钥加密传输");
      }
      return rawPassword;
    }
    if (privateKey == null) {
      throw new IllegalStateException("收到 SM2 加密密码但未配置 alpha.crypto.sm2.private-key");
    }
    try {
      byte[] cipherBytes = Base64.getDecoder().decode(rawPassword.substring(PREFIX.length()));
      Cipher cipher = Cipher.getInstance("SM2", "Kona");
      cipher.init(Cipher.DECRYPT_MODE, privateKey);
      byte[] plain = cipher.doFinal(cipherBytes);
      return new String(plain, StandardCharsets.UTF_8);
    } catch (Exception ex) {
      log.warn("SM2 密码字段解密失败: {}", ex.getMessage());
      throw new IllegalArgumentException("密码密文无效", ex);
    }
  }
}
