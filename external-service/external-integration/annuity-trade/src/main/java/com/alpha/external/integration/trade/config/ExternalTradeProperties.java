package com.alpha.external.integration.trade.config;

import com.alpha.external.integration.trade.protocol.TradeSource;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * 外部交易模块统一配置属性（prefix = "external.trade"）。
 */
@ConfigurationProperties(prefix = "external.trade")
public record ExternalTradeProperties(
    @DefaultValue("com.alpha.external.integration.trade.dto")
    List<String> dtoScanBasePackages,

    @DefaultValue("true")
    boolean failOnEmptyScan,

    @DefaultValue("7")
    String defaultReserved,

    @DefaultValue
    SourceProperties source
) {

  public ExternalTradeProperties {
    dtoScanBasePackages = (dtoScanBasePackages == null || dtoScanBasePackages.isEmpty())
        ? List.of("com.alpha.external.integration.trade.dto")
        : List.copyOf(dtoScanBasePackages);
    defaultReserved = (defaultReserved == null || defaultReserved.isBlank()) ? "7" : defaultReserved;
    source = source != null ? source : SourceProperties.defaults();
  }

  /**
   * 方便单元测试或非 Spring 环境快速构建默认配置。
   */
  public static ExternalTradeProperties defaults() {
    return new ExternalTradeProperties(
        List.of("com.alpha.external.integration.trade.dto"),
        true,
        "7",
        SourceProperties.defaults()
    );
  }

  /**
   * 根据当前环境配置生成默认的外部交易来源报文体。
   */
  public TradeSource toDefaultTradeSource() {
    return new TradeSource(
        source.networkName(),
        source.organName(),
        source.networkNo(),
        source.zoneNo(),
        source.zoneName(),
        source.tradeChannel(),
        source.tellerName(),
        source.tellerNo(),
        source.organNo()
    );
  }

  /**
   * 交易发起方默认上下文配置（external.trade.source.*）。
   */
  public record SourceProperties(
      @DefaultValue("yy") String networkName,
      @DefaultValue("股份有限公司") String organName,
      @DefaultValue("new") String networkNo,
      @DefaultValue("sh") String zoneNo,
      @DefaultValue("总部") String zoneName,
      @DefaultValue("7") String tradeChannel,
      @DefaultValue("sys") String tellerName,
      @DefaultValue("sys") String tellerNo,
      @DefaultValue("yl") String organNo
  ) {
    public static SourceProperties defaults() {
      return new SourceProperties(
          "yy", "股份有限公司", "new", "sh", "总部", "7", "sys", "sys", "yl"
      );
    }
  }
}
