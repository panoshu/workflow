package com.alpha.auth.application.service;

import com.alpha.auth.domain.model.AuthModels;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 统一密码凭据核验器（封装 SM2 密文解密 + SM3 加盐摘要比对）。
 */
@Component
public class PasswordCredentialVerifier {

  private AuthModels.PasswordDecryptorPort passwordDecryptor;
  private AuthModels.PasswordEncoderPort passwordEncoder;

  @Autowired(required = false)
  public void setPasswordDecryptor(AuthModels.PasswordDecryptorPort passwordDecryptor) {
    this.passwordDecryptor = passwordDecryptor;
  }

  @Autowired(required = false)
  public void setPasswordEncoder(AuthModels.PasswordEncoderPort passwordEncoder) {
    this.passwordEncoder = passwordEncoder;
  }

  public boolean verify(AuthModels.SysUser user, String rawOrEncryptedPassword) {
    if (user == null || rawOrEncryptedPassword == null) {
      return false;
    }
    String plain =
        passwordDecryptor != null
            ? passwordDecryptor.decryptIfEncrypted(rawOrEncryptedPassword)
            : rawOrEncryptedPassword;
    return passwordEncoder != null
        ? passwordEncoder.matches(plain, user.passwordHash())
        : user.passwordHash() != null && user.passwordHash().equals(plain);
  }
}
