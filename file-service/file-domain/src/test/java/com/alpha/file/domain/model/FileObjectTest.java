package com.alpha.file.domain.model;

import com.alpha.core.exception.ValueValidationException;
import com.alpha.file.domain.event.FileParsedEvent;
import com.alpha.file.domain.event.FileUploadedEvent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileObjectTest {

  @Test
  void fileIdShouldRejectBlank() {
    assertThatThrownBy(() -> new FileId("  "))
        .isInstanceOf(ValueValidationException.class);
  }

  @Test
  void shouldRegisterUploadedAndParsedDomainEvents() {
    FileObject file = FileObject.createUploaded(
        new FileId("f-1"), "key/f-1.xlsx", "sample.xlsx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        1024L, "abc", FileUsage.FORM, "ANNUITY_ENROLL",
        Map.of("customerCode", "000234"), "u-1");

    assertThat(file.domainEvents()).hasSize(1);
    assertThat(file.domainEvents().get(0)).isInstanceOf(FileUploadedEvent.class);

    file.clearDomainEvents();
    file.markFormParsed("f-2", List.of(new SplitFileInfo("PROD-A", "f-2", 10, 0)), null, 10, 0);
    assertThat(file.domainEvents()).hasSize(1);
    assertThat(file.domainEvents().get(0)).isInstanceOf(FileParsedEvent.class);
  }
}
