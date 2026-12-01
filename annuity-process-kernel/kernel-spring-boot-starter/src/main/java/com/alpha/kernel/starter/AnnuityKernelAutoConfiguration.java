package com.alpha.kernel.starter;

import com.alpha.core.config.api.ConfigClient;
import com.alpha.kernel.application.port.OperatorContextPort;
import com.alpha.kernel.application.port.StepUiSchemaPort;
import com.alpha.kernel.domain.service.ProcessOrchestrationDomainService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestContextHolder;

@AutoConfiguration
@ComponentScan(basePackages = "com.alpha.kernel")
public class AnnuityKernelAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public ProcessOrchestrationDomainService processOrchestrationDomainService() {
    return new ProcessOrchestrationDomainService();
  }

  @Bean
  @ConditionalOnMissingBean
  public OperatorContextPort operatorContextPort() {
    return () -> {
      if (RequestContextHolder.getRequestAttributes() instanceof NativeWebRequest webRequest) {
        String op = webRequest.getHeader("X-Operator-Id");
        if (op != null && !op.isBlank()) {
          return op;
        }
      }
      return "SYSTEM";
    };
  }

  @Bean
  @ConditionalOnBean(ConfigClient.class)
  @ConditionalOnMissingBean(StepUiSchemaPort.class)
  public StepUiSchemaPort configBackedStepUiSchemaPort(
      ConfigClient configClient, ObjectMapper objectMapper) {
    return new ConfigBackedStepUiSchemaAdapter(configClient, objectMapper);
  }

  @Bean(name = "kernelFileRestClient")
  @ConditionalOnMissingBean(name = "kernelFileRestClient")
  public RestClient kernelFileRestClient(
      RestClient.Builder builder,
      @Value("${alpha.file.base-url:http://file-service}") String baseUrl) {
    return builder.baseUrl(baseUrl).build();
  }
}
