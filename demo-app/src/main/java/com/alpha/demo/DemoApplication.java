package com.alpha.demo;

import com.alpha.external.api.ExternalOrgHierarchyApi;
import com.alpha.external.api.TradeQueryApi;
import com.alpha.file.api.client.FileServiceClient;
import io.github.danielliu1123.httpexchange.EnableExchangeClients;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@EnableAsync
@SpringBootApplication
@EnableExchangeClients(
    clients = {TradeQueryApi.class, ExternalOrgHierarchyApi.class, FileServiceClient.class})
public class DemoApplication {

  static void main(String[] args) {
    SpringApplication.run(DemoApplication.class, args);
  }
}
