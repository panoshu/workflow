package com.alpha.bff.internal;

import com.alpha.file.api.client.FormProfileClient;
import com.alpha.kernel.application.client.AnnuityProcessClient;
import com.alpha.system.api.SystemServiceClient;
import io.github.danielliu1123.httpexchange.EnableExchangeClients;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

@SpringBootApplication
@EnableExchangeClients(clients = {
    AnnuityProcessClient.class,
    SystemServiceClient.class,
    FormProfileClient.class
})
public class InternalBffApplication {

  public static void main(String[] args) {
    SpringApplication.run(InternalBffApplication.class, args);
  }

  /**
   * 为 @HttpExchange 底层 RestClient 开启 LoadBalancer 服务名解析
   */
  @Bean
  @LoadBalanced
  public RestClient.Builder loadBalancedRestClientBuilder() {
    return RestClient.builder();
  }

  /**
   * 自动透传当前请求的 HQ / BRANCH 认证头至下游 @HttpExchange 服务
   */
  @Bean
  public RestClientCustomizer bffHeaderForwardingCustomizer() {
    return builder -> builder.requestInterceptor((request, body, execution) -> {
      if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
        HttpServletRequest src = attrs.getRequest();
        for (String name : List.of("X-Channel", "X-Hq-Token", "X-Branch-Token", "X-Operator-Id")) {
          String val = src.getHeader(name);
          if (val != null && !val.isBlank()) {
            request.getHeaders().set(name, val);
          }
        }
      }
      return execution.execute(request, body);
    });
  }
}
