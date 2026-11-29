package com.alpha.file.infrastructure.parser;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.core.exception.FieldViolation;
import com.alpha.file.application.port.FormParseHandler;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.FileObject;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.fesod.sheet.FesodSheet;
import org.apache.fesod.sheet.context.AnalysisContext;
import org.apache.fesod.sheet.event.AnalysisEventListener;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Component
public class FesodStreamingFormParser implements FormParseHandler {

  private final YamlFormParseProfileRepository profileRepository;
  private final ObjectMapper objectMapper;
  private final ExpressionParser spelParser = new SpelExpressionParser();

  public FesodStreamingFormParser(
      YamlFormParseProfileRepository profileRepository,
      ObjectMapper objectMapper) {
    this.profileRepository = profileRepository;
    this.objectMapper = objectMapper;
  }

  @Override
  public ParseSummary parseToNdjson(FileObject sourceFile, InputStream excelStream, Path ndjsonOut) {
    FormParseProfile profile = profileRepository.resolve(sourceFile.bizType(), sourceFile.bizContext())
        .orElseThrow(() -> new BusinessException(FileError.PARSE_PROFILE_NOT_FOUND).withUserDetail(sourceFile.bizType()));

    Map<String, String> headerKv = new LinkedHashMap<>();
    Map<String, String> footerKv = new LinkedHashMap<>();

    try (BufferedWriter writer = Files.newBufferedWriter(ndjsonOut, StandardCharsets.UTF_8)) {
      StreamingListener listener = new StreamingListener(profile, headerKv, footerKv, writer);
      FesodSheet.read(excelStream, listener).sheet().headRowNumber(0).doRead();

      Map<String, Object> summary = new LinkedHashMap<>();
      summary.put("recordType", "SUMMARY");
      summary.put("header", headerKv);
      summary.put("footer", footerKv);
      summary.put("totalRows", listener.totalRows);
      summary.put("errorCount", listener.errorCount);
      writer.write(objectMapper.writeValueAsString(summary));
      writer.newLine();

      return new ParseSummary(listener.totalRows, listener.errorCount);
    } catch (IOException ex) {
      throw new SystemException(FileError.FORM_PARSE_FAILED, ex);
    }
  }

  private class StreamingListener extends AnalysisEventListener<Map<Integer, String>> {
    private final FormParseProfile profile;
    private final Map<String, String> headerKv;
    private final Map<String, String> footerKv;
    private final BufferedWriter writer;

    private final Map<Integer, String> colIndexToCode = new HashMap<>();
    private final Map<String, FormParseProfile.ColumnRule> ruleByCode = new HashMap<>();

    private int codeRowIndex = -1;
    private boolean tableEnded = false;
    int totalRows = 0;
    int errorCount = 0;

    StreamingListener(
        FormParseProfile profile,
        Map<String, String> headerKv,
        Map<String, String> footerKv,
        BufferedWriter writer) {
      this.profile = profile;
      this.headerKv = headerKv;
      this.footerKv = footerKv;
      this.writer = writer;
      if (profile.columns() != null) {
        profile.columns().forEach(c -> ruleByCode.put(c.code(), c));
      }
    }

    @Override
    public void invoke(Map<Integer, String> rowMap, AnalysisContext context) {
      int rowIndex = context.readRowHolder().getRowIndex();
      String col0 = trimToNull(rowMap.get(0));

      if (codeRowIndex < 0) {
        if (profile.tableSection().codeRowAnchor().equals(col0)) {
          codeRowIndex = rowIndex;
          rowMap.forEach((idx, val) -> {
            String code = trimToNull(val);
            if (code != null) {
              colIndexToCode.put(idx, code);
            }
          });
          return;
        }
        extractAnchors(rowMap, profile.headerAnchors(), headerKv);
        return;
      }

      if (tableEnded) {
        extractAnchors(rowMap, profile.footerAnchors(), footerKv);
        return;
      }

      int dataStart = codeRowIndex + profile.tableSection().dataStartOffset();
      if (rowIndex < dataStart) {
        return;
      }

      if (profile.tableSection().endMarkerCol0().equals(col0)) {
        tableEnded = true;
        return;
      }

      boolean allBlank = rowMap.values().stream().allMatch(v -> v == null || v.isBlank());
      if (allBlank) {
        return;
      }

      totalRows++;
      Map<String, Object> rowData = new LinkedHashMap<>();
      List<FieldViolation> violations = new ArrayList<>();

      colIndexToCode.forEach((colIdx, code) -> {
        FormParseProfile.ColumnRule rule = ruleByCode.get(code);
        if (rule == null) {
          return;
        }
        String rawVal = trimToNull(rowMap.get(colIdx));
        rowData.put(rule.targetField(), rawVal);
        validateCell(rowIndex + 1, rule, rawVal, violations);
      });

      validateCrossField(rowIndex + 1, rowData, violations);
      if (!violations.isEmpty()) {
        errorCount++;
      }

      Map<String, Object> record = new LinkedHashMap<>();
      record.put("recordType", "ROW");
      record.put("rowNumber", rowIndex + 1);
      record.put("data", rowData);
      record.put("violations", violations);

      try {
        writer.write(objectMapper.writeValueAsString(record));
        writer.newLine();
      } catch (IOException ex) {
        throw new SystemException(FileError.FORM_PARSE_FAILED, ex);
      }
    }

    @Override
    public void doAfterAllAnalysed(AnalysisContext context) {}

    private void extractAnchors(
        Map<Integer, String> rowMap,
        List<FormParseProfile.KvAnchor> anchors,
        Map<String, String> target) {
      if (anchors == null || anchors.isEmpty()) {
        return;
      }
      for (Map.Entry<Integer, String> entry : rowMap.entrySet()) {
        String cell = trimToNull(entry.getValue());
        if (cell == null) {
          continue;
        }
        for (FormParseProfile.KvAnchor anchor : anchors) {
          if (cell.contains(anchor.label())) {
            String nextVal = trimToNull(rowMap.get(entry.getKey() + 1));
            if (nextVal != null) {
              target.put(anchor.targetField(), nextVal);
            }
          }
        }
      }
    }

    private void validateCell(int humanRow, FormParseProfile.ColumnRule rule, String val, List<FieldViolation> out) {
      String fieldPath = "row[" + humanRow + "]." + rule.targetField();
      if (rule.required() && val == null) {
        out.add(new FieldViolation(fieldPath, "REQUIRED", "不能为空"));
        return;
      }
      if (val == null) {
        return;
      }
      if (rule.maxLength() != null && val.length() > rule.maxLength()) {
        out.add(new FieldViolation(fieldPath, "MAX_LENGTH", "长度不能超过" + rule.maxLength()));
      }
      if (rule.regex() != null && !Pattern.matches(rule.regex(), val)) {
        out.add(new FieldViolation(fieldPath, "PATTERN", "格式不正确"));
      }
      if ("INTEGER".equalsIgnoreCase(rule.type()) || "DECIMAL".equalsIgnoreCase(rule.type())) {
        try {
          double num = Double.parseDouble(val);
          if (rule.min() != null && num < rule.min()) {
            out.add(new FieldViolation(fieldPath, "MIN", "不能小于" + rule.min()));
          }
          if (rule.max() != null && num > rule.max()) {
            out.add(new FieldViolation(fieldPath, "MAX", "不能大于" + rule.max()));
          }
        } catch (NumberFormatException ex) {
          out.add(new FieldViolation(fieldPath, "NUMBER_FORMAT", "必须为有效数字"));
        }
      }
    }

    private void validateCrossField(int humanRow, Map<String, Object> rowData, List<FieldViolation> out) {
      if (profile.crossFieldRules() == null) {
        return;
      }
      StandardEvaluationContext ctx = new StandardEvaluationContext();
      ctx.setVariable("row", rowData);
      for (FormParseProfile.CrossFieldRule rule : profile.crossFieldRules()) {
        Boolean passed = spelParser.parseExpression(rule.expression()).getValue(ctx, Boolean.class);
        if (Boolean.FALSE.equals(passed)) {
          out.add(new FieldViolation("row[" + humanRow + "]." + rule.field(), rule.name(), rule.message()));
        }
      }
    }

    private String trimToNull(String s) {
      if (s == null) return null;
      String t = s.trim();
      return t.isEmpty() ? null : t;
    }
  }
}
