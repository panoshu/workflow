# domain-event-spring-boot-starter 技术规范与使用指南

## 1. 模块定位与核心功能
`domain-event-spring-boot-starter` 是 `alpha` 框架的领域事件可靠投递与严格保序引擎，基于 **Transactional Outbox（本地事务发件箱）** 模式构建，在不依赖外部消息中间件的前提下，端到端保障**同一个 `businessId` 下的领域事件严格顺序发布与严格顺序消费**，并支持按需无侵入扩展 RocketMQ 顺序外发。

### 核心功能与保序防线
1. **同库同事务原子落盘**：聚合根产生的领域事件在业务数据库事务（`@Transactional`）内按产生先后顺序写入 `domain_event_outbox` 表，业务回滚则事件一同回滚，彻底杜绝幽灵事件或事件丢失。
2. **同 `businessId` 严格串行 + 队头阻塞（Head-of-Line Blocking）**：
   - 发件箱调度器（`OutboxRelayScheduler`）严格按自增主键 `id ASC` 扫描待投递记录。
   - **不同 `businessId` 之间并行投递**保证高吞吐；**同一 `businessId` 内部单线程按 `id` 升序逐条执行**。
   - 只要同一 `businessId` 的前序事件投递/消费失败，立即触发**队头阻塞**，暂停该 `businessId` 后续所有事件，直至前序事件指数退避重试成功后才继续投递，绝不乱序跳过。
3. **消费端幂等去重与上下文自动恢复**：
   - 投递前自动恢复事件产生时的 `BusinessIdContext`，确保消费者日志与下游调用链继承原 `BusinessId`。
   - 内置 `domain_event_consumed` 去重表（唯一键 `(event_id, consumer_name)`），与消费业务逻辑在同一本地事务内执行，防止网络重发导致重复消费。
4. **按需零耦合 RocketMQ 集成**：RocketMQ 依赖设为 `<optional>true</optional>`，仅当微服务引入 `rocketmq-spring-boot-starter` 时自动激活 `RocketMqOrderedEventTransport`（按 `businessId` 分区发送顺序消息）。

---

## 2. 架构设计与数据模型

### 2.1 模块依赖拓扑
```text
com.alpha:domain (AggregateRoot<ID>, DomainEventSource, DomainEvent)
       ▲
       │
com.alpha:domain-event-api (DomainEventPublisher, DomainEventHandler<E>, IntegrationEvent)
       ▲
       │
com.alpha:domain-event-spring-boot-starter (OutboxRepository, OutboxRelayScheduler, EventTransport, AutoConfiguration)

```

### 2.2 数据库表结构（MySQL 8.0+ / H2 兼容，UTC `DATETIME(6)`）

* **`domain_event_outbox`**：存储待投递与已投递事件，核心字段：`id`（自增定序主键）、`event_id`（唯一键）、`business_id`、`event_type`、`payload`（`MEDIUMTEXT`）、`occurred_at`（`DATETIME(6)` UTC）、`trace_parent`、`status`（`PENDING` / `SENT` / `DEAD`）、`retry_count`、`next_retry_at`（`DATETIME(6)` UTC）。
* **`domain_event_consumed`**：消费幂等去重表，核心字段：`event_id`、`consumer_name`（联合唯一索引 `uk_event_consumer`）、`business_id`、`consumed_at`。

---

## 3. 接入与标准用法

### 3.1 Maven 依赖引入

* **Domain / Application 层**（纯契约依赖）：
```xml
<dependency>
  <groupId>com.alpha</groupId>
  <artifactId>domain-event-api</artifactId>
</dependency>

```


* **Spring Boot 启动模块**：
```xml
<dependency>
  <groupId>com.alpha</groupId>
  <artifactId>domain-event-spring-boot-starter</artifactId>
</dependency>

```



### 3.2 领域层与发布端规范（Agent 生成代码强制遵守）

1. **聚合根继承 `com.alpha.core.domain.entity.AggregateRoot<ID>**`，内部通过 `registerEvent(...)` 按业务发生先后顺序登记事件；事件对象使用不可变 `record` 实现 `DomainEvent`（含 `Instant occurredAt()`）。
2. **应用层必须在 `@Transactional` 方法内调用 `domainEventPublisher.publishFrom(aggregate)**`（非事务环境下调用会抛出 `IllegalStateException`）：
```java
@Service
@RequiredArgsConstructor
public class ApplyApplicationService {

  private final BusinessIdContext businessIdContext;
  private final DomainEventPublisher domainEventPublisher;

  @Transactional(rollbackFor = Exception.class)
  public ApplyId createAndVerify(BatchId batchId, String portfolioCode) {
    ApplyId applyId = new ApplyId("APP202611280001");
    return businessIdContext.callWith(applyId, () -> {
      ApplyAggregate apply = ApplyAggregate.create(applyId, batchId.value(), portfolioCode);
      apply.verifyBalance(...); // 连续产生多个有序事件

      // 原子写入 Outbox 表，事务 Commit 后自动触发异步有序投递
      domainEventPublisher.publishFrom(apply);
      return applyId;
    });
  }
}

```



### 3.3 进程内顺序消费规范

实现 `DomainEventHandler<E>` 并注册为 Spring Bean：

```java
@Component
@RequiredArgsConstructor
public class ApplyCreatedEventHandler implements DomainEventHandler<ApplyCreatedEvent> {

  private final BusinessIdContext businessIdContext;

  @Override
  public Class<ApplyCreatedEvent> supportedEventType() {
    return ApplyCreatedEvent.class;
  }

  @Override
  public void handle(ApplyCreatedEvent event) {
    // 框架已自动恢复原 ApplyId 到 businessIdContext，且受 domain_event_consumed 幂等保护
    // 若此处抛出异常，将回滚去重记录并触发同 businessId 队头阻塞重试
  }
}

```

### 3.4 跨微服务 RocketMQ 外发与消费（按需启用）

1. **生产者**：引入 `rocketmq-spring-boot-starter`，让需要外发的事件实现 `IntegrationEvent`（指定 `topic()`）或在配置文件配置 `topic-mappings`，发布端 `ApplicationService` 代码无需任何修改。
2. **消费者**：在 `@RocketMQMessageListener(consumeMode = ConsumeMode.ORDERLY)` 中注入 `RocketMqEventConsumerSupport` 执行幂等与上下文恢复：
```java
consumerSupport.consumeIdempotently("MyConsumerName", messageExt, jsonPayload -> {
  // 已恢复 X-Business-Id 上下文并完成幂等占位
});

```



---

## 4. 配置项与扩展点

### 4.1 配置属性

```yaml
alpha:
  domain-event:
    enabled: true                  # 总开关，默认 true
    outbox:
      poll-interval-ms: 2000       # 定时兜底扫描间隔（毫秒），默认 2000（正常依赖 afterCommit 即时触发）
      batch-size: 100              # 单次扫描最大批量大小，默认 100
      max-retries: 6               # 最大重试次数，超过后标记为 DEAD 死信，默认 6
      base-backoff-ms: 1000        # 指数退避基数（毫秒），默认 1000（1s, 2s, 4s...）
      relay-threads: 4             # 并行处理不同 businessId 的工作线程数，默认 4
    rocketmq:
      enabled: true                # 引入 RocketMQ 依赖时是否启用顺序外发，默认 true
      send-timeout-ms: 3000        # 同步顺序发送超时时间（毫秒），默认 3000
      topic-mappings:              # 支持通过配置覆盖或绑定事件目标 Topic（格式: 事件全限定类名: Topic 或 Topic:Tag）
        com.alpha.demo.domain.ApplyCreatedEvent: "portfolio-events:APPLY_CREATED"

```

### 4.2 扩展点（SPI / Bean 覆盖）

| 扩展点 | 类型 | 扩展方式与用途 |
| --- | --- | --- |
| `EventTransport` | SPI 接口（`@ConditionalOnMissingBean`） | 替换或组合事件投递通道（如对接 Kafka、RabbitMQ 或自定义混合通道）。 |
| `DomainEventHandler<E>` | 多 Bean 扩展 | 任意业务模块注册多个实现类即可订阅同一领域事件，每个实现类通过 `consumerName()` 独立记录消费幂等状态。 |
| `domainEventRelayExecutor` | 线程池 Bean（`@ConditionalOnMissingBean(name = "domainEventRelayExecutor")`） | 自定义投递调度线程池参数与监控指标。 |
| `IntegrationEvent` | 领域事件标记接口 | 显式声明事件对外投递的 `topic()` 与 `tag()`，隔离内部领域事件与跨服务集成事件。 |
