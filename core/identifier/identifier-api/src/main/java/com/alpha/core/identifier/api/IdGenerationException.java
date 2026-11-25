package com.alpha.core.identifier.api;

import com.alpha.core.exception.ErrorDefinition;
import com.alpha.core.exception.SystemException;

public class IdGenerationException extends SystemException {
  public IdGenerationException(ErrorDefinition error) {
    super(error);
  }

  public IdGenerationException(ErrorDefinition error, Throwable cause) {
    super(error, cause);
  }
}
