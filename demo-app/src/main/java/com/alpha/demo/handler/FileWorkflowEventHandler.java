package com.alpha.demo.handler;

import com.alpha.core.event.api.DomainEventHandler;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.demo.domain.ApplyId;
import com.alpha.demo.service.FileWorkflowDemoService;
import com.alpha.kernel.application.service.ProcessEngineService;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.file.api.event.FileParsedIntegrationEvent;
import com.alpha.file.api.event.FileUploadedIntegrationEvent;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
public class FileWorkflowEventHandler {

  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
  };

  private final BusinessIdContext businessIdContext;
  private final ObjectProvider<FileWorkflowDemoService> fileWorkflowDemoServiceProvider;
  private final ObjectProvider<ProcessEngineService> processEngineServiceProvider;
  private final ObjectMapper objectMapper;
  private final List<String> fileAuditTrail = new CopyOnWriteArrayList<>();

  @Bean
  public DomainEventHandler<FileUploadedIntegrationEvent> fileUploadedEventHandler() {
    return new DomainEventHandler<>() {
      @Override
      public Class<FileUploadedIntegrationEvent> supportedEventType() {
        return FileUploadedIntegrationEvent.class;
      }

      @Override
      public void handle(FileUploadedIntegrationEvent event) {
        String bizId = businessIdContext.current().orElse("-");
        log.info("【文件上传事件消费】fileId={}, usage={}, filename={}, size={}, traceBizId={}",
            event.aggregateId(), event.fileUsage(), event.originalFilename(), event.size(), bizId);
        fileAuditTrail.add("UPLOADED:" + event.aggregateId());
      }
    };
  }

  @Bean
  public DomainEventHandler<FileParsedIntegrationEvent> fileParsedEventHandler() {
    return new DomainEventHandler<>() {
      @Override
      public Class<FileParsedIntegrationEvent> supportedEventType() {
        return FileParsedIntegrationEvent.class;
      }

      @Override
      public void handle(FileParsedIntegrationEvent event) {
        log.info("【表单解析事件消费】sourceFileId={}, totalRows={}, hasErrors={}, errorCount={}, errorReportFileId={}, splits={}",
            event.aggregateId(), event.totalRows(), event.hasErrors(), event.errorCount(),
            event.errorReportFileId(), event.splits());

        String batchId = event.bizContext() != null ? event.bizContext().get("batchId") : null;
        ProcessEngineService engine = processEngineServiceProvider.getIfAvailable();
        if (batchId != null && !batchId.isBlank() && engine != null && !event.hasErrors()) {
          Map<String, Map<String, Object>> planMap = new LinkedHashMap<>();
          List<FileParsedIntegrationEvent.SplitArtifact> sList = (event.splits() == null || event.splits().isEmpty())
              ? List.of(new FileParsedIntegrationEvent.SplitArtifact("PLAN-ST-1", event.parsedDataFileId(), event.totalRows(), 0))
              : event.splits();
          for (FileParsedIntegrationEvent.SplitArtifact s : sList) {
            planMap.put(s.splitKey(), Map.of("parsedDataFileId", s.parsedDataFileId(), "rowCount", s.rowCount()));
          }
          engine.startAppliesFromSplits(batchId, planMap);
          log.info("【Kernel 自动拆单】batchId={}, splits={}", batchId, planMap.keySet());
          fileAuditTrail.add("PARSED:" + event.aggregateId() + ":errors=0:splits=" + sList.size());
          return;
        }
        if (event.hasErrors()) {
          log.warn("【表单校验存在错误】请下载错误明细 Excel: errorReportFileId={} (共 {} 行错误)",
              event.errorReportFileId(), event.errorCount());
          fileAuditTrail.add("PARSED:" + event.aggregateId() + ":errors=" + event.errorCount());
          return;
        }

        FileWorkflowDemoService svc = fileWorkflowDemoServiceProvider.getObject();
        String planCode = event.bizContext().getOrDefault("planCode", "0200010001");
        List<FileParsedIntegrationEvent.SplitArtifact> splits =
            (event.splits() == null || event.splits().isEmpty())
                ? List.of(new FileParsedIntegrationEvent.SplitArtifact("DEFAULT", event.parsedDataFileId(), event.totalRows(), 0))
                : event.splits();

        for (FileParsedIntegrationEvent.SplitArtifact split : splits) {
          ApplyId applyId = svc.createApplyFromParsedForm(
              event.aggregateId() + "-" + split.splitKey(), planCode, split.rowCount());
          log.info("【按拆分维度推进申请单】splitKey={}, applyId={}, parsedDataFileId={}, rowCount={}",
              split.splitKey(), applyId.value(), split.parsedDataFileId(), split.rowCount());

          // 联调时自动拉取拆分数据并回填生成标准 Excel（若在纯单测中无真实 file-service 可忽略）
          try {
            List<JsonNode> records = svc.fetchParsedRows(split.parsedDataFileId());
            List<Map<String, Object>> detailRows = new ArrayList<>();
            Map<String, Object> headerData = new LinkedHashMap<>();
            for (JsonNode rec : records) {
              String rt = rec.path("recordType").asText();
              if ("ROW".equals(rt)) {
                detailRows.add(objectMapper.convertValue(rec.get("data"), MAP_TYPE));
              } else if ("SUMMARY".equals(rt) && rec.has("header")) {
                headerData.putAll(objectMapper.convertValue(rec.get("header"), MAP_TYPE));
              }
            }
            if (!detailRows.isEmpty()) {
              FileDtos.FileGenerateResponse gen = svc.generateStandardForm(new FileDtos.FileGenerateRequest(
                  event.bizType(), event.bizContext(), "enterprise-annuity-enroll-template",
                  "EXCEL", "标准回执_" + split.splitKey() + ".xlsx", "demo-app",
                  headerData, detailRows));
              log.info("【自动生成标准表单完成】splitKey={}, generatedFileId={}, filename={}",
                  split.splitKey(), gen.fileId(), gen.filename());
            }
          } catch (Exception ex) {
            log.debug("跳过自动拉取/生成（单测或未启动 file-service）: {}", ex.getMessage());
          }
        }
        fileAuditTrail.add("PARSED:" + event.aggregateId() + ":errors=0:splits=" + splits.size());
      }
    };
  }

  public List<String> getFileAuditTrail() {
    return List.copyOf(fileAuditTrail);
  }

  public void clearFileAuditTrail() {
    fileAuditTrail.clear();
  }
}
