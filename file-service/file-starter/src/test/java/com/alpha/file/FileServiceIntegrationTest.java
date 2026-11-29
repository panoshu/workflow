package com.alpha.file;

import com.alpha.core.observability.api.BusinessIdValidator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.fesod.sheet.FesodSheet;
import org.apache.fesod.sheet.context.AnalysisContext;
import org.apache.fesod.sheet.event.AnalysisEventListener;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DisplayName("文件服务 H2 + 真实 Excel/PDF 端到端集成测试")
class FileServiceIntegrationTest {

  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private JdbcClient jdbcClient;
  @Autowired
  private ObjectMapper objectMapper;

  @BeforeEach
  void cleanDb() {
    jdbcClient.sql("DELETE FROM file_object").update();
    jdbcClient.sql("DELETE FROM domain_event_outbox").update();
  }

  @Test
  @DisplayName("1. 标准示例表单格式：Token 上传 -> H2 落库 -> 异步 Fesod 流式解析 -> NDJSON 产物验证")
  void shouldUploadAndParseStandardForm() throws Exception {
    byte[] excelBytes = buildStandardSampleExcel();
    String fileId = uploadViaToken("standard-form.xlsx", excelBytes);

    // 验证 H2 持久化与业务ID响应头
    Integer count = jdbcClient.sql("SELECT COUNT(*) FROM file_object WHERE file_id = :id")
        .param("id", fileId).query(Integer.class).single();
    assertThat(count).isEqualTo(1);

    // 等待异步解析完成并写入 Outbox FileParsedEvent
    String parsedDataFileId = awaitParsedEventAndGetDataFileId(fileId, 2, 0);

    // 流式拉取 NDJSON 产物并校验内容
    String ndjson = performAsyncGetString("/api/v1/files/" + parsedDataFileId + "/stream");

    List<JsonNode> lines = ndjson.lines().map(this::readJson).toList();
    assertThat(lines).hasSize(3); // 2 ROW + 1 SUMMARY
    assertThat(lines.get(0).get("data").get("name").asText()).isEqualTo("张内Aa01");
    assertThat(lines.get(0).get("violations")).isEmpty();
    JsonNode summary = lines.get(2);
    assertThat(summary.get("recordType").asText()).isEqualTo("SUMMARY");
    assertThat(summary.get("header").get("planCode").asText()).isEqualTo("0200010001");
    assertThat(summary.get("footer").get("preparer").asText()).isEqualTo("张三");
  }

  @Test
  @DisplayName("2. 异构变体表单格式：乱序编码列 + 额外提示空行 + 缺失非必填列")
  void shouldParseVariantLayoutForm() throws Exception {
    byte[] excelBytes = buildVariantLayoutExcel();
    String fileId = uploadViaToken("variant-form.xlsx", excelBytes);

    String parsedDataFileId = awaitParsedEventAndGetDataFileId(fileId, 1, 0);
    String ndjson = performAsyncGetString("/api/v1/files/" + parsedDataFileId + "/stream");

    List<JsonNode> lines = ndjson.lines().map(this::readJson).toList();
    assertThat(lines).hasSize(2);
    assertThat(lines.get(0).get("data").get("name").asText()).isEqualTo("李四");
    assertThat(lines.get(0).get("data").get("seqNo").asText()).isEqualTo("1");
    assertThat(lines.get(1).get("header").get("customerCode").asText()).isEqualTo("000999");
  }

  @Test
  @DisplayName("3. 数据合法性与跨字段关联校验失败：缺少必填、手机号错误、参加工作日期晚于入司日期")
  void shouldDetectFieldAndCrossFieldViolations() throws Exception {
    byte[] excelBytes = buildInvalidDataExcel();
    String fileId = uploadViaToken("invalid-form.xlsx", excelBytes);

    String parsedDataFileId = awaitParsedEventAndGetDataFileId(fileId, 1, 1);
    // 验证生成了可下载的错误明细 Excel
    String errFileId = jdbcClient.sql("SELECT payload FROM domain_event_outbox WHERE business_id = :bid AND event_type = 'file.form.parsed.v1'").param("bid", fileId).query(String.class).single();
    assertThat(readJson(errFileId).get("errorReportFileId").asText()).isNotBlank();
    String ndjson = performAsyncGetString("/api/v1/files/" + parsedDataFileId + "/stream");

    JsonNode firstRow = readJson(ndjson.lines().findFirst().orElseThrow());
    List<String> codes = new ArrayList<>();
    firstRow.get("violations").forEach(v -> codes.add(v.get("code").asText()));
    assertThat(codes).contains("REQUIRED", "PATTERN", "WORK_BEFORE_COMPANY_JOIN");
  }

  @Test
  @DisplayName("4. 模板填充 generateFromTemplate（Excel + PDF）并走 Token 下载验证真实文件内容")
  void shouldGenerateStandardExcelAndPdfFromTemplate() throws Exception {
    String reqJson = """
        {
          "bizType": "ANNUITY_ENROLL",
          "bizContext": {"customerCode": "000234"},
          "templateCode": "enterprise-annuity-enroll-template",
          "targetFormat": "EXCEL",
          "outputFilename": "standard-output.xlsx",
          "createdBy": "tester",
          "headerData": {
            "planCode": "0200010001",
            "planName": "企业计划A",
            "customerCode": "000234",
            "customerName": "客户A",
            "preparer": "张三",
            "reviewer": "李四"
          },
          "detailRows": [
            {
              "seqNo": 1,
              "name": "王五",
              "idType": "身份证",
              "idNo": "110101199001011234",
              "gender": "男",
              "birthDate": "1990-01-01",
              "lastYearSalary": 180000,
              "workStartDate": "2012-07-01",
              "companyJoinDate": "2020-03-01",
              "mobile": "13800138000",
              "email": "wangwu@example.com"
            }
          ]
        }
        """;

    MvcResult genRes = mockMvc.perform(post("/api/v1/files/generate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(reqJson))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isSuccess").value(true))
        .andExpect(jsonPath("$.data.filename").value("standard-output.xlsx"))
        .andReturn();

    String generatedFileId = readJson(genRes.getResponse().getContentAsString()).get("data").get("fileId").asText();

    // 申请下载 Token 并流式下载生成后的 Excel，再用 Fesod 读回验证填充结果
    MvcResult dlTokenRes = mockMvc.perform(post("/api/v1/files/download-tokens")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"fileId\":\"" + generatedFileId + "\",\"userId\":\"tester\"}"))
        .andExpect(status().isOk())
        .andReturn();
    String dlUrl = readJson(dlTokenRes.getResponse().getContentAsString()).get("data").get("downloadUrl").asText();

    byte[] downloadedExcel = performAsyncGetBytes(dlUrl);

    List<Map<Integer, String>> rows = new ArrayList<>();
    FesodSheet.read(new ByteArrayInputStream(downloadedExcel), new AnalysisEventListener<Map<Integer, String>>() {
      @Override public void invoke(Map<Integer, String> data, AnalysisContext context) { rows.add(data); }
      @Override public void doAfterAllAnalysed(AnalysisContext context) {}
    }).sheet().headRowNumber(0).doRead();

    assertThat(rows.get(0).get(1)).isEqualTo("0200010001");
    assertThat(rows).anySatisfy(r -> assertThat(r.get(1)).isEqualTo("王五"));

    // 验证 PDF 生成
    String pdfReq = reqJson.replace("\"EXCEL\"", "\"PDF\"").replace("standard-output.xlsx", "standard-output.pdf");
    MvcResult pdfRes = mockMvc.perform(post("/api/v1/files/generate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(pdfReq))
        .andExpect(status().isOk())
        .andReturn();
    String pdfFileId = readJson(pdfRes.getResponse().getContentAsString()).get("data").get("fileId").asText();
    byte[] pdfBytes = performAsyncGetBytes("/api/v1/files/" + pdfFileId + "/stream");
    assertThat(new String(pdfBytes, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
  }

  private String uploadViaToken(String filename, byte[] content) throws Exception {
    String tokenReq = """
        {
          "bizType": "ANNUITY_ENROLL",
          "bizContext": {"customerCode": "000234"},
          "userId": "u-1",
          "fileUsage": "FORM",
          "maxSizeBytes": 10485760,
          "allowedExtensions": ["xlsx"],
          "maxCount": 1
        }
        """;
    MvcResult tokenRes = mockMvc.perform(post("/api/v1/files/upload-tokens")
            .contentType(MediaType.APPLICATION_JSON)
            .content(tokenReq))
        .andExpect(status().isOk())
        .andReturn();

    String uploadUrl = readJson(tokenRes.getResponse().getContentAsString()).get("data").get("uploadUrl").asText();
    MockMultipartFile multipartFile = new MockMultipartFile(
        "file", filename, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content);

    MvcResult uploadRes = mockMvc.perform(multipart(uploadUrl).file(multipartFile))
        .andExpect(status().isOk())
        .andExpect(header().exists(BusinessIdValidator.HEADER_NAME))
        .andReturn();

    return readJson(uploadRes.getResponse().getContentAsString()).get("data").get("fileId").asText();
  }

  private String awaitParsedEventAndGetDataFileId(String sourceFileId, int expectedTotal, int expectedErrors) {
    final String[] parsedIdHolder = new String[1];
    await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
      List<String> payloads = jdbcClient.sql(
              "SELECT payload FROM domain_event_outbox WHERE business_id = :bid AND event_type = 'file.form.parsed.v1'")
          .param("bid", sourceFileId)
          .query(String.class)
          .list();
      assertThat(payloads).hasSize(1);
      JsonNode node = readJson(payloads.get(0));
      assertThat(node.get("totalRows").asInt()).isEqualTo(expectedTotal);
      assertThat(node.get("errorCount").asInt()).isEqualTo(expectedErrors);
      parsedIdHolder[0] = node.get("parsedDataFileId").asText();
    });
    return parsedIdHolder[0];
  }

  private String performAsyncGetString(String url) throws Exception {
    return new String(performAsyncGetBytes(url), StandardCharsets.UTF_8);
  }

  private byte[] performAsyncGetBytes(String url) throws Exception {
    MvcResult asyncResult = mockMvc.perform(get(url))
        .andExpect(request().asyncStarted())
        .andReturn();
    return mockMvc.perform(asyncDispatch(asyncResult))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsByteArray();
  }

  private JsonNode readJson(String s) {
    try {
      return objectMapper.readTree(s);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private byte[] buildStandardSampleExcel() throws Exception {
    try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet s = wb.createSheet("Sheet1");
      Row r0 = s.createRow(0);
      r0.createCell(0).setCellValue("企业计划编号："); r0.createCell(1).setCellValue("0200010001");
      r0.createCell(2).setCellValue("企业计划名称："); r0.createCell(3).setCellValue("企业计划A");
      Row r1 = s.createRow(1);
      r1.createCell(0).setCellValue("企业客户号："); r1.createCell(1).setCellValue("000234");
      r1.createCell(2).setCellValue("企业客户名称："); r1.createCell(3).setCellValue("客户A");
      s.createRow(3).createCell(0).setCellValue("请在填写表单之前仔细阅读填表说明！");

      String[] codes = {"XH", "XM", "ZJLX", "ZJHM", "XB", "CSRQ", "SNDGZZE", "CJGZRQ", "CJBGSRQ", "SJ", "EMAIL"};
      Row codeRow = s.createRow(4);
      for (int i = 0; i < codes.length; i++) codeRow.createCell(i).setCellValue(codes[i]);
      s.createRow(5).createCell(0).setCellValue("基本信息");
      s.addMergedRegion(new CellRangeAddress(5, 5, 0, 10));
      s.createRow(6).createCell(0).setCellValue("序号*");

      Row d1 = s.createRow(7);
      Object[] v1 = {1, "张内Aa01", "身份证", "999000198608060000", "男", "1986-08-06", "201234.01", "2020/01/01", "2024/01/01", "19109055001", "a@qq.com"};
      for (int i = 0; i < v1.length; i++) d1.createCell(i).setCellValue(String.valueOf(v1[i]));
      Row d2 = s.createRow(8);
      Object[] v2 = {2, "张内Aa02", "护照", "999000198608060001", "女", "1988-05-01", "150000", "2019/01/01", "2023/01/01", "13800138001", "b@qq.com"};
      for (int i = 0; i < v2.length; i++) d2.createCell(i).setCellValue(String.valueOf(v2[i]));

      s.createRow(9).createCell(0).setCellValue("结束");
      Row f = s.createRow(10);
      f.createCell(0).setCellValue("填表人:"); f.createCell(1).setCellValue("张三");
      f.createCell(2).setCellValue("复核人："); f.createCell(3).setCellValue("李四");
      wb.write(out);
      return out.toByteArray();
    }
  }

  private byte[] buildVariantLayoutExcel() throws Exception {
    try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet s = wb.createSheet("Sheet1");
      s.createRow(0).createCell(0).setCellValue("附加说明行");
      Row r2 = s.createRow(2);
      r2.createCell(0).setCellValue("企业计划编号："); r2.createCell(1).setCellValue("0200099999");
      r2.createCell(2).setCellValue("企业客户号："); r2.createCell(3).setCellValue("000999");

      // 乱序且省略非必填列 SNDGZZE, CJGZRQ
      String[] codes = {"XH", "SJ", "XM", "ZJLX", "ZJHM", "XB", "CSRQ", "CJBGSRQ", "EMAIL"};
      Row codeRow = s.createRow(5);
      for (int i = 0; i < codes.length; i++) codeRow.createCell(i).setCellValue(codes[i]);
      s.createRow(6).createCell(0).setCellValue("分组");
      s.createRow(7).createCell(0).setCellValue("中文头");

      Row d1 = s.createRow(8);
      Object[] v1 = {1, "13900139000", "李四", "身份证", "110101199101011111", "男", "1991-01-01", "2022/01/01", "lisi@qq.com"};
      for (int i = 0; i < v1.length; i++) d1.createCell(i).setCellValue(String.valueOf(v1[i]));
      s.createRow(10).createCell(0).setCellValue("结束"); // 中间夹空行第9行
      wb.write(out);
      return out.toByteArray();
    }
  }

  private byte[] buildInvalidDataExcel() throws Exception {
    try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet s = wb.createSheet("Sheet1");
      Row r0 = s.createRow(0);
      r0.createCell(0).setCellValue("企业计划编号："); r0.createCell(1).setCellValue("0200010001");
      r0.createCell(2).setCellValue("企业客户号："); r0.createCell(3).setCellValue("000234");
      String[] codes = {"XH", "XM", "ZJLX", "ZJHM", "XB", "CSRQ", "CJGZRQ", "CJBGSRQ", "SJ", "EMAIL"};
      Row codeRow = s.createRow(2);
      for (int i = 0; i < codes.length; i++) codeRow.createCell(i).setCellValue(codes[i]);
      s.createRow(3).createCell(0).setCellValue("分组");
      s.createRow(4).createCell(0).setCellValue("表头");

      // XM 为空(REQUIRED), SJ 非法(PATTERN), CJGZRQ(2025) > CJBGSRQ(2020) (WORK_BEFORE_COMPANY_JOIN)
      Row d1 = s.createRow(5);
      Object[] v1 = {1, "", "身份证", "110101199001011234", "男", "1990-01-01", "2025/01/01", "2020/01/01", "12345", "bad@qq.com"};
      for (int i = 0; i < v1.length; i++) d1.createCell(i).setCellValue(String.valueOf(v1[i]));
      s.createRow(6).createCell(0).setCellValue("结束");
      wb.write(out);
      return out.toByteArray();
    }
  }
}
