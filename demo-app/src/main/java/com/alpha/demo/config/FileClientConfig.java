package com.alpha.demo.config;

import com.alpha.file.api.client.FileServiceClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@Configuration(proxyBeanMethods = false)
public class FileClientConfig {

  @Bean
  public RestClient fileServiceRestClient(
      RestClient.Builder restClientBuilder,
      @Value("${alpha.file.base-url:http://localhost:8085}") String baseUrl) {
    return restClientBuilder.baseUrl(baseUrl).build();
  }

  @Bean
  public FileServiceClient fileServiceClient(RestClient fileServiceRestClient) {
    RestClientAdapter adapter = RestClientAdapter.create(fileServiceRestClient);
    HttpServiceProxyFactory factory = HttpServiceProxyFactory.builderFor(adapter).build();
    return factory.createClient(FileServiceClient.class);
  }
}
