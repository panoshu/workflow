package com.alpha.demo.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
public class FileClientConfig {

  @Bean
  public RestClient fileServiceRestClient(
      RestClient.Builder restClientBuilder,
      @Value("${alpha.file.base-url:http://127.0.0.1:58085}") String baseUrl) {
    return restClientBuilder.baseUrl(baseUrl).build();
  }
}
