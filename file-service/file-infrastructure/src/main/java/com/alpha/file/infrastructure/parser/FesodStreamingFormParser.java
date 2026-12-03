package com.alpha.file.infrastructure.parser;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.FieldViolation;
import com.alpha.core.exception.SystemException;
import com.alpha.file.application.port.FormParseHandler;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.FileObject;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.fesod.sheet.FesodSheet;
import org.apache.fesod.sheet.context.AnalysisContext;
import org.apache.fesod.sheet.event.AnalysisEventListener;
import org.apache.poi.ss.usermodel.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class FesodStreamingFormParser implements FormParseHandler {

  private static final Logger log = LoggerFactory.getLogger(FesodStreamingFormParser.class);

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
  public ParseOutput parseToSplits(FileObject sourceFile, InputStream excelStream, Path workDir) {
    FormParseProfile profile = profileRepository.resolve(sourceFile.bizType(), sourceFile.bizContext())
        .orElseThrow(() -> new BusinessException(FileError.PARSE_PROFILE_NOT_FOUND).withUserDetail(sourceFile.bizType()));
    return parseWithProfile(profile, excelStream, workDir);
  }

  /**
   * 按指定配置直接执行流式解析（支持配置管理端的表单试跑校验）
   */
  public ParseOutput parseWithProfile(FormParseProfile profile, InputStream excelStream, Path workDir) {

    // 复制一份临时文件以便在存在校验错误时基于原 Excel 追加错误列
    Path sourceCopy = workDir.resolve("source.xlsx");
    try {
      Files.copy(excelStream, sourceCopy);
    } catch (IOException ex) {
      throw new SystemException(FileError.FORM_PARSE_FAILED, ex);
    }

    Map<String, String> headerKv = new LinkedHashMap<>();
    Map<String, String> footerKv = new LinkedHashMap<>();
    Map<String, SplitAccumulator> splits = new LinkedHashMap<>();
    Map<Integer, String> rowErrorsByZeroBasedIndex = new LinkedHashMap<>();

    try (InputStream parseIn = Files.newInputStream(sourceCopy)) {
      StreamingListener listener = new StreamingListener(
          profile, headerKv, footerKv, splits, rowErrorsByZeroBasedIndex, workDir);
      FesodSheet.read(parseIn, listener).sheet().headRowNumber(0).doRead();

      List<SplitPart> parts = new ArrayList<>();
      for (SplitAccumulator acc : splits.values()) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("recordType", "SUMMARY");
        summary.put("splitKey", acc.splitKey);
        summary.put("header", headerKv);
        summary.put("footer", footerKv);
        summary.put("totalRows", acc.rowCount);
        summary.put("errorCount", acc.errorCount);
        acc.writer.write(objectMapper.writeValueAsString(summary));
        acc.writer.newLine();
        acc.writer.close();
        parts.add(new SplitPart(acc.splitKey, acc.ndjsonPath, acc.rowCount, acc.errorCount));
      }

      Path errorReportPath = null;
      if (!rowErrorsByZeroBasedIndex.isEmpty()) {
        errorReportPath = workDir.resolve("error-report.xlsx");
        writeErrorColumnToOriginalExcel(
            sourceCopy, errorReportPath,
            listener.displayHeaderRowIndex,
            listener.maxColCount,
            rowErrorsByZeroBasedIndex);
      }

      log.info("Fesod 解析统计: profile={}, totalRows={}, errorCount={}, splits={}",
          profile.profileKey(), listener.totalRows, listener.errorCount, splits.keySet());
      return new ParseOutput(listener.totalRows, listener.errorCount, parts, errorReportPath);
    } catch (IOException ex) {
      for (SplitAccumulator acc : splits.values()) {
        try {
          acc.writer.close();
        } catch (IOException ignored) {
        }
      }
      throw new SystemException(FileError.FORM_PARSE_FAILED, ex);
    }
  }

  private void writeErrorColumnToOriginalExcel(
      Path sourceExcel,
      Path errorExcelOut,
      int displayHeaderRowIdx,
      int maxColCount,
      Map<Integer, String> rowErrors) throws IOException {
    try (InputStream in = Files.newInputStream(sourceExcel);
         Workbook wb = WorkbookFactory.create(in);
         OutputStream out = Files.newOutputStream(errorExcelOut)) {
      Sheet sheet = wb.getSheetAt(0);
      int errColIdx = maxColCount;
      CellStyle errStyle = wb.createCellStyle();
      Font errFont = wb.createFont();
      errFont.setColor(IndexedColors.RED.getIndex());
      errFont.setBold(true);
      errStyle.setFont(errFont);

      if (displayHeaderRowIdx >= 0) {
        Row headerRow = sheet.getRow(displayHeaderRowIdx);
        if (headerRow != null) {
          Cell hCell = headerRow.createCell(errColIdx);
          hCell.setCellValue("校验错误原因");
          hCell.setCellStyle(errStyle);
        }
      }

      for (Map.Entry<Integer, String> entry : rowErrors.entrySet()) {
        Row r = sheet.getRow(entry.getKey());
        if (r != null) {
          Cell errCell = r.createCell(errColIdx);
          errCell.setCellValue(entry.getValue());
          errCell.setCellStyle(errStyle);
        }
      }
      wb.write(out);
    }
  }

  private static class SplitAccumulator {
    final String splitKey;
    final Path ndjsonPath;
    final BufferedWriter writer;
    int rowCount = 0;
    int errorCount = 0;

    SplitAccumulator(String splitKey, Path ndjsonPath, BufferedWriter writer) {
      this.splitKey = splitKey;
      this.ndjsonPath = ndjsonPath;
      this.writer = writer;
    }
  }

  private class StreamingListener extends AnalysisEventListener<Map<Integer, String>> {
    private final FormParseProfile profile;
    private final Map<String, String> headerKv;
    private final Map<String, String> footerKv;
    private final Map<String, SplitAccumulator> splits;
    private final Map<Integer, String> rowErrors;
    private final Path workDir;

    private final Map<Integer, String> colIndexToCode = new HashMap<>();
    private final Map<String, String> codeToDisplayHeader = new HashMap<>();
    private final Map<String, FormParseProfile.ColumnRule> ruleByCode = new HashMap<>();
    int displayHeaderRowIndex = -1;
    int maxColCount = 0;
    int totalRows = 0;
    int errorCount = 0;
    private int codeRowIndex = -1;
    private boolean tableEnded = false;

    StreamingListener(
        FormParseProfile profile,
        Map<String, String> headerKv,
        Map<String, String> footerKv,
        Map<String, SplitAccumulator> splits,
        Map<Integer, String> rowErrors,
        Path workDir) {
      this.profile = profile;
      this.headerKv = headerKv;
      this.footerKv = footerKv;
      this.splits = splits;
      this.rowErrors = rowErrors;
      this.workDir = workDir;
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
          displayHeaderRowIndex = rowIndex + profile.tableSection().headerRowOffset();
          rowMap.forEach((idx, val) -> {
            String code = trimToNull(val);
            if (code != null) {
              colIndexToCode.put(idx, code);
              maxColCount = Math.max(maxColCount, idx + 1);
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

      if (rowIndex == displayHeaderRowIndex) {
        rowMap.forEach((idx, val) -> {
          String code = colIndexToCode.get(idx);
          String header = trimToNull(val);
          if (code != null && header != null) {
            codeToDisplayHeader.put(code, header.replace("*", "").trim());
          }
        });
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

      String splitKey = resolveSplitKey(rowData);
      SplitAccumulator acc = splits.computeIfAbsent(splitKey, key -> {
        try {
          String safe = key.replaceAll("[^a-zA-Z0-9._-]", "_");
          Path p = workDir.resolve("split_" + safe + ".ndjson");
          return new SplitAccumulator(key, p, Files.newBufferedWriter(p, StandardCharsets.UTF_8));
        } catch (IOException ex) {
          throw new SystemException(FileError.FORM_PARSE_FAILED, ex);
        }
      });

      acc.rowCount++;
      if (!violations.isEmpty()) {
        errorCount++;
        acc.errorCount++;
        int humanRow = rowIndex + 1;
        String msg = violations.stream()
            .map(v -> formatFriendlyViolation(humanRow, v))
            .collect(Collectors.joining("；"));
        rowErrors.put(rowIndex, msg);
      }

      Map<String, Object> record = new LinkedHashMap<>();
      record.put("recordType", "ROW");
      record.put("splitKey", splitKey);
      record.put("rowNumber", rowIndex + 1);
      record.put("data", rowData);
      record.put("violations", violations);

      try {
        acc.writer.write(objectMapper.writeValueAsString(record));
        acc.writer.newLine();
      } catch (IOException ex) {
        throw new SystemException(FileError.FORM_PARSE_FAILED, ex);
      }
    }

    @Override
    public void doAfterAllAnalysed(AnalysisContext context) {
    }

    private String resolveSplitKey(Map<String, Object> rowData) {
      if (profile.splitBy() == null || profile.splitBy().isEmpty()) {
        return "DEFAULT";
      }
      List<String> parts = new ArrayList<>();
      for (String field : profile.splitBy()) {
        Object val = rowData.get(field);
        parts.add(val == null || String.valueOf(val).isBlank() ? "DEFAULT" : String.valueOf(val).trim());
      }
      String joined = String.join("_", parts);
      return joined.isBlank() ? "DEFAULT" : joined;
    }

    private void extractAnchors(
        Map<Integer, String> rowMap,
        List<FormParseProfile.KvAnchor> anchors,
        Map<String, String> target) {
      if (anchors == null || anchors.isEmpty()) {
        return;
      }
      for (Map.Entry<Integer, String> entry : rowMap.entrySet()) {
        String cell = trimToNull(entry.getValue());
        if (cell == null) continue;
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
      if (val == null) return;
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
      if (profile.crossFieldRules() == null) return;
      StandardEvaluationContext ctx = new StandardEvaluationContext();
      ctx.setVariable("row", rowData);
      for (FormParseProfile.CrossFieldRule rule : profile.crossFieldRules()) {
        Boolean passed = spelParser.parseExpression(rule.expression()).getValue(ctx, Boolean.class);
        if (Boolean.FALSE.equals(passed)) {
          out.add(new FieldViolation("row[" + humanRow + "]." + rule.field(), rule.name(), rule.message()));
        }
      }
    }

    private String formatFriendlyViolation(int humanRow, FieldViolation v) {
      String fieldPath = v.field();
      int dotIdx = fieldPath.lastIndexOf('.');
      String targetField = dotIdx >= 0 ? fieldPath.substring(dotIdx + 1) : fieldPath;
      String label = profile.columns().stream()
          .filter(c -> targetField.equals(c.targetField()))
          .map(c -> codeToDisplayHeader.getOrDefault(c.code(), targetField))
          .findFirst()
          .orElse(targetField);
      return "第" + humanRow + "行【" + label + "】" + v.message();
    }

    private String trimToNull(String s) {
      if (s == null) return null;
      String t = s.trim();
      return t.isEmpty() ? null : t;
    }
  }
}
