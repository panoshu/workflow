package com.alpha.gateway.crypto;

import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 网关国密公钥下发端点（免鉴权、免加密，供前端初始化获取后端 SM2 公钥）。
 */
@RestController
@RequestMapping("/public/v1/crypto")
public class GatewayCryptoController {

  private final KonaSmCryptoSupport cryptoSupport;

  public GatewayCryptoController(KonaSmCryptoSupport cryptoSupport) {
    this.cryptoSupport = cryptoSupport;
  }

  @GetMapping("/public-key")
  public ApiResult<PublicKeyInfo> getPublicKey() {
    return ApiResult.success(new PublicKeyInfo(
        cryptoSupport.kid(),
        "SM2-SM4-GCM-SM3",
        cryptoSupport.publicKeyBase64()));
  }

  public record PublicKeyInfo(String kid, String algorithm, String publicKey) {
  }
}
