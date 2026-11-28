package com.alpha.external;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * ExternalApplication
 *
 * @author <a href="mailto: admin@panoshu.top">panoshu</a>
 * @since 2026/11/27 22:47
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ExternalApplication {
  static void main(String[] args) {
    SpringApplication.run(ExternalApplication.class, args);
  }
}
