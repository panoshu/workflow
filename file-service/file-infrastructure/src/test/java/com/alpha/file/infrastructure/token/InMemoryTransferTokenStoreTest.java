package com.alpha.file.infrastructure.token;

import com.alpha.core.exception.BusinessException;
import com.alpha.file.domain.model.FileUsage;
import com.alpha.file.domain.model.TransferToken;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryTransferTokenStoreTest {

  @Test
  void shouldConsumeTokenUpToMaxCountAndRejectReuse() {
    InMemoryTransferTokenStore store = new InMemoryTransferTokenStore();
    TransferToken token = new TransferToken(
        "tok-1", TransferToken.TokenType.UPLOAD, "ANNUITY", Map.of(),
        "u-1", FileUsage.FORM, 1024L, List.of("xlsx"), 2, null,
        Instant.now().plusSeconds(60));
    store.save(token);

    assertThat(store.consumeUploadToken("tok-1").token()).isEqualTo("tok-1");
    assertThat(store.consumeUploadToken("tok-1").token()).isEqualTo("tok-1");
    assertThatThrownBy(() -> store.consumeUploadToken("tok-1"))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void shouldRejectExpiredOrWrongTypeToken() {
    InMemoryTransferTokenStore store = new InMemoryTransferTokenStore();
    TransferToken expired = new TransferToken(
        "tok-exp", TransferToken.TokenType.DOWNLOAD, "ANNUITY", Map.of(),
        "u-1", FileUsage.GENERAL, 1024L, List.of(), 1, "f-1",
        Instant.now().minusSeconds(5));
    store.save(expired);

    assertThatThrownBy(() -> store.consumeDownloadToken("tok-exp"))
        .isInstanceOf(BusinessException.class);
  }
}
