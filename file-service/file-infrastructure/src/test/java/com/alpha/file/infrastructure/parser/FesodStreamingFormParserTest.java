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
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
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
  void shouldParseAnchorsAndValidateCrossFieldRules() throws Exception {
    FormParseProfile profile = new FormParseProfile(
        "ANNUITY_ENROLL:DEFAULT",
        "ANNUITY_ENROLL",
        "test",
        List.of(new FormParseProfile.KvAnchor("企业计划编号", "planCode", true)),
        List.of(new FormParseProfile.KvAnchor("填表人", "preparer", false)),
        new FormParseProfile.TableSection("XH", 2, 3, "结束"),
        List.of(
            new FormParseProfile.ColumnRule("XH", "seqNo", true, "INTEGER", null, 1.0, null, null),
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
    byte[] xlsx = buildSampleWorkbook();
    Path ndjsonOut = tempDir.resolve("out.ndjson");

    FileObject source = FileObject.createUploaded(
        new FileId("f-1"), "k", "t.xlsx", "application/xlsx", xlsx.length, "sha",
        FileUsage.FORM, "ANNUITY_ENROLL", Map.of(), "u-1");

    FormParseHandler.ParseSummary summary = parser.parseToNdjson(source, new ByteArrayInputStream(xlsx), ndjsonOut);
    assertThat(summary.totalRows()).isEqualTo(2);
    assertThat(summary.errorCount()).isEqualTo(1);

    List<String> lines = Files.readAllLines(ndjsonOut, StandardCharsets.UTF_8);
    assertThat(lines).hasSize(3);
    JsonNode row2 = objectMapper.readTree(lines.get(1));
    assertThat(row2.get("violations").get(0).get("code").asText()).isEqualTo("WORK_BEFORE_COMPANY_JOIN");
    JsonNode summaryNode = objectMapper.readTree(lines.get(2));
    assertThat(summaryNode.get("header").get("planCode").asText()).isEqualTo("P-001");
    assertThat(summaryNode.get("footer").get("preparer").asText()).isEqualTo("张三");
  }

  private byte[] buildSampleWorkbook() throws Exception {
    try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet s = wb.createSheet("Sheet1");
      Row r0 = s.createRow(0);
      r0.createCell(0).setCellValue("企业计划编号：");
      r0.createCell(1).setCellValue("P-001");

      Row codeRow = s.createRow(2);
      codeRow.createCell(0).setCellValue("XH");
      codeRow.createCell(1).setCellValue("XM");
      codeRow.createCell(2).setCellValue("CJGZRQ");
      codeRow.createCell(3).setCellValue("CJBGSRQ");

      Row ok = s.createRow(5);
      ok.createCell(0).setCellValue("1");
      ok.createCell(1).setCellValue("正常人");
      ok.createCell(2).setCellValue("2020/01/01");
      ok.createCell(3).setCellValue("2024/01/01");

      Row bad = s.createRow(6);
      bad.createCell(0).setCellValue("2");
      bad.createCell(1).setCellValue("异常人");
      bad.createCell(2).setCellValue("2025/01/01");
      bad.createCell(3).setCellValue("2020/01/01");

      s.createRow(7).createCell(0).setCellValue("结束");
      Row footer = s.createRow(8);
      footer.createCell(0).setCellValue("填表人:");
      footer.createCell(1).setCellValue("张三");

      wb.write(out);
      return out.toByteArray();
    }
  }
}
