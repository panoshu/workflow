package com.alpha.kernel.starter;

import com.alpha.core.config.api.ConfigClient;
import com.alpha.kernel.application.port.StepUiSchemaPort;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 基于 core/config（ConfigClient + JetCache 多级缓存）的动态步骤 UI 字段与文案解析器。
 *
 * <p>规则存放于配置中心键 {@code annuity.ui.rules.<bizType>.<stepCode>}（兜底 {@code annuity.ui.rules.DEFAULT.<stepCode>}），
 * 按 6 维业务要素加权匹配，低权重打底、高权重增量覆盖局部字段，并支持 {@code {{var}}} 上下文占位符替换。
 */
public class ConfigBackedStepUiSchemaAdapter implements StepUiSchemaPort {

  private static final Logger log = LoggerFactory.getLogger(ConfigBackedStepUiSchemaAdapter.class);
  private static final String PREFIX = "annuity.ui.rules.";

  private final ConfigClient configClient;
  private final ObjectMapper objectMapper;

  public ConfigBackedStepUiSchemaAdapter(ConfigClient configClient, ObjectMapper objectMapper) {
    this.configClient = configClient;
    this.objectMapper = objectMapper;
  }

  @Override
  public Map<String, Object> resolveUiSchema(
      String bizType,
      String stepCode,
      String customerCode,
      String productCode,
      String planCode,
      String operationMode,
      String accountManagerCode,
      Map<String, Object> baseUiSchema) {
    Map<String, Object> merged = new LinkedHashMap<>();
    if (baseUiSchema != null) {
      deepMerge(merged, baseUiSchema);
    }

    List<Map<String, Object>> rules = new ArrayList<>();
    loadRules(PREFIX + "DEFAULT." + stepCode).ifPresent(rules::addAll);
    if (bizType != null && !bizType.isBlank()) {
      loadRules(PREFIX + bizType + "." + stepCode).ifPresent(rules::addAll);
    }

    record MatchedRule(int weight, int order, Map<String, Object> body) {}
    List<MatchedRule> matched = new ArrayList<>();
    for (int i = 0; i < rules.size(); i++) {
      Map<String, Object> rule = rules.get(i);
      int weight = computeWeight(rule, customerCode, productCode, planCode, operationMode, accountManagerCode);
      if (weight >= 0) {
        Map<String, Object> clean = new LinkedHashMap<>(rule);
        clean.remove("customerCode");
        clean.remove("productCode");
        clean.remove("planCode");
        clean.remove("operationMode");
        clean.remove("accountManagerCode");
        matched.add(new MatchedRule(weight, i, clean));
      }
    }

    matched.sort(Comparator.comparingInt(MatchedRule::weight).thenComparingInt(MatchedRule::order));
    for (MatchedRule mr : matched) {
      deepMerge(merged, mr.body());
    }

    Map<String, String> vars = new HashMap<>();
    vars.put("bizType", safe(bizType));
    vars.put("stepCode", safe(stepCode));
    vars.put("customerCode", safe(customerCode));
    vars.put("productCode", safe(productCode));
    vars.put("planCode", safe(planCode));
    vars.put("operationMode", safe(operationMode));
    vars.put("accountManagerCode", safe(accountManagerCode));

    @SuppressWarnings("unchecked")
    Map<String, Object> rendered = (Map<String, Object>) interpolate(merged, vars);
    return rendered;
  }

  private Optional<List<Map<String, Object>>> loadRules(String key) {
    return configClient.getString(key).flatMap(json -> {
      try {
        return Optional.of(objectMapper.readValue(json, new TypeReference<>() {}));
      } catch (Exception ex) {
        log.warn("解析步骤 UI 配置规则失败, key={}", key, ex);
        return Optional.empty();
      }
    });
  }

  private static int computeWeight(
      Map<String, Object> rule,
      String customerCode,
      String productCode,
      String planCode,
      String operationMode,
      String accountManagerCode) {
    int weight = 0;
    int w;
    if ((w = matchDim(rule.get("planCode"), planCode, 16)) < 0) return -1;
    weight += w;
    if ((w = matchDim(rule.get("customerCode"), customerCode, 8)) < 0) return -1;
    weight += w;
    if ((w = matchDim(rule.get("productCode"), productCode, 4)) < 0) return -1;
    weight += w;
    if ((w = matchDim(rule.get("operationMode"), operationMode, 2)) < 0) return -1;
    weight += w;
    if ((w = matchDim(rule.get("accountManagerCode"), accountManagerCode, 1)) < 0) return -1;
    weight += w;
    return weight;
  }

  private static int matchDim(Object expectedObj, String actual, int score) {
    if (expectedObj == null) return 0;
    String expected = expectedObj.toString().trim();
    if (expected.isEmpty() || "*".equals(expected)) return 0;
    return expected.equals(actual) ? score : -1;
  }

  @SuppressWarnings("unchecked")
  private static void deepMerge(Map<String, Object> target, Map<String, Object> overlay) {
    for (Map.Entry<String, Object> entry : overlay.entrySet()) {
      String key = entry.getKey();
      Object val = entry.getValue();
      if (val instanceof Map<?, ?> overlayMap && target.get(key) instanceof Map<?, ?> targetMap) {
        Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) targetMap);
        deepMerge(copy, (Map<String, Object>) overlayMap);
        target.put(key, copy);
      } else {
        target.put(key, val);
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static Object interpolate(Object node, Map<String, String> vars) {
    if (node instanceof String s) {
      String out = s;
      for (Map.Entry<String, String> e : vars.entrySet()) {
        out = out.replace("{{" + e.getKey() + "}}", e.getValue());
      }
      return out;
    }
    if (node instanceof Map<?, ?> map) {
      Map<String, Object> res = new LinkedHashMap<>();
      map.forEach((k, v) -> res.put(String.valueOf(k), interpolate(v, vars)));
      return res;
    }
    if (node instanceof List<?> list) {
      List<Object> res = new ArrayList<>(list.size());
      for (Object item : list) {
        res.add(interpolate(item, vars));
      }
      return res;
    }
    return node;
  }

  private static String safe(String val) {
    return val == null ? "" : val;
  }
}
