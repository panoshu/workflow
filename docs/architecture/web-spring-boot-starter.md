# web-spring-boot-starter 技术规范与使用指南

## 1. 模块定位与核心功能
`web-spring-boot-starter` 是 `alpha` 框架的 HTTP 接口层基础设施组件，提供统一响应体包装、标准分页模型、错误码体系以及全局异常兜底处理，确保所有微服务对外暴露一致的 RESTful 协议与错误语义。

### 核心功能
1. **统一响应结构 `ApiResult<T>`**：不可变 `record` 结构，强制约束成功/失败状态不变式（`isSuccess == true` 当且仅当 `code == "WEB.0000"`；失败响应 `data` 必须为 `null`），提供声明式 RPC 拆箱方法（`requireData()`、`findData()`、`orElse(...)`）。
2. **标准分页模型 `PageResult<T>` & `PageQuery`**：不可变分页响应，自动将 `records` 规范化为非空不可变列表，内置 `map(...)` 视图转换与 `totalPages()` / `hasNext()` 计算。
3. **全局异常处理 `GlobalExceptionHandler`**：统一拦截参数校验失败（`MethodArgumentNotValidException` / `ConstraintViolationException`）、业务异常（`BaseException`）及未知系统异常（`500`），自动提取字段级错误明细 `FieldViolation`，并在日志中保留当前线程的 `BusinessId` 染色。
4. **Http Interface 声明式外部客户端支持**：规范化配置基于 `RestClient` + `HttpServiceProxyFactory` 的外部接口代理，自动携带上游链路追踪与 `X-Business-Id`。

---

## 2. 架构设计与核心模型

### 2.1 `ApiResult<T>` 契约定义（`com.alpha.core.web.api.ApiResult`）
```java
public record ApiResult<T>(
    boolean isSuccess,
    String code,
    String message,
    T data,
    List<FieldViolation> details,
    String traceId,
    Instant timestamp
)

```

* **静态工厂方法**：
* `ApiResult.success()` / `ApiResult.success(T data)` / `ApiResult.success(T data, String traceId)`
* `ApiResult.failure(ErrorDefinition error)` / `ApiResult.failure(ErrorDefinition error, String message)` / `ApiResult.failure(ErrorDefinition error, List<FieldViolation> details)`


* **RPC 响应安全拆箱方法**（供调用下游微服务后提取数据）：
* `T requireData()`：若 `!isSuccess` 或 `data == null`，抛出异常阻止空指针向后扩散。
* `Optional<T> findData()`：失败抛异常，成功且允许 `data == null` 时返回 `Optional`。
* `T orElse(T fallback)`：非核心查询失败时安全降级返回默认值。



### 2.2 `PageResult<T>` 契约定义（`com.alpha.core.page.PageResult`）

```java
public record PageResult<T>(List<T> records, long total, int page, int size)

```

* 列表字段组件名为 **`records()`**（非 `items` 或 `list`），构造器保证永远非 `null`。
* 工厂方法：`PageResult.of(records, total, pageQuery)`、`PageResult.empty(pageQuery)`、`PageResult.empty()`。

---

## 3. 接入与标准用法

### 3.1 Maven 依赖引入

```xml
<dependency>
  <groupId>com.alpha</groupId>
  <artifactId>web-spring-boot-starter</artifactId>
</dependency>

```

### 3.2 Controller 编写规范（Agent 生成代码强制遵守）

1. **所有 HTTP 接口必须返回 `ApiResult<T>**`，禁止直接裸露领域实体或原始对象。
2. **显式声明路径/查询参数名**：`@PathVariable("id")`、`@RequestParam("page")`，防止未开启 `-parameters` 编译选项时反射解析失败。
3. **响应 DTO 使用强类型 `record**`，禁止使用 `Map<String, Object>` 作为接口返回值。
```java
@RestController
@RequestMapping("/api/v1/batches")
@RequiredArgsConstructor
public class BatchController {

  private final BatchApplicationService batchService;

  @PostMapping("/{batchId}/applies")
  public ApiResult<ApplyCreationResult> createApply(
      @PathVariable("batchId") String batchId,
      @Valid @RequestBody CreateApplyRequest request) {
    return ApiResult.success(batchService.createApply(batchId, request));
  }
}

```



### 3.3 调用外部 HTTP 服务拆箱规范

```java
ApiResult<PageResult<PortfolioItemDTO>> response = tradeQueryApi.queryPortfolioBalance(query);
if (response == null) {
  throw new IllegalStateException("外部交易服务无响应");
}
PageResult<PortfolioItemDTO> page = response.requireData();
List<PortfolioItemDTO> records = page.records();

```

---

## 4. 配置项与扩展点

### 4.1 业务错误码扩展（`ErrorDefinition`）

各业务模块定义自己的错误码枚举并实现 `com.alpha.core.exception.ErrorDefinition`，抛出继承自 `BaseException` 的业务异常时，`GlobalExceptionHandler` 会自动将其映射为对应的 `ApiResult.failure(error, message)`。

```java
public enum TradeError implements ErrorDefinition {
  INSUFFICIENT_BALANCE("TRD.1001", "可用余额不足"),
  PORTFOLIO_LOCKED("TRD.1002", "组合已锁定禁止申赎");

  private final String code;
  private final String message;
  // 构造器与 getter...
}

```

### 4.2 全局异常处理与客户端代理扩展点

| 扩展点 | 方式 | 说明 |
| --- | --- | --- |
| `GlobalExceptionHandler` | `@ConditionalOnMissingBean` | 支持业务应用继承或替换默认异常处理器以定制特定异常的 HTTP 状态码映射。 |
| `HttpServiceProxyFactory` | `@Bean` 配置类 | 注入 Spring 提供的 `RestClient.Builder` 构建外部 `@HttpExchange` 接口代理，自动继承 `X-Business-Id` 透传与超时配置。 |
