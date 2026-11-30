package com.alpha.demo;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.web.api.ApiResult;
import com.alpha.demo.handler.FileWorkflowEventHandler;
import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.file.api.event.FileParsedIntegrationEvent;
import com.alpha.file.api.event.FileUploadedIntegrationEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DisplayName("demo-app 串联 file-service 交易与领域事件消费测试")
class FileWorkflowDemoTest {

  @Autowired
  MockMvc mockMvc;
  @Autowired
  DomainEventPublisher domainEventPublisher;
  @Autowired
  FileWorkflowEventHandler fileEventHandler;
  @Autowired
  JdbcClient jdbcClient;
  @Autowired
  TransactionTemplate transactionTemplate;

  @MockitoBean
  FileServiceClient fileServiceClient;

  @BeforeEach
  void setUp() {
    fileEventHandler.clearFileAuditTrail();
    jdbcClient.sql("DELETE FROM domain_event_outbox").update();
    jdbcClient.sql("DELETE FROM domain_event_consumed").update();
  }

  @Test
  void shouldWireUploadTokenDownloadTokenGenerateAndDomainEvents() throws Exception {
    when(fileServiceClient.issueUploadToken(any())).thenReturn(ApiResult.success(
        new FileDtos.UploadTokenResponse("tok-up", "/public/v1/files/upload?token=tok-up", Instant.now().plusSeconds(600))));
    when(fileServiceClient.issueDownloadToken(any())).thenReturn(ApiResult.success(
        new FileDtos.DownloadTokenResponse("tok-dl", "/public/v1/files/download?token=tok-dl", Instant.now().plusSeconds(600))));
    when(fileServiceClient.generateFromTemplate(any())).thenReturn(ApiResult.success(
        new FileDtos.FileGenerateResponse("gen-1", "out.xlsx", 2048L)));

    mockMvc.perform(post("/api/v1/demo/files/upload-tokens"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.token").value("tok-up"));

    mockMvc.perform(post("/api/v1/demo/files/f-1/download-tokens"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.token").value("tok-dl"));

    mockMvc.perform(post("/api/v1/demo/files/generate-standard")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"bizType\":\"ANNUITY_ENROLL\",\"templateCode\":\"enterprise-annuity-enroll-template\",\"targetFormat\":\"EXCEL\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.fileId").value("gen-1"));

    // 模拟消费 file-service 发布的上传与解析事件，验证推进创建申请单
    transactionTemplate.executeWithoutResult(status ->
        domainEventPublisher.publishAll(List.of(
            new FileUploadedIntegrationEvent("f-1", Instant.now(), "ANNUITY_ENROLL", Map.of(), "FORM", "sample.xlsx", 4096L),
            new FileParsedIntegrationEvent(
                "f-1", Instant.now(), "ANNUITY_ENROLL", Map.of("planCode", "0200010001"),
                "ndjson-1",
                List.of(
                    new FileParsedIntegrationEvent.SplitArtifact("PROD-A", "ndjson-a", 2, 0),
                    new FileParsedIntegrationEvent.SplitArtifact("PROD-B", "ndjson-b", 1, 0)
                ),
                null, false, 3, 0)
        ))
    );

    await().atMost(5, TimeUnit.SECONDS).untilAsserted(() ->
        assertThat(fileEventHandler.getFileAuditTrail())
            .containsExactly("UPLOADED:f-1", "PARSED:f-1:errors=0:splits=2"));
  }
}
