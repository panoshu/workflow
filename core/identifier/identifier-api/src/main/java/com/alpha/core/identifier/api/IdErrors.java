package com.alpha.core.identifier.api;

import com.alpha.core.exception.ErrorDefinition;

public enum IdErrors implements ErrorDefinition {
  ID_GEN_ERROR("SHARED.ID.0001", "ID生成异常"),
  ID_CONFIG_ERROR("SHARED.ID.0002", "ID规则配置错误"),
  ID_STRUCTURE_ERROR("SHARED.ID.0003", "ID结构配置错误"),
  ID_FORMAT_ERROR("SHARED.ID.0004", "ID格式配置错误"),
  ID_TYPE_ERROR("SHARED.ID.0006", "ID类型错误"),
  ID_INSTANTIATION_ERROR("SHARED.ID.0007", "ID初始化错误"),
  ID_STRATEGY_MISSING("SHARED.ID.0008", "找不到ID策略"),
  ID_TEMPORARY_GENERATION_UNSUPPORTED("SHARED.ID.0009", "当前ID算法不支持该临时生成方式"),
  ;

  private final String code;
  private final String message;

  IdErrors(String code, String message) {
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
