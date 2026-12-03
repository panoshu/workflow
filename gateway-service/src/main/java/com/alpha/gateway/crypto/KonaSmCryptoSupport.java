package com.alpha.gateway.crypto;

import com.tencent.kona.KonaProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 基于 Tencent Kona SM Suite (KonaCrypto + KonaProvider) 的国密 SM2/SM3/SM4-GCM 工具组件。
 */
@Component
public class KonaSmCryptoSupport {

  private static final Logger log = LoggerFactory.getLogger(KonaSmCryptoSupport.class);
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int GCM_TAG_BITS = 128;

  static {
    if (Security.getProvider("Kona") == null) {
      Security.addProvider(new KonaProvider());
    }
  }

  private final String kid;
  private final PublicKey publicKey;
  private final PrivateKey privateKey;
  private final String publicKeyBase64;

  public KonaSmCryptoSupport(GatewayCryptoProperties props) {
    this.kid = props.getKid();
    if (props.getSm2PublicKey() != null && !props.getSm2PublicKey().isBlank()
        && props.getSm2PrivateKey() != null && !props.getSm2PrivateKey().isBlank()) {
      try {
        KeyFactory kf = KeyFactory.getInstance("EC", "Kona");
        this.publicKey = kf.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(props.getSm2PublicKey().trim())));
        this.privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(props.getSm2PrivateKey().trim())));
        this.publicKeyBase64 = props.getSm2PublicKey().trim();
      } catch (Exception ex) {
        throw new IllegalStateException("加载配置的 SM2 密钥对失败", ex);
      }
    } else if (props.isEnabled()) {
      throw new IllegalStateException(
          "已开启网关国密 (alpha.gateway.crypto.enabled=true)，但未配置固定 sm2-public-key / sm2-private-key；"
              + "多实例及联调环境禁止使用内存临时密钥，请通过配置中心或环境变量注入统一 SM2 密钥对");
    } else {
      try {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC", "Kona");
        kpg.initialize(new ECGenParameterSpec("curveSM2"));
        KeyPair kp = kpg.generateKeyPair();
        this.publicKey = kp.getPublic();
        this.privateKey = kp.getPrivate();
        this.publicKeyBase64 = Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
        log.info("未配置固定 SM2 密钥，已自动生成临时 SM2 密钥对 (kid={})", kid);
      } catch (Exception ex) {
        throw new IllegalStateException("初始化 Kona SM2 密钥对失败", ex);
      }
    }
  }

  public static byte[] randomIv12() {
    byte[] iv = new byte[12];
    RANDOM.nextBytes(iv);
    return iv;
  }

  public static byte[] randomIv16() {
    byte[] iv = new byte[16];
    RANDOM.nextBytes(iv);
    return iv;
  }

  public String kid() {
    return kid;
  }

  public String publicKeyBase64() {
    return publicKeyBase64;
  }

  public PublicKey publicKey() {
    return publicKey;
  }

  /**
   * SM2 公钥加密 SM4 会话密钥
   */
  public String sm2Encrypt(byte[] plain) {
    try {
      Cipher cipher = Cipher.getInstance("SM2", "Kona");
      cipher.init(Cipher.ENCRYPT_MODE, publicKey);
      return Base64.getEncoder().encodeToString(cipher.doFinal(plain));
    } catch (Exception ex) {
      throw new IllegalStateException("SM2 加密失败", ex);
    }
  }

  /**
   * SM2 私钥解密前端上传的 X-Sm-Key -> 16 字节 SM4 会话密钥
   */
  public byte[] sm2Decrypt(String base64Cipher) {
    try {
      Cipher cipher = Cipher.getInstance("SM2", "Kona");
      cipher.init(Cipher.DECRYPT_MODE, privateKey);
      return cipher.doFinal(Base64.getDecoder().decode(base64Cipher.trim()));
    } catch (Exception ex) {
      throw new IllegalArgumentException("SM2 解密 X-Sm-Key 失败", ex);
    }
  }

  /**
   * SM4-GCM 加密报文体
   */
  public byte[] sm4GcmEncrypt(byte[] sm4Key, byte[] iv, byte[] plain) {
    try {
      Cipher cipher = Cipher.getInstance("SM4/GCM/NoPadding", "Kona");
      cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sm4Key, "SM4"), new GCMParameterSpec(GCM_TAG_BITS, iv));
      return cipher.doFinal(plain);
    } catch (Exception ex) {
      throw new IllegalStateException("SM4-GCM 加密失败", ex);
    }
  }

  /**
   * SM4-GCM 解密报文体
   */
  public byte[] sm4GcmDecrypt(byte[] sm4Key, byte[] iv, byte[] cipherBytes) {
    try {
      Cipher cipher = Cipher.getInstance("SM4/GCM/NoPadding", "Kona");
      cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(sm4Key, "SM4"), new GCMParameterSpec(GCM_TAG_BITS, iv));
      return cipher.doFinal(cipherBytes);
    } catch (Exception ex) {
      throw new IllegalArgumentException("SM4-GCM 解密报文失败", ex);
    }
  }

  /**
   * 计算 SM3 摘要（Hex 小写）
   */
  public String sm3Hex(byte[] iv, byte[] cipherBytes) {
    try {
      MessageDigest md = MessageDigest.getInstance("SM3", "Kona");
      md.update(iv);
      md.update(cipherBytes);
      return HexFormat.of().formatHex(md.digest());
    } catch (Exception ex) {
      throw new IllegalStateException("SM3 摘要计算失败", ex);
    }
  }

  /**
   * 常量时间比对 SM3 摘要，防时序攻击
   */
  public boolean verifySm3Hex(byte[] iv, byte[] cipherBytes, String expectedHex) {
    if (expectedHex == null || expectedHex.isBlank()) {
      return false;
    }
    byte[] actual = sm3Hex(iv, cipherBytes).getBytes(StandardCharsets.UTF_8);
    byte[] expected = expectedHex.trim().toLowerCase().getBytes(StandardCharsets.UTF_8);
    return MessageDigest.isEqual(actual, expected);
  }

  /**
   * SM4-CBC 加密报文体（兼容浏览器端 sm-crypto）
   */
  public byte[] sm4CbcEncrypt(byte[] sm4Key, byte[] iv16, byte[] plain) {
    try {
      Cipher cipher = Cipher.getInstance("SM4/CBC/PKCS5Padding", "Kona");
      cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sm4Key, "SM4"), new javax.crypto.spec.IvParameterSpec(iv16));
      return cipher.doFinal(plain);
    } catch (Exception ex) {
      throw new IllegalStateException("SM4-CBC 加密失败", ex);
    }
  }

  /**
   * SM4-CBC 解密报文体（兼容浏览器端 sm-crypto）
   */
  public byte[] sm4CbcDecrypt(byte[] sm4Key, byte[] iv16, byte[] cipherBytes) {
    try {
      Cipher cipher = Cipher.getInstance("SM4/CBC/PKCS5Padding", "Kona");
      cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(sm4Key, "SM4"), new javax.crypto.spec.IvParameterSpec(iv16));
      return cipher.doFinal(cipherBytes);
    } catch (Exception ex) {
      throw new IllegalArgumentException("SM4-CBC 解密报文失败", ex);
    }
  }
}
