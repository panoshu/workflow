package com.alpha.demo.handler;

import com.alpha.core.event.api.DomainEventHandler;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.demo.service.FileWorkflowDemoService;
import com.alpha.file.api.event.FileParsedIntegrationEvent;
import com.alpha.file.api.event.FileUploadedIntegrationEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
public class FileWorkflowEventHandler {

  private final BusinessIdContext businessIdContext;
  private final org.springframework.beans.factory.ObjectProvider<FileWorkflowDemoService> fileWorkflowDemoServiceProvider;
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
        log.info("【文件上传事件消费】fileId={}, usage={}, filename={}, traceBizId={}",
            event.aggregateId(), event.fileUsage(), event.originalFilename(), bizId);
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
        log.info("【表单解析事件消费】fileId={}, parsedDataFileId={}, totalRows={}, errorCount={}",
            event.aggregateId(), event.parsedDataFileId(), event.totalRows(), event.errorCount());
        if (event.errorCount() == 0) {
          String planCode = event.bizContext().getOrDefault("planCode", "0200010001");
          fileWorkflowDemoServiceProvider.getObject().createApplyFromParsedForm(event.aggregateId(), planCode, event.totalRows());
        }
        fileAuditTrail.add("PARSED:" + event.aggregateId() + ":errors=" + event.errorCount());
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
