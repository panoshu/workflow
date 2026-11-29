package com.alpha.demo.config;

import com.alpha.external.api.TradeQueryApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

// 按你实际的 TradeQueryApi 包路径导入.api.TradeQueryApi;

@Configuration(proxyBeanMethods = false)
public class ExternalClientConfig {

  @Bean
  public TradeQueryApi tradeQueryApi(RestClient.Builder restClientBuilder) { // 必须注入容器的 Builder Bean！
    RestClient restClient = restClientBuilder
        .baseUrl("http://localhost:8081")
        .build();
    RestClientAdapter adapter = RestClientAdapter.create(restClient);
    HttpServiceProxyFactory factory = HttpServiceProxyFactory.builderFor(adapter).build();
    return factory.createClient(TradeQueryApi.class);
  }
}
