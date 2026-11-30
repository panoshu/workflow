package com.alpha.file.infrastructure.parser;

import com.alpha.file.application.port.FormParseHandler;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FileUsage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FesodStreamingFormParserTest {

  private final ObjectMapper objectMapper = new ObjectMapper();
  @TempDir
  Path tempDir;

  @Test
  void shouldSplitByMultipleFieldsAndGenerateFriendlyChineseErrorExcel() throws Exception {
    FormParseProfile profile = new FormParseProfile(
        "ANNUITY_ENROLL:DEFAULT",
        "ANNUITY_ENROLL",
        "test",
        List.of("productCode", "planNo"),
        List.of(new FormParseProfile.KvAnchor("企业计划编号", "planCode", true)),
        List.of(new FormParseProfile.KvAnchor("填表人", "preparer", false)),
        new FormParseProfile.TableSection("XH", 2, 3, "结束"),
        List.of(
            new FormParseProfile.ColumnRule("XH", "seqNo", true, "INTEGER", null, 1.0, null, null),
            new FormParseProfile.ColumnRule("CPBH", "productCode", false, "STRING", 32, null, null, null),
            new FormParseProfile.ColumnRule("JHBH", "planNo", false, "STRING", 32, null, null, null),
            new FormParseProfile.ColumnRule("XM", "name", true, "STRING", 64, null, null, null),
            new FormParseProfile.ColumnRule("CJGZRQ", "workStartDate", false, "DATE", null, null, null, null),
            new FormParseProfile.ColumnRule("CJBGSRQ", "companyJoinDate", true, "DATE", null, null, null, null)
        ),
        List.of(new FormParseProfile.CrossFieldRule(
            "WORK_BEFORE_COMPANY_JOIN",
            "#row['workStartDate'] == null || #row['companyJoinDate'] == null || #row['workStartDate'].compareTo(#row['companyJoinDate']) <= 0",
            "workStartDate",
            "参加工作日期不能晚于参加本公司日期"))
    );

    YamlFormParseProfileRepository repo = new YamlFormParseProfileRepository("classpath*:non-existent/*.yml") {
      @Override
      public java.util.Optional<FormParseProfile> resolve(String bizType, Map<String, String> bizContext) {
        return java.util.Optional.of(profile);
      }
    };

    FesodStreamingFormParser parser = new FesodStreamingFormParser(repo, objectMapper);
    byte[] xlsx = buildMultiFieldSplitWorkbookWithError();
    FileObject source = FileObject.createUploaded(
        new FileId("f-1"), "k", "t.xlsx", "application/xlsx", xlsx.length, "sha",
        FileUsage.FORM, "ANNUITY_ENROLL", Map.of(), "u-1");

    FormParseHandler.ParseOutput output = parser.parseToSplits(source, new ByteArrayInputStream(xlsx), tempDir);
    assertThat(output.totalRows()).isEqualTo(3);
    assertThat(output.errorCount()).isEqualTo(1);
    assertThat(output.splits()).hasSize(2); // PROD-A_PLAN-1, PROD-B_PLAN-2
    assertThat(output.errorReportExcelPath()).isNotNull();

    // 验证友好中文错误提示（含行号与中文表头，无英文错误码）
    try (InputStream errIn = Files.newInputStream(output.errorReportExcelPath());
         Workbook errWb = WorkbookFactory.create(errIn)) {
      Sheet s = errWb.getSheetAt(0);
      assertThat(s.getRow(4).getCell(6).getStringCellValue()).isEqualTo("校验错误原因");
      String errText = s.getRow(6).getCell(6).getStringCellValue();
      assertThat(errText).contains("第7行【参加工作日期】参加工作日期不能晚于参加本公司日期");
      assertThat(errText).doesNotContain("WORK_BEFORE_COMPANY_JOIN");
    }

    List<String> prodALines = Files.readAllLines(output.splits().get(0).ndjsonPath(), StandardCharsets.UTF_8);
    JsonNode summaryNode = objectMapper.readTree(prodALines.get(prodALines.size() - 1));
    assertThat(summaryNode.get("header").get("planCode").asText()).isEqualTo("P-001");
    assertThat(summaryNode.get("footer").get("preparer").asText()).isEqualTo("张三");
  }

  private byte[] buildMultiFieldSplitWorkbookWithError() throws Exception {
    try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet s = wb.createSheet("Sheet1");
      Row r0 = s.createRow(0);
      r0.createCell(0).setCellValue("企业计划编号：");
      r0.createCell(1).setCellValue("P-001");

      Row codeRow = s.createRow(2);
      String[] codes = {"XH", "CPBH", "JHBH", "XM", "CJGZRQ", "CJBGSRQ"};
      for (int i = 0; i < codes.length; i++) codeRow.createCell(i).setCellValue(codes[i]);

      Row dispHeader = s.createRow(4);
      String[] labels = {"序号*", "产品编号", "计划编号", "个人姓名*", "参加工作日期", "参加本公司日期*"};
      for (int i = 0; i < labels.length; i++) dispHeader.createCell(i).setCellValue(labels[i]);

      Row ok1 = s.createRow(5);
      Object[] v1 = {"1", "PROD-A", "PLAN-1", "正常人A", "2020/01/01", "2024/01/01"};
      for (int i = 0; i < v1.length; i++) ok1.createCell(i).setCellValue((String) v1[i]);

      Row bad = s.createRow(6);
      Object[] v2 = {"2", "PROD-A", "PLAN-1", "异常人A", "2025/01/01", "2020/01/01"};
      for (int i = 0; i < v2.length; i++) bad.createCell(i).setCellValue((String) v2[i]);

      Row ok2 = s.createRow(7);
      Object[] v3 = {"3", "PROD-B", "PLAN-2", "正常人B", "2021/01/01", "2024/01/01"};
      for (int i = 0; i < v3.length; i++) ok2.createCell(i).setCellValue((String) v3[i]);

      s.createRow(8).createCell(0).setCellValue("结束");
      Row footer = s.createRow(9);
      footer.createCell(0).setCellValue("填表人:");
      footer.createCell(1).setCellValue("张三");

      wb.write(out);
      return out.toByteArray();
    }
  }
}
