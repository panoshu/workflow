package com.alpha.demo.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
public class FileClientConfig {

  @Bean
  @LoadBalanced
  public RestClient.Builder loadBalancedRestClientBuilder() {
    return RestClient.builder();
  }

  @Bean
  public RestClient fileServiceRestClient(
      RestClient.Builder restClientBuilder,
      @Value("${alpha.file.base-url:http://file-service}") String baseUrl) {
    return restClientBuilder.baseUrl(baseUrl).build();
  }
}
