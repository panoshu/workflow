package com.alpha.file.infrastructure.parser;

import java.util.List;

public record FormParseProfile(
    String profileKey,
    String bizType,
    String description,
    List<String> splitBy,
    List<KvAnchor> headerAnchors,
    List<KvAnchor> footerAnchors,
    TableSection tableSection,
    List<ColumnRule> columns,
    List<CrossFieldRule> crossFieldRules
) {
  public record KvAnchor(String label, String targetField, boolean required) {
  }

  public record TableSection(
      String codeRowAnchor,
      int headerRowOffset,
      int dataStartOffset,
      String endMarkerCol0
  ) {
  }

  public record ColumnRule(
      String code,
      String targetField,
      boolean required,
      String type,
      Integer maxLength,
      Double min,
      Double max,
      String regex
  ) {
  }

  public record CrossFieldRule(
      String name,
      String expression,
      String field,
      String message
  ) {
  }
}
