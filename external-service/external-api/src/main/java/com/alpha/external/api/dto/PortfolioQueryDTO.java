package com.alpha.external.api.dto;

import com.alpha.core.page.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 5564 投资组合查询请求（分页复用）
 */
public record PortfolioQueryDTO(
    @NotBlank(message = "交易渠道不能为空")
    String channel,

    @NotBlank(message = "柜员号不能为空")
    String tellerNo,

    @NotBlank(message = "柜员姓名不能为空")
    String tellerName,

    @NotBlank(message = "企业客户号不能为空")
    @Size(max = 10, message = "企业客户号长度不能超过10")
    String enterpriseCustomerNo,

    @NotBlank(message = "企业计划号不能为空")
    @Size(max = 10, message = "企业计划号长度不能超过10")
    String enterprisePlanNo,

    @NotBlank(message = "年金产品编号不能为空")
    @Size(max = 6, message = "年金产品编号长度不能超过6")
    String annuityProductNo,

    @Size(max = 4, message = "账户编号长度不能超过4")
    String accountNo,

    @Valid
    PageQuery pageQuery
) {
  public PortfolioQueryDTO {
    if (pageQuery == null) {
      pageQuery = PageQuery.of(1, 20);
    }
  }

  /**
   * 常用查询工厂（不指定账户编号）
   */
  public static PortfolioQueryDTO of(
      String channel, String tellerNo, String tellerName,
      String enterpriseCustomerNo, String enterprisePlanNo, String annuityProductNo,
      int page, int size
  ) {
    return of(
        channel, tellerNo, tellerName,
        enterpriseCustomerNo, enterprisePlanNo, annuityProductNo,
        null, page, size
    );
  }

  /**
   * 全参数查询工厂（支持按 accountNo 过滤）
   */
  public static PortfolioQueryDTO of(
      String channel, String tellerNo, String tellerName,
      String enterpriseCustomerNo, String enterprisePlanNo, String annuityProductNo,
      String accountNo, int page, int size
  ) {
    return new PortfolioQueryDTO(
        channel, tellerNo, tellerName,
        enterpriseCustomerNo, enterprisePlanNo, annuityProductNo,
        accountNo, PageQuery.of(page, size)
    );
  }
}
