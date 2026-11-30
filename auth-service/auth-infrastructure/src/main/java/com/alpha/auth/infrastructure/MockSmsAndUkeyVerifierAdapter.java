package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import org.springframework.stereotype.Component;

@Component
public class MockSmsAndUkeyVerifierAdapter implements AuthModels.SmsVerifierPort, AuthModels.UkeyVerifierPort {

  @Override
  public boolean verify(String username, String codeOrSig) {
    return "123456".equals(codeOrSig) || (codeOrSig != null && codeOrSig.startsWith("UKEY-OK"));
  }
}
