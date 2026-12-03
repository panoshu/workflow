package com.alpha.system;

import com.alpha.external.api.ExternalNotificationApi;
import com.alpha.system.notify.config.NotificationGovernanceProperties;
import io.github.danielliu1123.httpexchange.EnableExchangeClients;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(NotificationGovernanceProperties.class)
@EnableExchangeClients(clients = ExternalNotificationApi.class)
public class SystemServiceApplication {
  public static void main(String[] args) {
    SpringApplication.run(SystemServiceApplication.class, args);
  }
}
