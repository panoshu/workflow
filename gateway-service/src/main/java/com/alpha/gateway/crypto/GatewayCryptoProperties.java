package com.alpha.gateway.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 网关国密全报文加解密与 SM3 摘要可配置规则属性。
 */
@ConfigurationProperties(prefix = "alpha.gateway.crypto")
public class GatewayCryptoProperties {

  private boolean enabled = false;
  private boolean requireDigest = true;
  private String kid = "sm2-2026-v1";
  private String sm2PublicKey = "";
  private String sm2PrivateKey = "";
  private List<String> excludePaths = List.of(
      "/public/v1/crypto/**",
      "/public/v1/files/**",
      "/actuator/**");
  private List<CryptoRule> rules = List.of();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public boolean isRequireDigest() {
    return requireDigest;
  }

  public void setRequireDigest(boolean requireDigest) {
    this.requireDigest = requireDigest;
  }

  public String getKid() {
    return kid;
  }

  public void setKid(String kid) {
    this.kid = kid;
  }

  public String getSm2PublicKey() {
    return sm2PublicKey;
  }

  public void setSm2PublicKey(String sm2PublicKey) {
    this.sm2PublicKey = sm2PublicKey;
  }

  public String getSm2PrivateKey() {
    return sm2PrivateKey;
  }

  public void setSm2PrivateKey(String sm2PrivateKey) {
    this.sm2PrivateKey = sm2PrivateKey;
  }

  public List<String> getExcludePaths() {
    return excludePaths;
  }

  public void setExcludePaths(List<String> excludePaths) {
    this.excludePaths = excludePaths;
  }

  public List<CryptoRule> getRules() {
    return rules;
  }

  public void setRules(List<CryptoRule> rules) {
    this.rules = rules;
  }

  public static class CryptoRule {
    private String path;
    private boolean encrypt = true;
    private boolean digest = true;

    public String getPath() {
      return path;
    }

    public void setPath(String path) {
      this.path = path;
    }

    public boolean isEncrypt() {
      return encrypt;
    }

    public void setEncrypt(boolean encrypt) {
      this.encrypt = encrypt;
    }

    public boolean isDigest() {
      return digest;
    }

    public void setDigest(boolean digest) {
      this.digest = digest;
    }
  }
}
