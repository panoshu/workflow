# observability-spring-boot-starter 技术规范与使用指南

## 1. 模块定位与核心功能
`observability-spring-boot-starter` 是 `alpha` 框架的全链路可观测性与业务上下文传递组件，解决微服务跨线程、跨进程调用时 `BusinessId` 丢失、日志难以串联以及上下游边界污染问题。

### 核心功能
1. **业务 ID（BusinessId）生命周期管理**：提供 `BusinessIdContext` 接口，支持基于作用域（`callWith` / `runWith` / `openScope`）的上下文绑定，退出作用域（含异常路径）时自动恢复外层上下文。
2. **强类型领域标识兼容**：原生重载支持 `Identifier<String>`（如 `ApplyId`、`BatchId`）及 `currentAs(Mapper)`，消除应用层 `.value()` 拆箱样板代码。
3. **跨线程自动传播**：通过 `TaskDecorator` 装饰 Spring 异步线程池，确保 `@Async` 及异步任务自动继承父线程的 `BusinessId`、SLF4J `MDC` 与 OpenTelemetry `Context`。
4. **跨进程自动透传**：
   - **入站（Ingress）**：自动解析 HTTP 请求头 `X-Business-Id`（若缺失则回退读取 W3C `baggage`），校验合法性后绑定至当前请求线程，并在响应返回时将最新 `BusinessId` 回写至响应头 `X-Business-Id`（支持业务处理过程中从父 `BatchId` 切换为子 `ApplyId`）。
   - **出站（Egress）**：自动拦截 `RestClient` / HTTP 客户端请求，将当前 `BusinessId` 注入请求头 `X-Business-Id` 及标准 W3C `baggage`。
5. **安全防注入校验**：内置 `BusinessIdValidator`（正则 `^[A-Za-z0-9._:-]{1,64}$`），阻断 CRLF 日志注入与超长非法字符。

---

## 2. 架构设计与模块划分

### 模块依赖拓扑
```text
com.alpha:domain (Identifier<T>)
       ▲
       │
com.alpha:observability-api (纯 Java 21 接口层：BusinessIdContext, BusinessIdValidator)
       ▲
       │
com.alpha:observability-spring-boot-starter (基础设施实现：OtelBusinessIdContext, 拦截器, TaskDecorator, 自动装配)

```

### 关键实现组件

| 组件类名 | 职责说明 |
| --- | --- |
| `BusinessIdContext` | 面向应用层暴露的纯接口门面，隔离 OpenTelemetry 与 Servlet API。 |
| `BusinessIdValidator` | 统一常量定义（`HEADER_NAME = "X-Business-Id"`、`MDC_KEY = "businessId"`、`BAGGAGE_KEY = "business.id"`）及格式校验器。 |
| `OtelBusinessIdContext` | 基于 OpenTelemetry `Baggage` + `Context` + SLF4J `MDC` 的实现类。 |
| `BusinessIdIngressInterceptor` | Spring MVC 拦截器（最高优先级），负责入站提取/校验与响应头回写。 |
| `BusinessIdRestClientCustomizer` | 自动为 `RestClient.Builder` 挂载出站透传拦截器。 |
| `ContextPropagatingTaskDecorator` | 捕获提交任务瞬间的 OTel `Context` 与 `MDC`，在工作线程执行期间恢复并清理。 |

---

## 3. 接入与标准用法

### 3.1 Maven 依赖引入

* **Domain / Application 层**（仅需引入纯 API）：
```xml
<dependency>
  <groupId>com.alpha</groupId>
  <artifactId>observability-api</artifactId>
</dependency>

```


* **Spring Boot 启动模块**：
```xml
<dependency>
  <groupId>com.alpha</groupId>
  <artifactId>observability-spring-boot-starter</artifactId>
</dependency>

```



### 3.2 应用层代码规范（Agent 生成代码强制遵守）

1. **禁止直接操作 `MDC.put("businessId", ...)**`，必须通过注入 `BusinessIdContext` 管理作用域。
2. **优先使用强类型 `Identifier<String>` 重载**：
```java
@Service
@RequiredArgsConstructor
public class ApplyService {
  private final BusinessIdContext businessIdContext;

  public ApplyId createApply(BatchId batchId) {
    ApplyId applyId = new ApplyId("APP202611280001");
    // 进入子业务ID作用域，退出时自动恢复外层 batchId
    return businessIdContext.callWith(applyId, () -> {
      // 读取当前强类型 ID
      Optional<ApplyId> current = businessIdContext.currentAs(ApplyId::new);
      return applyId;
    });
  }
}

```


3. **日志格式配置（`application.yml`）**：
```yaml
logging:
  pattern:
    console: "%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level [trace:%X{trace_id:-},biz:%X{businessId:-}] %logger{36} - %msg%n"

```



---

## 4. 配置项与扩展点

### 4.1 配置属性

```yaml
alpha:
  observability:
    business-id:
      enabled: true # 是否启用 BusinessId 自动装配，默认 true

```

### 4.2 扩展点（SPI / Bean 覆盖）

| 扩展点 | 类型 | 扩展方式与用途 |
| --- | --- | --- |
| `BusinessIdContext` | Bean 替换（`@ConditionalOnMissingBean`） | 自定义替换底层上下文存储介质（如非 OTel 环境实现）。 |
| `TaskDecorator` | Bean 注入（`@ConditionalOnMissingBean`） | Spring Boot 会自动将容器中唯一的 `TaskDecorator` 绑定到默认 `applicationTaskExecutor`；若业务自定义了线程池，需手动调用 `executor.setTaskDecorator(taskDecorator)`。 |
| `RestClientCustomizer` | 多 Bean 协作 | 声明自定义 `RestClient.Builder` 时，务必通过 Spring 注入的 `RestClient.Builder` 原型实例构建，以自动继承出站透传拦截器。 |
