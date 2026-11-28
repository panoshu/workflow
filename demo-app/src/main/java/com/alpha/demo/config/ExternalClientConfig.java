package com.alpha.demo.config;

import com.alpha.external.api.TradeQueryApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

// 按你实际的 TradeQueryApi 包路径导入.api.TradeQueryApi;

@Configuration(proxyBeanMethods = false)
public class ExternalClientConfig {

  @Bean
  public TradeQueryApi tradeQueryApi(
      RestClient.Builder restClientBuilder,
      @Value("${alpha.external.trade.base-url:http://localhost:8081}") String baseUrl) {
    RestClient restClient = restClientBuilder.baseUrl(baseUrl).build();
    HttpServiceProxyFactory factory =
        HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build();
    return factory.createClient(TradeQueryApi.class);
  }
}
