package com.alpha.core.identifier.segment;


import com.alpha.core.exception.ErrorDefinition;

public enum SegmentIdErrors implements ErrorDefinition {

  ID_SEGMENT_EXHAUSTED(
      "SHARED.ID.0005",
      "ID号段耗尽且无法加载"
  ),

  ID_STEP_MISMATCH(
      "SHARED.ID.0010",
      "同一物理序列的号段步长配置不一致"
  );

  private final String code;
  private final String message;

  SegmentIdErrors(String code, String message) {
    this.code = code;
    this.message = message;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public String message() {
    return message;
  }
}
