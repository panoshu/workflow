package com.alpha.file.application.port;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * 表单解析配置管理与试跑测试端口（由 file-application 定义，file-infrastructure 实现，遵守依赖倒置原则）。
 */
public interface FormProfileAdminPort {

  List<ProfileSpec> findAll();

  Optional<ProfileSpec> findByKey(String profileKey);

  ProfileSpec save(ProfileSpec profile);

  void deleteByKey(String profileKey);

  ProfileTestResult testWithUploadedForm(
      String profileKey, String bizType, String customerCode, String filename, InputStream excelStream);

  record ProfileSpec(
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

    public record TableSection(String codeRowAnchor, int headerRowOffset, int dataStartOffset, String endMarkerCol0) {
    }

    public record ColumnRule(String code, String targetField, boolean required, String type, Integer maxLength,
                             Double min, Double max, String regex) {
    }

    public record CrossFieldRule(String name, String expression, String field, String message) {
    }
  }

  record SplitSummary(String splitKey, int rowCount, int errorCount) {
  }

  record ProfileTestResult(
      String profileKey,
      String filename,
      int totalRows,
      int errorCount,
      boolean passed,
      List<SplitSummary> splits
  ) {
  }
}
