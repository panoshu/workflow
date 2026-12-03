package com.alpha.auth.domain.service;

import com.alpha.auth.domain.model.AuthModels;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 计划可办业务类型多维度规则融合计算器（纯领域服务，无基础设施依赖）。
 *
 * <p>融合优先级遵循“粒度从粗到细、特例覆盖通用”原则：
 * <ol>
 *   <li>基础默认业务集：{@code ANNUITY_ENROLL}、{@code ANNUITY_PAY}、{@code ANNUITY_TRANSFER}</li>
 *   <li>{@link RuleDimension#OPERATION_MODE}（运作模式，如单受托 / 3+1）</li>
 *   <li>{@link RuleDimension#ACCOUNT_MANAGER}（账管人机构）</li>
 *   <li>{@link RuleDimension#PRODUCT}（年金产品）</li>
 *   <li>{@link RuleDimension#CUSTOMER}（企业客户）</li>
 *   <li>{@link RuleDimension#PLAN_OVERRIDE}（单计划特例覆盖，优先级最高）</li>
 * </ol>
 * 同优先级内先叠加 {@code allowBizTypes} 再剔除 {@code denyBizTypes}；
 * 高优先级维度可重新放行低优先级维度禁用的业务类型。
 */
public class PlanBizRuleEvaluator {

  public static final Set<String> DEFAULT_BIZ_TYPES =
      Set.of("ANNUITY_ENROLL", "ANNUITY_PAY", "ANNUITY_TRANSFER");

  private static boolean matches(AuthModels.PlanMetadata plan, AuthModels.PlanBizRule rule) {
    if (rule == null || rule.matchDimension() == null || rule.matchValue() == null) {
      return false;
    }
    return switch (rule.matchDimension().trim().toUpperCase()) {
      case "OPERATION_MODE" -> plan.operationMode() != null && plan.operationMode().equals(rule.matchValue());
      case "ACCOUNT_MANAGER" ->
          plan.accountManagerCode() != null && plan.accountManagerCode().equals(rule.matchValue());
      case "PRODUCT" -> plan.productCode() != null && plan.productCode().equals(rule.matchValue());
      case "CUSTOMER" -> plan.customerCode() != null && plan.customerCode().equals(rule.matchValue());
      case "PLAN_OVERRIDE" -> plan.planCode() != null && plan.planCode().equals(rule.matchValue());
      default -> false;
    };
  }

  public Set<String> evaluate(AuthModels.PlanMetadata plan, List<AuthModels.PlanBizRule> rules) {
    if (plan == null) {
      return Set.of();
    }
    Set<String> allowed = new HashSet<>(DEFAULT_BIZ_TYPES);
    if (rules == null || rules.isEmpty()) {
      return Set.copyOf(allowed);
    }

    rules.stream()
        .filter(rule -> matches(plan, rule))
        .sorted(Comparator.comparingInt(r -> RuleDimension.priorityOf(r.matchDimension())))
        .forEach(rule -> {
          if (rule.allowBizTypes() != null) {
            allowed.addAll(rule.allowBizTypes());
          }
          if (rule.denyBizTypes() != null) {
            allowed.removeAll(rule.denyBizTypes());
          }
        });
    return Set.copyOf(allowed);
  }

  /**
   * 规则匹配维度与融合优先级定义（扩展新维度时只需追加枚举并补充 matches 分支）
   */
  public enum RuleDimension {
    OPERATION_MODE(10),
    ACCOUNT_MANAGER(20),
    PRODUCT(30),
    CUSTOMER(40),
    PLAN_OVERRIDE(50);

    private final int priority;

    RuleDimension(int priority) {
      this.priority = priority;
    }

    public static int priorityOf(String rawDimension) {
      if (rawDimension == null) {
        return Integer.MAX_VALUE;
      }
      try {
        return RuleDimension.valueOf(rawDimension.trim().toUpperCase()).priority();
      } catch (IllegalArgumentException ex) {
        return Integer.MAX_VALUE;
      }
    }

    public int priority() {
      return priority;
    }
  }
}
