package com.alpha.kernel.domain.model;

import com.alpha.core.exception.ValueValidationException;
import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.types.Identifier;

public final class KernelIds {
  private KernelIds() {
  }

  @IdDefinition(algorithm = IdAlgorithm.UUID_V7)
  public record BatchId(String value) implements Identifier<String> {
    public BatchId {
      if (value == null || value.isBlank())
        throw new ValueValidationException("batchId", "NOT_BLANK", "批次ID不能为空");
    }
  }

  @IdDefinition(algorithm = IdAlgorithm.UUID_V7)
  public record ApplyId(String value) implements Identifier<String> {
    public ApplyId {
      if (value == null || value.isBlank())
        throw new ValueValidationException("applyId", "NOT_BLANK", "申请单ID不能为空");
    }
  }

  @IdDefinition(algorithm = IdAlgorithm.UUID_V7)
  public record ApprovalId(String value) implements Identifier<String> {
    public ApprovalId {
      if (value == null || value.isBlank())
        throw new ValueValidationException("approvalId", "NOT_BLANK", "审批单ID不能为空");
    }
  }
}
