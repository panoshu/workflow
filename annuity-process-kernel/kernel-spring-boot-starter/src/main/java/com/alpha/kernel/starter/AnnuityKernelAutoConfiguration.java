package com.alpha.kernel.starter;

import com.alpha.kernel.domain.service.ApplyFlowPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.web.client.RestClient;

@AutoConfiguration
@ComponentScan(basePackages = "com.alpha.kernel")
public class AnnuityKernelAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public ApplyFlowPolicy applyFlowPolicy() {
    return new ApplyFlowPolicy();
  }

  @Bean(name = "kernelFileRestClient")
  @ConditionalOnMissingBean(name = "kernelFileRestClient")
  public RestClient kernelFileRestClient(
      RestClient.Builder builder,
      @Value("${alpha.file.base-url:http://localhost:58085}") String baseUrl) {
    return builder.baseUrl(baseUrl).build();
  }
}
