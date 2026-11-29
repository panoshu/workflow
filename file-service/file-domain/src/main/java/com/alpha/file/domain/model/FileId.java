package com.alpha.file.domain.model;

import com.alpha.core.exception.ValueValidationException;
import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.types.Identifier;

@IdDefinition(algorithm = IdAlgorithm.UUID_V7)
public record FileId(String value) implements Identifier<String> {

  public FileId {
    if (value == null || value.isBlank()) {
      throw new ValueValidationException("fileId", "NOT_BLANK", "文件ID不能为空");
    }
  }
}
