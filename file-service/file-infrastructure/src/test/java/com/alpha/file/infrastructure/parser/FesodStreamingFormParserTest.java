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

  @TempDir
  Path tempDir;

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void shouldSplitByProductAndGenerateErrorExcel() throws Exception {
    FormParseProfile profile = new FormParseProfile(
        "ANNUITY_ENROLL:DEFAULT",
        "ANNUITY_ENROLL",
        "test",
        List.of("productCode"),
        List.of(new FormParseProfile.KvAnchor("企业计划编号", "planCode", true)),
        List.of(new FormParseProfile.KvAnchor("填表人", "preparer", false)),
        new FormParseProfile.TableSection("XH", 2, 3, "结束"),
        List.of(
            new FormParseProfile.ColumnRule("XH", "seqNo", true, "INTEGER", null, 1.0, null, null),
            new FormParseProfile.ColumnRule("CPBH", "productCode", false, "STRING", 32, null, null, null),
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
    byte[] xlsx = buildMultiProductWorkbookWithError();
    FileObject source = FileObject.createUploaded(
        new FileId("f-1"), "k", "t.xlsx", "application/xlsx", xlsx.length, "sha",
        FileUsage.FORM, "ANNUITY_ENROLL", Map.of(), "u-1");

    FormParseHandler.ParseOutput output = parser.parseToSplits(source, new ByteArrayInputStream(xlsx), tempDir);
    assertThat(output.totalRows()).isEqualTo(3);
    assertThat(output.errorCount()).isEqualTo(1);
    assertThat(output.splits()).hasSize(2); // PROD-A (2 rows), PROD-B (1 row)
    assertThat(output.errorReportExcelPath()).isNotNull();

    // 验证错误报告 Excel 新增了“校验错误原因”列且写明了错误信息
    try (InputStream errIn = Files.newInputStream(output.errorReportExcelPath());
         Workbook errWb = WorkbookFactory.create(errIn)) {
      Sheet s = errWb.getSheetAt(0);
      assertThat(s.getRow(4).getCell(5).getStringCellValue()).isEqualTo("校验错误原因");
      assertThat(s.getRow(6).getCell(5).getStringCellValue()).contains("WORK_BEFORE_COMPANY_JOIN");
    }

    List<String> prodALines = Files.readAllLines(output.splits().get(0).ndjsonPath(), StandardCharsets.UTF_8);
    JsonNode summaryNode = objectMapper.readTree(prodALines.get(prodALines.size() - 1));
    assertThat(summaryNode.get("header").get("planCode").asText()).isEqualTo("P-001");
    assertThat(summaryNode.get("footer").get("preparer").asText()).isEqualTo("张三");
  }

  private byte[] buildMultiProductWorkbookWithError() throws Exception {
    try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet s = wb.createSheet("Sheet1");
      Row r0 = s.createRow(0);
      r0.createCell(0).setCellValue("企业计划编号：");
      r0.createCell(1).setCellValue("P-001");

      Row codeRow = s.createRow(2);
      codeRow.createCell(0).setCellValue("XH");
      codeRow.createCell(1).setCellValue("CPBH");
      codeRow.createCell(2).setCellValue("XM");
      codeRow.createCell(3).setCellValue("CJGZRQ");
      codeRow.createCell(4).setCellValue("CJBGSRQ");

      Row dispHeader = s.createRow(4);
      dispHeader.createCell(0).setCellValue("序号*");

      Row ok1 = s.createRow(5);
      ok1.createCell(0).setCellValue("1");
      ok1.createCell(1).setCellValue("PROD-A");
      ok1.createCell(2).setCellValue("正常人A");
      ok1.createCell(3).setCellValue("2020/01/01");
      ok1.createCell(4).setCellValue("2024/01/01");

      Row bad = s.createRow(6);
      bad.createCell(0).setCellValue("2");
      bad.createCell(1).setCellValue("PROD-A");
      bad.createCell(2).setCellValue("异常人A");
      bad.createCell(3).setCellValue("2025/01/01");
      bad.createCell(4).setCellValue("2020/01/01");

      Row ok2 = s.createRow(7);
      ok2.createCell(0).setCellValue("3");
      ok2.createCell(1).setCellValue("PROD-B");
      ok2.createCell(2).setCellValue("正常人B");
      ok2.createCell(3).setCellValue("2021/01/01");
      ok2.createCell(4).setCellValue("2024/01/01");

      s.createRow(8).createCell(0).setCellValue("结束");
      Row footer = s.createRow(9);
      footer.createCell(0).setCellValue("填表人:");
      footer.createCell(1).setCellValue("张三");

      wb.write(out);
      return out.toByteArray();
    }
  }
}
