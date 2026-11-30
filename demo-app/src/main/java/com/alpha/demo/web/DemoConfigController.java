package com.alpha.demo.web;

import com.alpha.core.config.api.ConfigClient;
import com.alpha.core.config.api.DictItem;
import com.alpha.core.web.api.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/demo/config")
@RequiredArgsConstructor
public class DemoConfigController {

  private final ConfigClient configClient;

  @GetMapping("/items/{key}")
  public ApiResult<String> getConfig(@PathVariable String key) {
    return ApiResult.success(configClient.getString(key, ""));
  }

  @PostMapping("/items")
  public ApiResult<Void> putConfig(@RequestBody ConfigReq req) {
    configClient.putConfig(req.key(), req.value(), req.description());
    return ApiResult.success(null);
  }

  @GetMapping("/dicts/{dictType}")
  public ApiResult<List<DictItem>> getDict(@PathVariable String dictType) {
    return ApiResult.success(configClient.getDictItems(dictType));
  }

  @PostMapping("/dicts")
  public ApiResult<Void> putDict(@RequestBody DictItem req) {
    configClient.putDictItem(req.dictType(), req.itemCode(), req.itemLabel(), req.sortOrder(), req.enabled());
    return ApiResult.success(null);
  }

  public record ConfigReq(String key, String value, String description) {}
}
