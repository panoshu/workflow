# Foundation Event — 企业级领域事件与可靠消息组件设计 SPEC

**文档类型：** 技术架构与实施规范  
**目标版本：** V1.0  
**适用技术栈：** Java 25、Spring Boot 3.5.x、Maven、MySQL 8.4、JdbcClient、RocketMQ  
**架构风格：** DDD、分层架构、Transactional Outbox、Inbox、At-Least-Once Delivery  
**核心要求：** 同一个聚合根的对外事件严格按照产生顺序投递和处理。

---

# 1. 项目目标

## 1.1 建设目标

建设一个业务无关、可扩展、轻量化的 Java 领域事件与可靠消息基础组件。

组件负责将业务领域模型产生的领域事件可靠地发布到消息中间件，并提供统一的消费端处理机制。

组件需要解决以下问题：

1. 领域事件的统一定义、收集和发布。
2. 领域事件与外部消息契约之间的边界管理。
3. 业务数据与待发送事件之间的事务一致性。
4. 多实例环境下的 Outbox 并发投递。
5. 同一个聚合根产生的多个事件严格按照顺序投递。
6. 消费端的消息幂等处理。
7. 同一个聚合根的事件严格按照顺序完成业务处理。
8. 消息发送失败、消费失败、服务重启等情况下的可靠恢复。
9. TraceId、CorrelationId、OperatorUserNo 等上下文信息自动捕获和传播。
10. 支持替换消息中间件，避免业务代码依赖 RocketMQ。
11. 提供明确的 Schema 版本管理和消息兼容策略。
12. 提供可观测性、故障排查和人工恢复能力。

## 1.2 设计原则

### 1.2.1 DDD 分层原则

- Domain 层只依赖 JDK。
- Domain 层不依赖 Spring、RocketMQ、JDBC、Jackson。
- Application 层依赖事件发布接口，不依赖消息中间件。
- Infrastructure 层负责 Outbox、Inbox 和持久化。
- Adapter 层负责消息中间件协议。
- Spring Boot 自动配置负责组装组件。

### 1.2.2 简单优先

不为了架构完整性引入不必要的抽象。

首期不引入：

- Spring Modulith Events。
- 独立本地事件总线。
- Event Sourcing。
- Workflow Engine。
- Quartz。
- 分布式事务。
- 通用消息路由 DSL。
- 动态事件注册中心。
- 复杂 UnitOfWork。
- 事件补偿框架。
- 独立 Delivery 表。
- 事件转换插件体系。
- 为所有事件强制创建独立 IntegrationEvent 类型。

### 1.2.3 可靠性优先

以下能力属于强制要求，不能为了减少代码而省略：

- Outbox 与业务数据同事务。
- Inbox 与消费者业务数据同事务。
- 多实例安全的 Lease。
- Lease Fencing。
- 消息唯一标识。
- 聚合根级别的事件序列。
- 同一聚合根的顺序投递。
- 同一聚合根的顺序消费。
- MQ 重试和死信处理。
- Schema 版本检查。
- 故障可观测和可恢复。

## 1.3 一致性语义

组件提供：

- 生产端：业务事务与 Outbox 原子提交。
- MQ 投递：至少一次。
- 消费端：至少一次接收、Inbox 幂等。
- 同一个聚合根：严格顺序投递和顺序处理。
- 不同聚合根：允许并行。
- 不同服务之间：不保证全局顺序。

不承诺端到端 Exactly Once。

MQ 发送成功但 Outbox 状态更新失败时，允许重复发送。通过 `eventId` 和 Inbox 消除重复业务处理。

---

# 2. 整体架构

## 2.1 生产端架构

```text
Application Service
       |
       | @Transactional
       |
       +---- Repository.save(aggregate)
       |
       +---- EventPublisher.publish(aggregate)
                       |
                       v
                 Event Core
                       |
             读取 DomainEvent
                       |
             查找发布定义
                       |
          +------------+------------+
          |                         |
       无发布定义                 有发布定义
          |                         |
      内部领域事件              生成 Payload
          |                         |
          |                  获取 EventContext
          |                         |
          |                  分配 AggregateSequence
          |                         |
          |                  生成 EventEnvelope
          |                         |
          |                  写入 Outbox
          |                         |
          +------------+------------+
                       |
                 业务事务提交
                       |
                       v
                 Outbox Worker
                       |
                  MySQL Polling
                       |
                  Lease + Fencing
                       |
                       v
                 RocketMQ Adapter
                       |
                  FIFO 消息投递
                       |
                       v
                    RocketMQ
```

## 2.2 消费端架构

```text
                  RocketMQ
                      |
                      v
              RocketMQ Adapter
                      |
                接收消息
                      |
                解析 Envelope
                      |
                      v
                   Event Core
                      |
             EventType / Schema
                      |
              查找 EventHandler
                      |
                      v
              Consumer Transaction
                      |
              +-------+-------+
              |               |
          Inbox 幂等       Sequence Guard
              |               |
              +-------+-------+
                      |
                  EventHandler
                      |
                  Repository
                      |
                  业务数据
                      |
                  事务提交
                      |
                      v
                  MQ ACK
```

## 2.3 Maven 模块

建议采用以下模块：

```text
foundation-event/
├── event-api/
├── event-core/
├── event-infrastructure-jdbc/
├── event-adapter-rocketmq/
├── event-spring-boot-autoconfigure/
├── event-spring-boot-starter/
└── event-test-support/
```

### event-api

纯 JDK 模块。

包含：

- DomainEvent
- DomainEventSource
- EventPublisher
- EventHandler
- DomainEventPublisherDefinition
- EventContext
- EventContextProvider
- EventEnvelope
- 事件相关基础异常
- 必要的基础类型

禁止依赖：

- Spring
- Jackson
- JdbcClient
- RocketMQ SDK
- Micrometer
- Lombok

### event-core

负责事件业务流程的核心协调。

包含：

- 领域事件读取。
- 发布定义注册。
- 事件类型匹配。
- Payload 转换。
- Envelope 组装。
- EventContext 获取。
- Outbox 写入流程协调。
- Handler 注册与查找。
- Schema 解析。
- 消费流程协调。

不直接依赖 RocketMQ。

### event-infrastructure-jdbc

负责可靠消息持久化。

包含：

- Outbox Repository。
- Inbox Repository。
- 聚合根事件序列分配。
- Outbox Lease。
- Outbox 状态更新。
- Consumer Sequence Cursor。
- JdbcClient 实现。
- MySQL DDL 和 SQL。

### event-adapter-rocketmq

负责 RocketMQ 适配。

包含：

- 消息生产者。
- FIFO 消息发送。
- 消费监听器。
- 顺序消费。
- ACK。
- 消费重试。
- DLQ 适配。
- MQ 消息属性映射。

业务模块不得直接依赖该模块。

### event-spring-boot-autoconfigure

负责：

- Spring Bean 自动装配。
- Mapper/Definition 自动发现。
- Handler 自动发现。
- 泛型解析。
- 重复定义检查。
- 配置绑定。
- Worker 生命周期管理。
- 定时调度。
- 事务管理。
- Micrometer Observation 集成。

### event-spring-boot-starter

只负责依赖聚合和自动配置导入，不放业务实现。

### event-test-support

提供：

- 测试事件。
- 测试聚合根。
- 内存测试适配器。
- 测试消息构造工具。
- Outbox/Inbox 测试辅助。
- 顺序和幂等测试工具。

---

# 3. 核心领域模型

## 3.1 DomainEvent

领域事件表达已经发生的领域事实。

```java
package com.example.foundation.event.api;

import java.time.Instant;

public interface DomainEvent {

  Instant occurredAt();
}
```

约束：

1. 领域事件必须是不可变对象。
2. 优先使用 Java record。
3. 必须提供 `occurredAt`。
4. `occurredAt` 在事件产生时确定。
5. 不允许在事件发布时补充发生时间。
6. 不要求所有领域事件都具备 UserNo、TraceId、CorrelationId。
7. 不允许领域事件直接依赖 Spring 或 MQ 类型。
8. 领域事件应描述已经发生的业务事实，而不是命令或待执行操作。

示例：

```java
public record AccountOpenedDomainEvent(
    AccountId accountId,
    CustomerId customerId,
    PlanId planId,
    Instant occurredAt
) implements DomainEvent {
}
```

领域事件的发生时间应使用 UTC 时间语义，使用 `Instant`。

领域事件不强制包含：

- eventId
- producer
- topic
- schemaVersion
- publishedAt
- operatorUserNo
- traceId
- correlationId

这些信息属于消息发布上下文，不属于领域事实本身。

## 3.2 DomainEventSource

组件不应该要求业务项目继承某个特定 AggregateRoot 基类。

定义纯 Java 接口：

```java
package com.example.foundation.event.api;

import java.util.List;

public interface DomainEventSource {

  List<DomainEvent> domainEvents();

  void clearDomainEvents();
}
```

业务项目现有 AggregateRoot 实现该接口即可。

示例：

```java
public abstract class AggregateRoot<ID>
    implements DomainEventSource {

  private final List<DomainEvent> domainEvents =
      new ArrayList<>();

  protected final void registerEvent(DomainEvent event) {
    domainEvents.add(Objects.requireNonNull(event));
  }

  @Override
  public final List<DomainEvent> domainEvents() {
    return List.copyOf(domainEvents);
  }

  @Override
  public final void clearDomainEvents() {
    domainEvents.clear();
  }
}
```

约束：

- 事件只能通过聚合根内部领域行为注册。
- 不允许 Application Service 随意修改聚合根事件集合。
- `domainEvents()` 必须返回不可修改的快照。
- `clearDomainEvents()` 只能由事件发布组件调用。
- 聚合根事件集合不作为持久化字段。
- 聚合根加载后不应恢复历史已发布事件。

### 3.2.1 事件清理规则

发布组件在以下条件全部满足后才清理事件：

1. 所有领域事件已完成分类。
2. 需要对外发布的事件已成功写入 Outbox。
3. 不需要对外发布的内部事件已完成跳过处理。
4. 本次发布流程没有发生异常。

任意一个事件的 Payload 转换或 Outbox 持久化失败，不能清理本次事件集合。

注意：清理内存事件与数据库事务提交并不是同一件事。

如果 Outbox 写入后业务事务最终回滚，内存中的事件可能已经清理。因此必须明确：

- 聚合根实例属于一次业务操作的工作对象。
- 事务回滚后不复用该聚合根实例。
- Repository 不得跨业务事务缓存并复用带有事件生命周期的聚合根实例。
- 不在首期引入复杂事件快照恢复机制。

这属于首期明确的生命周期约束。

## 3.3 DomainEventPublisherDefinition

领域事件不一定需要转换成另一种 Java 类型。

但是否允许对外发布必须显式定义。

定义：

```java
package com.example.foundation.event.api;

public interface DomainEventPublisherDefinition<
    D extends DomainEvent> {

  Class<D> domainEventType();

  String eventType();

  int schemaVersion();

  String topic();

  Object toPayload(D event);
}
```

职责：

- 声明哪个领域事件允许对外发布。
- 声明稳定的事件类型标识。
- 声明 Schema 版本。
- 声明逻辑 Topic。
- 生成对外消息 Payload。

### 3.3.1 直接发布

如果领域事件本身就是稳定的对外契约：

```java
@Override
public Object toPayload(AccountOpenedDomainEvent event) {
    return event;
}
```

不需要创建内容完全相同的 IntegrationEvent。

### 3.3.2 转换发布

如果对外消息需要独立结构：

```java
public record AccountOpenedIntegrationEvent(
    String accountId,
    String customerId,
    Instant occurredAt
) {
}
```

定义：

```java
@Override
public Object toPayload(AccountOpenedDomainEvent event) {
  return new AccountOpenedIntegrationEvent(
      event.accountId().value(),
      event.customerId().value(),
      event.occurredAt()
  );
}
```

### 3.3.3 发布定义约束

1. 一个 DomainEvent 类型最多存在一个发布定义。
2. 重复发布定义必须在应用启动时失败。
3. 没有发布定义的 DomainEvent 视为内部事件，不对外发布。
4. 不允许自动广播所有 DomainEvent。
5. `eventType` 使用稳定的业务标识。
6. 禁止使用 Java 类全限定名作为 `eventType`。
7. `schemaVersion` 从 1 开始。
8. 不允许通过反射猜测事件转换关系。
9. 不使用动态路由 DSL。
10. 不允许运行期间静默覆盖已注册定义。
11. `topic` 必须显式配置。
12. 同一个聚合根需要保持顺序的所有对外事件，必须进入同一个有序消息流。

最后一条是顺序保证的重要前提，详见第 8 章。

## 3.4 EventPublisher

```java
package com.example.foundation.event.api;

public interface EventPublisher {

  void publish(DomainEventSource source);
}
```

业务调用：

```java
@Transactional
public void openAccount(OpenAccountCommand command) {

    Account account = accountRepository.get(command.accountId());

    account.open();

    accountRepository.save(account);

    eventPublisher.publish(account);
}
```

约束：

- `publish()` 必须运行在业务数据库事务内。
- 不允许自行开启一个独立事务写 Outbox。
- 没有活动事务时必须快速失败。
- Outbox 写入必须加入当前业务事务。
- 一个业务事务可以多次调用 `publish()`。
- 一个业务事务可以发布多个聚合根。
- 一次发布中多个领域事件必须按照聚合根事件集合中的顺序处理。
- 一次发布中任意事件处理失败，整个业务事务回滚。

不允许：

```java
@Transactional(propagation = Propagation.REQUIRES_NEW)
public void publish(...) {
}
```

不允许通过异步线程执行 Outbox 写入。

---

# 4. EventContext 上下文设计

## 4.1 EventContext

```java
public record EventContext(
    String traceId,
    String correlationId,
    String operatorUserNo
) {
}
```

字段允许为空。

## 4.2 EventContextProvider

```java
public interface EventContextProvider {

    EventContext currentContext();
}
```

Event Core 只依赖接口，不直接依赖 Micrometer、Spring Security 或具体认证框架。

Spring 实现负责获取：

| 字段           | 来源               |
|----------------|--------------------|
| traceId        | Micrometer Tracing |
| correlationId  | 项目已有业务上下文 |
| operatorUserNo | 当前业务身份上下文 |

## 4.3 上下文捕获时机

必须在业务事务内、写入 Outbox 时捕获。

禁止在 Outbox Worker 中获取当前上下文。

原因：

Outbox Worker 可能运行在独立线程，原始请求上下文已经不存在。此时读取到的用户身份可能为空或错误。

上下文一旦写入 Envelope，后续重试必须复用同一份消息内容，不得重新生成。

## 4.4 operatorUserNo 规则

- 用户请求：使用当前实际操作人。
- 后台任务：允许为空，或由任务入口显式设置系统身份。
- MQ 消费后再次发布：默认使用当前消费操作上下文。
- 不允许无条件沿用原始生产者的 OperatorUserNo。
- 无法获取时允许为空。
- 不允许伪造用户编号。

OperatorUserNo 只是审计信息，不是授权凭证。

消费者不得仅凭消息中的 OperatorUserNo 执行权限判断。

## 4.5 上下文与 Micrometer

Spring Boot 实现可以复用项目已有的 Micrometer Tracing 和 Observation 集成。

不要在事件组件中重新维护一套 TraceContext。

对于后台 Worker，使用消息中固化的 TraceId 关联发送过程的 Observation；是否将其作为当前 Span 的 parent，还是作为
Link，需要根据项目现有 Tracing 规范处理。

---

# 5. EventEnvelope 消息模型

## 5.1 定义

```java
public record EventEnvelope(
    String eventId,
    String eventType,
    int schemaVersion,
    String producer,
    Instant occurredAt,
    Instant publishedAt,
    String aggregateType,
    String aggregateId,
    long aggregateSequence,
    String traceId,
    String correlationId,
    String operatorUserNo,
    JsonNode payload
) {
}
```

说明：

这里的 `JsonNode` 是消息传输层实现细节，不属于 `event-api`。

纯 Java API 中可以定义与 JSON 无关的消息模型，实际序列化模型由 event-core 或基础设施模块负责。

禁止将 Jackson 类型引入 Domain。

如果采用上述结构，EventEnvelope 应放在允许依赖 Jackson 的实现模块，而不是强行放入纯 JDK API。

## 5.2 字段说明

| 字段              | 说明                   |
|-------------------|------------------------|
| eventId           | 全局唯一消息 ID        |
| eventType         | 稳定的事件类型标识     |
| schemaVersion     | Payload Schema 版本    |
| producer          | 生产服务标识           |
| occurredAt        | 领域事实发生时间       |
| publishedAt       | 写入 Outbox 的时间     |
| aggregateType     | 聚合根类型             |
| aggregateId       | 聚合根 ID              |
| aggregateSequence | 当前聚合根对外事件序号 |
| traceId           | 链路追踪 ID            |
| correlationId     | 业务关联 ID            |
| operatorUserNo    | 实际操作人             |
| payload           | 对外消息内容           |

`aggregateSequence` 必须是同一聚合根有序消息流中的单调递增序号。

## 5.3 eventId

由事件发布组件生成。

要求：

- 全局唯一。
- 不使用 aggregateSequence 替代 eventId。
- 生产重试时必须保持不变。
- 同一个事件不能因为发送重试而生成新的 eventId。

可以使用项目统一 ID 组件生成 UUIDv7 或其他全局唯一 ID。

## 5.4 eventType

示例：

```text
account.opened
account.status-changed
employee.joined-plan
employee.transferred
plan.changed
```

不使用：

```text
com.example.account.domain.event.AccountOpenedDomainEvent
```

## 5.5 schemaVersion

每次对外 Payload 发生不兼容变更时升级版本。

建议：

- 新增可选字段：评估兼容性后可不升级，或按项目版本规范升级。
- 删除字段：不兼容变更，升级版本。
- 字段语义变化：不兼容变更，升级版本。
- 字段类型变化：不兼容变更，升级版本。

不能只依赖 Java 类名或 Jackson 默认行为来管理版本。

---

# 6. 生产端 Outbox 设计

## 6.1 数据表

首期采用三张生产端相关表：

1. `event_outbox`
2. `event_outbox_aggregate_cursor`
3. 消费端表 `event_inbox`、`event_inbox_aggregate_cursor` 在第 10 章定义。

不引入 `event_delivery`。

## 6.2 event_outbox

MySQL 8.4 DDL：

```sql
CREATE TABLE event_outbox
(
    id                 BIGINT        NOT NULL AUTO_INCREMENT,

    event_id           VARCHAR(64)   NOT NULL,

    event_type         VARCHAR(128)  NOT NULL,

    schema_version     INT           NOT NULL,

    producer           VARCHAR(128)  NOT NULL,

    topic              VARCHAR(128)  NOT NULL,

    aggregate_type     VARCHAR(128)  NOT NULL,

    aggregate_id       VARCHAR(128)  NOT NULL,

    aggregate_sequence BIGINT        NOT NULL,

    payload            JSON          NOT NULL,

    status             VARCHAR(16)   NOT NULL DEFAULT 'PENDING',

    retry_count        INT           NOT NULL DEFAULT 0,

    next_retry_at      DATETIME(3)   NOT NULL,

    lease_owner        VARCHAR(128)  NULL,

    lease_until        DATETIME(3)   NULL,

    lease_version      BIGINT        NOT NULL DEFAULT 0,

    created_at         DATETIME(3)   NOT NULL,

    published_at       DATETIME(3)   NULL,

    last_error         VARCHAR(2000) NULL,

    PRIMARY KEY (id),

    UNIQUE KEY uk_event_id (event_id),

    UNIQUE KEY uk_aggregate_sequence (
        producer,
        aggregate_type,
        aggregate_id,
        aggregate_sequence
        ),

    KEY                idx_outbox_poll (
        status,
        next_retry_at,
        id
    ),

    KEY                idx_outbox_aggregate (
        producer,
        aggregate_type,
        aggregate_id,
        aggregate_sequence,
        status
    )
) ENGINE = InnoDB;
```

字段约束：

- `event_id` 不可重复。
- 同一个生产服务、聚合根类型、聚合根 ID 下的 `aggregate_sequence` 不可重复。
- `payload` 保存完整 Envelope JSON。
- 重试不重新生成 Payload。
- `published_at` 仅表示 MQ 已确认接受消息。
- `FAILED` 不允许自动跳过。
- `last_error` 保存最后一次发送错误的摘要，不存储密码、Token 等敏感信息。

## 6.3 event_outbox_aggregate_cursor

该表负责为每个聚合根分配连续的对外事件序号。

```sql
CREATE TABLE event_outbox_aggregate_cursor (
    producer VARCHAR(128) NOT NULL,

    aggregate_type VARCHAR(128) NOT NULL,

    aggregate_id VARCHAR(128) NOT NULL,

    last_sequence BIGINT NOT NULL DEFAULT 0,

    updated_at DATETIME(3) NOT NULL,

    PRIMARY KEY (
        producer,
        aggregate_type,
        aggregate_id
    )
) ENGINE = InnoDB;
```

### 6.3.1 为什么需要独立 Cursor

不能使用：

```sql
SELECT MAX(aggregate_sequence) + 1
FROM event_outbox;
```

原因：

- 并发事务可能获取相同序号。
- 查询成本随历史数据增加。
- 无法安全处理尚未提交的序号。
- 依赖历史 Outbox 数据保留策略。

也不建议简单使用数据库 AUTO_INCREMENT 作为聚合根序号，因为它不能保证同一聚合根的连续性和事务回滚后的序号语义。

独立 Cursor 可以在业务事务内锁定并更新。

### 6.3.2 分配算法

在当前业务事务中执行：

```sql
INSERT INTO event_outbox_aggregate_cursor (
    producer,
    aggregate_type,
    aggregate_id,
    last_sequence,
    updated_at
)
VALUES (?, ?, ?, 0, NOW(3))
ON DUPLICATE KEY UPDATE
    updated_at = updated_at;
```

随后：

```sql
SELECT last_sequence
FROM event_outbox_aggregate_cursor
WHERE producer = ?
  AND aggregate_type = ?
  AND aggregate_id = ?
FOR UPDATE;
```

假设本次需要发布 N 个外部事件：

```text
firstSequence = last_sequence + 1

event[0] = firstSequence
event[1] = firstSequence + 1
...
event[N-1] = firstSequence + N - 1
```

最后：

```sql
UPDATE event_outbox_aggregate_cursor
SET last_sequence = ?,
    updated_at = NOW(3)
WHERE producer = ?
  AND aggregate_type = ?
  AND aggregate_id = ?;
```

Cursor 更新和 Outbox 插入必须处于同一个业务事务。

事务回滚时，Cursor 更新也回滚。

### 6.3.3 并发约束

同一聚合根的并发业务修改必须首先经过聚合根自身的并发控制：

- 优先使用现有 Repository 的乐观锁 Version。
- 必要时使用行锁。
- 乐观锁冲突必须使业务事务回滚。

业务事务应先完成聚合根持久化，再调用 EventPublisher。

这样，两个并发事务修改同一个聚合根时，不能出现后提交的业务状态先获取较小事件序号的情况。

事件序号分配是同一业务事务内的第二层顺序保障，不替代聚合根自身的并发控制。

## 6.4 发布流程

`EventPublisher.publish()` 必须执行以下步骤：

1. 检查当前是否存在业务事务。
2. 获取聚合根事件快照。
3. 如果事件集合为空，直接返回。
4. 读取发布定义。
5. 按原始事件顺序遍历事件。
6. 无发布定义的事件作为内部事件跳过。
7. 有发布定义的事件转换为 Payload。
8. 检查事件类型、版本、Topic、Payload。
9. 按聚合根和 Topic 统计本次需要发布的事件。
10. 为每个有序消息流分配序号。
11. 获取 EventContext。
12. 生成 eventId 和 Envelope。
13. 将完整 Envelope 写入 Outbox。
14. 全部成功后清理聚合根事件。
15. 由业务事务统一提交。

任意步骤失败都必须抛出异常，使业务事务回滚。

### 6.4.1 同一聚合根多次 publish

允许：

```java
@Transactional
public void execute() {

    Account account = repository.get(...);

    account.open();

    repository.save(account);

    eventPublisher.publish(account);

    account.changeStatus(...);

    repository.save(account);

    eventPublisher.publish(account);
}
```

要求：

- 第一次 publish 清理第一次产生的事件。
- 第二次 publish 只处理第二次产生的事件。
- Cursor 在同一事务中持续持有锁或按事务隔离机制安全更新。
- 第二次事件序号必须大于第一次。
- 不允许重复发布第一次已经处理的事件。

### 6.4.2 多个聚合根

同一业务事务可以发布多个聚合根。

```java
eventPublisher.publish(account);
eventPublisher.publish(employee);
eventPublisher.publish(plan);
```

每个聚合根拥有独立的序列。

不同聚合根之间不建立顺序依赖。

如果业务确实要求多个聚合根之间有全局顺序，应重新评估业务建模，不能利用本组件的聚合根级顺序保证推导出来。

---

# 7. Outbox Worker

## 7.1 职责

Outbox Worker 只负责：

- 扫描待发送消息。
- 获取发送 Lease。
- 按聚合根顺序投递。
- 更新 Outbox 状态。
- 处理失败重试。
- 处理 Lease 超时。

不负责：

- 重新组装 Envelope。
- 读取当前用户上下文。
- 重新执行领域事件转换。
- 修改业务数据。
- 生成新的 eventId。

## 7.2 状态

```text
PENDING
   |
   v
PROCESSING
   |
   +------ MQ 成功 ------> PUBLISHED
   |
   +------ 可重试失败 ---> PENDING
   |
   +------ 达到最大次数 -> FAILED
```

Lease 超时：

```text
PROCESSING
   |
   | lease_until < NOW()
   v
允许重新领取
```

`FAILED` 是阻塞状态。

同一个聚合根后续事件不得越过 FAILED 事件。

## 7.3 为什么不能仅依赖 ORDER BY

以下 SQL 不足以保证顺序：

```sql
SELECT *
FROM event_outbox
WHERE status = 'PENDING'
ORDER BY created_at;
```

原因是多个 Worker 可能并发领取同一个聚合根的不同事件。

例如：

```text
Worker A 领取 sequence=1
Worker B 领取 sequence=2

Worker B 先发送成功
Worker A 后发送成功
```

最终 MQ 接收到的顺序可能是 2、1。

因此必须使用聚合根级别的发送互斥。

## 7.4 顺序投递规则

必须同时满足：

1. 同一个聚合根同一时间最多只能有一条 Outbox 消息处于 PROCESSING。
2. 只有同一聚合根尚未完成的最早序号消息可以被领取。
3. 前一条消息未成功发送，后一条消息不能发送。
4. 只有收到 MQ 明确成功确认后，才能将消息标记为 PUBLISHED。
5. 发送失败时，后续事件必须等待。
6. 前一条消息进入 FAILED 时，后续事件保持阻塞。

### 7.4.1 领取事务

采用 MySQL 8.4 的 `FOR UPDATE SKIP LOCKED`。

建议使用短事务完成领取：

1. 开启事务。
2. 查询可领取的候选消息。
3. 确认不存在更早的未完成事件。
4. 更新状态为 PROCESSING。
5. 设置 lease_owner。
6. 设置 lease_until。
7. lease_version 自增。
8. 提交事务。
9. 在事务外发送 MQ。

禁止在持有数据库行锁期间等待网络发送。

### 7.4.2 候选消息逻辑

一个候选事件必须满足：

- 状态为 PENDING 且到达 `next_retry_at`。
- 或者状态为 PROCESSING 但 Lease 已超时。
- 不存在相同聚合根、序号更小且状态不为 PUBLISHED 的事件。
- 不存在相同聚合根的其他有效 PROCESSING Lease。

示意 SQL：

```sql
SELECT o.id
FROM event_outbox o
WHERE (
    (o.status = 'PENDING'
        AND o.next_retry_at <= NOW(3))
        OR
    (o.status = 'PROCESSING'
        AND o.lease_until < NOW(3))
    )
  AND NOT EXISTS (SELECT 1
                  FROM event_outbox earlier
                  WHERE earlier.producer = o.producer
                    AND earlier.aggregate_type = o.aggregate_type
                    AND earlier.aggregate_id = o.aggregate_id
                    AND earlier.aggregate_sequence < o.aggregate_sequence
                    AND earlier.status <> 'PUBLISHED')
ORDER BY o.id
LIMIT ? FOR UPDATE SKIP LOCKED;
```

实现时需要特别注意：

- 查询和更新必须处于同一个短事务。
- 领取数量不能导致单个聚合根的多条消息同时进入 PROCESSING。
- 可以先领取候选聚合根，再在同一事务内领取该聚合根最早的待处理消息。
- 领取 SQL 应结合 MySQL 实际执行计划和并发测试验证。
- 不允许通过简单的批量 UPDATE 领取一批消息而忽略聚合根互斥。

建议 Worker 一次领取一批不同聚合根的首条事件，而不是一次领取同一个聚合根的多条事件。

## 7.5 Lease 与 Fencing

领取消息时：

```sql
UPDATE event_outbox
SET status        = 'PROCESSING',
    lease_owner   = ?,
    lease_until   = ?,
    lease_version = lease_version + 1
WHERE id = ?;
```

Worker 必须记录本次领取的：

- id
- lease_owner
- lease_version

发送成功后：

```sql
UPDATE event_outbox
SET status       = 'PUBLISHED',
    published_at = NOW(3),
    lease_owner  = NULL,
    lease_until  = NULL,
    last_error   = NULL
WHERE id = ?
  AND status = 'PROCESSING'
  AND lease_owner = ?
  AND lease_version = ?;
```

只有影响行数为 1 才表示当前 Worker 仍然拥有该任务的状态更新权。

如果影响行数为 0：

- 说明 Lease 已过期或已被其他 Worker 接管。
- 当前 Worker 不得继续修改该记录状态。
- 记录必要的诊断信息。
- 不得覆盖新 Worker 的状态。

### 7.5.1 为什么需要 lease_version

假设：

```text
Worker A 获得 lease_version=1
Worker A 发送过程卡住

Lease 过期

Worker B 获得 lease_version=2
Worker B 完成发送并更新状态

Worker A 恢复
```

如果没有 Fencing，Worker A 可能用旧结果覆盖 Worker B 的新状态。

`lease_version` 用于防止这种旧 Worker 写入。

注意：Fencing 只能保护数据库状态，不能阻止一个已经失去 Lease 的 Worker 在网络恢复后继续向 MQ 发送。

因此还需要 MQ 端按聚合根顺序的能力，以及消费端序列检查。

## 7.6 重试策略

建议采用指数退避并增加随机抖动。

例如：

```text
delay = min(
    initialDelay * 2^(retryCount - 1),
    maxDelay
) + jitter
```

默认建议：

| 配置           | 默认值 |
|----------------|-------:|
| initial-delay  |   1 秒 |
| max-delay      | 5 分钟 |
| max-retries    |     20 |
| lease-duration |  60 秒 |
| poll-interval  |   1 秒 |
| batch-size     |    100 |

这些值必须可配置。

达到最大重试次数：

```text
PROCESSING -> FAILED
```

FAILED 消息必须阻塞该聚合根后续事件。

不得自动跳过。

## 7.7 MQ 发送成功但状态更新失败

这是至少一次投递必须接受的情况：

```text
MQ 已接收 sequence=1

服务宕机

Outbox 仍然是 PROCESSING

Lease 过期

重新发送 sequence=1
```

MQ 可能收到重复消息。

要求：

- 重试必须使用相同 eventId。
- 必须使用相同 aggregateSequence。
- 必须使用相同 Envelope。
- MQ Adapter 不得重新生成消息 ID。
- 消费端必须依靠 Inbox 幂等。

---

# 8. 同一个聚合根的严格顺序保证

这是本项目的核心业务约束。

## 8.1 顺序保证范围

保证：

```text
同一个 producer
    +
同一个 aggregateType
    +
同一个 aggregateId
```

对应的所有对外事件按照：

```text
aggregateSequence = 1, 2, 3, 4...
```

严格顺序投递和处理。

不保证：

- 不同聚合根之间的顺序。
- 不同 Topic 之间的顺序。
- 不同 Producer 之间的顺序。
- 全局事件顺序。

## 8.2 Topic 约束

**同一个聚合根需要保持顺序的全部对外事件，必须发布到同一个逻辑 Topic。**

例如：

```text
Account
    |
    +-- AccountOpened       -> account-events
    |
    +-- AccountStatusChanged -> account-events
    |
    +-- AccountTransferred   -> account-events
```

不允许：

```text
AccountOpened        -> account-topic
AccountStatusChanged -> status-topic
AccountTransferred   -> transfer-topic
```

然后声称这三个 Topic 之间仍然具有严格顺序。

不同 Topic 是独立消息流，不能依赖它们的发送时间或 Broker 内部调度来保证跨 Topic 顺序。

启动时应检查同一聚合根的发布定义是否违反已声明的有序 Topic 约定。

如果同一个聚合根确实需要发布到不同 Topic，应视为不同有序消息流，并明确不提供跨 Topic 的顺序保证。

首期建议一个聚合根类型对应一个有序 Topic。

## 8.3 AggregateSequence

序号由生产端 Cursor 在业务事务中分配。

例如：

```text
Account A-1001

sequence=1 AccountOpened
sequence=2 AccountStatusChanged
sequence=3 AccountTransferred
sequence=4 AccountClosed
```

只有配置为对外发布的事件占用序号。

内部领域事件不占用外部消息序号。

这样可以保证同一外部消息流中的序号连续。

## 8.4 MQ FIFO

Outbox 顺序投递不等于 MQ 顺序消费。

RocketMQ Adapter 必须支持按聚合根维度的 FIFO 消息分组。

消息发送必须携带稳定的顺序键：

```text
producer + aggregateType + aggregateId
```

建议使用可明确解析的编码方式，例如：

```text
producer:aggregateType:aggregateId
```

实际实现应避免简单字符串拼接造成歧义，可以采用长度前缀或稳定编码。

RocketMQ Adapter 必须将该值映射到当前 SDK/服务端支持的 FIFO 消息分组或有序队列机制。

必须确认目标 RocketMQ 部署版本、Topic 类型和消费模式支持所需的 FIFO 能力。

如果目标 Broker 不支持可靠的按聚合根有序消息分组，则不能宣称组件支持严格顺序。

## 8.5 发送顺序

同一个聚合根：

```text
sequence=1
   |
   v
MQ 成功确认
   |
   v
sequence=2
   |
   v
MQ 成功确认
   |
   v
sequence=3
```

前一条消息发送成功确认之前，后一条消息不能发送。

如果 sequence=1 失败：

```text
sequence=1 RETRY
sequence=2 BLOCKED
sequence=3 BLOCKED
```

如果 sequence=1 进入 FAILED：

```text
sequence=1 FAILED
sequence=2 BLOCKED
sequence=3 BLOCKED
```

必须通过人工修复或明确的恢复操作解除阻塞。

禁止自动跳过失败消息。

## 8.6 Consumer Group 与顺序

每个消费服务使用独立 Consumer Group。

同一个 Consumer Group 内，同一聚合根的消息必须按照 FIFO 顺序处理。

不同 Consumer Group 各自独立处理同一消息流。

一个服务的消费失败不能影响另一个服务的消费进度。

## 8.7 消费端串行处理

即使 MQ 已经提供 FIFO，消费者仍必须保留序列检查。

原因：

- 防止错误配置导致消息乱序。
- 防止错误重放。
- 防止错误的消息分组。
- 防止人工操作造成重复或越序消息。

消费者需要维护每个聚合根的最后成功处理序号。

处理规则：

```text
incomingSequence == lastSequence + 1
    正常处理

incomingSequence <= lastSequence
    重复或过期消息，幂等跳过

incomingSequence > lastSequence + 1
    发现序号缺口，不允许处理
```

严格连续检查的前提是：

- 消费者从该有序消息流的起始位置开始消费；或者
- 已通过可信的业务快照建立初始序号；并且
- 该消费者接收这个 Topic 中全部占用序号的事件。

如果消费者只接收部分事件类型，序号会出现合法缺口。

因此首期采用以下规则：

1. 有序 Topic 的 Consumer Group 必须接收该 Topic 的全部消息。
2. 消费者必须为所有已发布的事件类型提供 Handler 或明确的 Ignore Definition。
3. 明确忽略的事件也必须在 Inbox 和 Sequence Cursor 事务中完成记录并推进序号。
4. 禁止使用 MQ Tag 过滤掉会影响序号连续性的消息。
5. 不允许某个消费者只订阅同一聚合根有序流中的部分事件，然后仍使用严格连续序号检查。

这保证了消费端可以使用 `lastSequence + 1` 检查，而不是只检查单调递增。

如果业务确实需要过滤事件类型，应重新设计 Topic 或建立独立的消费序列，不得简单关闭序列检查。

---

# 9. MQ Adapter

## 9.1 抽象接口

Event Core 不依赖 RocketMQ。

建议定义纯 Java 发送接口：

```java
public interface EventTransport {

  SendResult send(TransportMessage message);
}
```

消息：

```java
public record TransportMessage(
    String messageId,
    String topic,
    String orderingKey,
    String body
) {
}
```

结果：

```java
public record SendResult(
    boolean success,
    String brokerMessageId
) {
}
```

发送异常应通过异常机制明确表达。

`SendResult.success=false` 不得被视为成功。

## 9.2 RocketMQ Adapter 职责

- 将 `TransportMessage` 映射为 RocketMQ 消息。
- 将 orderingKey 映射为 FIFO 分组键。
- 设置 eventId 相关消息属性。
- 发送消息并等待明确的 Broker 接收确认。
- 将 Broker 结果转换为统一 SendResult。
- 将 MQ 消费消息转换为统一消费上下文。
- 实现有序消费。
- ACK、NACK、Retry 和 DLQ。

业务 Handler 不得接触 RocketMQ SDK。

## 9.3 消息属性

建议传输时包含：

```text
eventId
eventType
schemaVersion
producer
aggregateType
aggregateId
aggregateSequence
traceId
correlationId
```

完整 Envelope 仍然作为消息 Body。

消息属性只是便于路由、诊断和监控，不能替代完整 Body。

## 9.4 消费 ACK

只有在以下条件全部满足后才 ACK：

- Envelope 解析成功。
- EventType 和 Schema 合法。
- Inbox 事务提交成功。
- Handler 事务提交成功。
- Sequence Cursor 更新成功。

重复消息确认已经成功处理时，可以直接 ACK。

未知事件类型、不支持 Schema、序号缺口和 Handler 业务失败均不能直接 ACK。

## 9.5 MQ DLQ

消费失败达到 MQ 最大重试次数后进入 DLQ。

DLQ 必须保留：

- 原始消息 Body。
- eventId。
- eventType。
- aggregateId。
- aggregateSequence。
- consumerGroup。
- 原始失败原因。
- 失败时间。

人工恢复时应使用原始消息，不得随意重新生成 eventId 或 sequence。

注意：

某个有序消息进入 DLQ 后，后续消息不能被当作已完成处理。

必须保持同一聚合根的业务处理阻塞，直到前序消息成功恢复。

如果所选 RocketMQ 部署在 DLQ 后仍会继续投递同一分组的后续消息，Consumer Sequence Guard 必须阻止后续事件推进业务状态。

---

# 10. 消费端 Inbox

## 10.1 event_inbox

```sql
CREATE TABLE event_inbox
(
    id                 BIGINT       NOT NULL AUTO_INCREMENT,

    consumer_name      VARCHAR(128) NOT NULL,

    event_id           VARCHAR(64)  NOT NULL,

    event_type         VARCHAR(128) NOT NULL,

    producer           VARCHAR(128) NOT NULL,

    aggregate_type     VARCHAR(128) NOT NULL,

    aggregate_id       VARCHAR(128) NOT NULL,

    aggregate_sequence BIGINT       NOT NULL,

    processed_at       DATETIME(3)  NOT NULL,

    PRIMARY KEY (id),

    UNIQUE KEY uk_consumer_event (
        consumer_name,
        event_id
        ),

    UNIQUE KEY uk_consumer_aggregate_sequence (
        consumer_name,
        producer,
        aggregate_type,
        aggregate_id,
        aggregate_sequence
        )
) ENGINE = InnoDB;
```

`consumer_name` 是逻辑消费服务标识，不是 Handler 类名，也不是临时生成的实例 ID。

例如：

```text
account-service
employee-service
plan-service
```

同一个消费服务的所有实例使用相同 consumer_name。

不同消费服务使用不同 consumer_name。

## 10.2 Consumer Sequence Cursor

```sql
CREATE TABLE event_inbox_aggregate_cursor (
    consumer_name VARCHAR(128) NOT NULL,

    producer VARCHAR(128) NOT NULL,

    aggregate_type VARCHAR(128) NOT NULL,

    aggregate_id VARCHAR(128) NOT NULL,

    last_sequence BIGINT NOT NULL DEFAULT 0,

    updated_at DATETIME(3) NOT NULL,

    PRIMARY KEY (
        consumer_name,
        producer,
        aggregate_type,
        aggregate_id
    )
) ENGINE = InnoDB;
```

职责：

记录每个消费服务已经成功处理的聚合根最新序号。

该表必须与 Inbox 和业务数据在同一数据库事务中更新。

## 10.3 消费事务

消费流程：

1. 收到 MQ 消息。
2. 解析 Envelope。
3. 验证 eventId、eventType、Schema 和序号。
4. 解析 Payload。
5. 开启本地数据库事务。
6. 锁定或创建 Consumer Sequence Cursor。
7. 检查当前 aggregateSequence。
8. 幂等插入 Inbox。
9. 判断是否重复。
10. 如果重复且已处理，跳过 Handler。
11. 如果首次处理，调用 EventHandler。
12. 更新 Consumer Sequence Cursor。
13. 提交事务。
14. 向 MQ ACK。

必须保证 Inbox、Handler 业务更新、Sequence Cursor 在同一个本地事务中。

## 10.4 序号处理

假设：

```text
lastSequence = 5
```

收到：

```text
aggregateSequence = 6
```

正常处理。

收到：

```text
aggregateSequence = 5
```

视为已处理的旧消息，检查 Inbox 状态后幂等跳过。

收到：

```text
aggregateSequence = 7
```

属于序号缺口，不能处理，抛出专用顺序异常并交由 MQ 重试。

不能将 `lastSequence` 直接推进到 7。

## 10.5 Inbox 幂等插入

不要使用：

```java
try{
    inboxRepository.insert(...);
}catch(
DuplicateKeyException e){
    // 继续执行
    }
```

部分 Spring 事务环境下，数据库异常可能使当前事务被标记为 rollback-only。

推荐使用 MySQL 明确的幂等插入语句：

```sql
INSERT INTO event_inbox (
    consumer_name,
    event_id,
    event_type,
    producer,
    aggregate_type,
    aggregate_id,
    aggregate_sequence,
    processed_at
)
VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3))
ON DUPLICATE KEY UPDATE
    event_id = event_id;
```

通过影响行数、唯一键查询或明确的 Repository 返回值判断是否首次处理。

必须结合实际 JDBC Driver 验证影响行数语义，不能依赖未经验证的默认值。

如果不是首次插入，检查：

- 相同 eventId 是否已经处理。
- 相同 aggregateSequence 是否已经被另一个 eventId 占用。
- 是否存在 eventId 与序号冲突。

相同序号却对应不同 eventId 属于数据完整性错误，不能简单当成重复消息跳过。

## 10.6 Cursor 并发控制

在消费事务内：

```sql
INSERT INTO event_inbox_aggregate_cursor (
    consumer_name,
    producer,
    aggregate_type,
    aggregate_id,
    last_sequence,
    updated_at
)
VALUES (?, ?, ?, ?, 0, NOW(3))
ON DUPLICATE KEY UPDATE
    updated_at = updated_at;
```

随后：

```sql
SELECT last_sequence
FROM event_inbox_aggregate_cursor
WHERE consumer_name = ?
  AND producer = ?
  AND aggregate_type = ?
  AND aggregate_id = ?
FOR UPDATE;
```

根据序号执行消费判断。

处理成功后：

```sql
UPDATE event_inbox_aggregate_cursor
SET last_sequence = ?,
    updated_at = NOW(3)
WHERE consumer_name = ?
  AND producer = ?
  AND aggregate_type = ?
  AND aggregate_id = ?;
```

由于同一个 Cursor 行在事务内被锁定，即使出现 MQ 重复并发投递，也不能让两个线程同时成功推进同一聚合根的业务状态。

## 10.7 Handler 异常

Handler 抛出异常时：

- Inbox 插入回滚。
- 业务数据更新回滚。
- Sequence Cursor 更新回滚。
- 消息不 ACK。
- MQ 负责重试。

不能在事务外先写 Inbox，再调用 Handler。

---

# 11. EventHandler

## 11.1 接口

```java
package com.example.foundation.event.api;

public interface EventHandler<T> {

  void handle(T event);
}
```

业务实现：

```java
@Component
public class AccountOpenedHandler
    implements EventHandler<AccountOpenedIntegrationEvent> {

  @Override
  public void handle(AccountOpenedIntegrationEvent event) {
    // 更新本地业务模型
  }
}
```

Handler 不应该感知：

- RocketMQ Listener。
- ACK。
- NACK。
- Retry。
- Inbox SQL。
- Consumer Sequence Cursor。
- MQ 原始消息。

## 11.2 Handler 注册

Spring Boot 自动发现 EventHandler。

启动时解析泛型：

```java
EventHandler<AccountOpenedIntegrationEvent>
```

并建立事件类型与 Handler 的映射。

一个消费服务内：

**同一个 eventType 只能存在一个有效 Handler。**

重复 Handler 必须启动失败。

## 11.3 事件类型映射

生产端 `eventType` 是稳定的字符串。

消费端必须有明确的 Schema 注册定义，将：

```text
account.opened + version 1
```

映射到：

```java
AccountOpenedIntegrationEvent.class
```

不能依赖 Java 类名反射加载消息中的类型。

不允许：

```java
Class.forName(message.getType());
```

这会带来安全和版本兼容问题。

## 11.4 Ignore Definition

为了保证有序 Topic 中的序号连续，消费者必须能够处理自己不需要执行业务逻辑的事件。

定义一个明确的 Ignore 机制：

```java
public interface IgnoredEventDefinition {

  String eventType();

  int schemaVersion();
}
```

明确忽略的事件：

- 仍然必须解析 Envelope。
- 仍然必须通过 Schema 校验。
- 仍然必须写入 Inbox。
- 仍然必须推进 Sequence Cursor。
- 不执行业务 Handler。
- 提交成功后 ACK。

不能把所有未知事件都默认忽略。

## 11.5 Handler 事务约束

消费者事务由基础组件统一管理。

Handler 不应自行开启独立事务，也不应使用 `REQUIRES_NEW`。

Handler 调用的 Repository 必须加入当前消费事务。

Spring 实现需要保证：

- 消费事务通过当前服务配置的 TransactionManager 管理。
- JdbcClient 和 Repository 使用相同的 DataSource/事务资源。
- Handler 调用过程中事务保持开启。
- 事务提交成功后才向 MQ ACK。

如果业务 Handler 调用其他数据库、外部 HTTP 或 MQ，这些操作不在当前 Inbox 事务的一致性保护范围内。

此类副作用必须采用：

- 下游幂等键。
- 再次使用 Outbox。
- 或独立的可靠任务机制。

不得把普通 HTTP 调用误认为与 Inbox 具有原子性。

---

# 12. 事务边界

## 12.1 生产端

```text
BEGIN

更新业务表
保存聚合根

分配 AggregateSequence
写入 Outbox

COMMIT
```

业务数据与 Outbox 必须在同一数据库事务。

不允许：

```text
业务数据提交
    |
    v
异步写 Outbox
```

否则会出现业务成功但消息丢失。

## 12.2 Outbox Worker

```text
BEGIN
领取消息
更新 PROCESSING
设置 Lease
COMMIT

发送 MQ

BEGIN
更新 PUBLISHED
COMMIT
```

网络调用不得占用数据库事务和行锁。

## 12.3 消费端

```text
BEGIN

锁定 Sequence Cursor

插入 Inbox

执行 Handler

更新业务数据

推进 Sequence Cursor

COMMIT

ACK
```

事务提交失败时不得 ACK。

---

# 13. 失败处理和恢复

## 13.1 生产端异常

| 异常             | 处理               |
|------------------|--------------------|
| 没有活动事务     | 快速失败           |
| 没有发布定义     | 作为内部事件跳过   |
| 发布定义重复     | 启动失败           |
| Payload 转换失败 | 业务事务回滚       |
| Schema 不合法    | 业务事务回滚       |
| Outbox 插入失败  | 业务事务回滚       |
| Cursor 更新失败  | 业务事务回滚       |
| eventId 冲突     | 业务事务回滚并告警 |

## 13.2 Outbox 异常

| 异常              | 处理                     |
|-------------------|--------------------------|
| MQ 网络异常       | 指数退避                 |
| Broker 拒绝       | 重试                     |
| MQ 超时，结果未知 | 允许重复发送             |
| Lease 超时        | 允许其他 Worker 重新领取 |
| Fencing 失败      | 当前 Worker 不再更新状态 |
| 达到最大重试次数  | FAILED，阻塞后续事件     |
| 序号重复          | 数据完整性告警           |

## 13.3 消费异常

| 异常              | 处理                     |
|-------------------|--------------------------|
| Envelope 格式错误 | 明确失败，进入重试/DLQ   |
| 未知 eventType    | 不 ACK，进入明确失败处理 |
| 不支持 Schema     | 不 ACK，进入明确失败处理 |
| Handler 异常      | 事务回滚，MQ 重试        |
| Inbox 重复        | 跳过 Handler，ACK        |
| 序号缺口          | 不处理，重试并告警       |
| 序号冲突          | 数据完整性错误，人工排查 |
| 数据库不可用      | 不 ACK                   |
| 事务提交失败      | 不 ACK                   |

## 13.4 人工恢复

首期提供明确的运维恢复能力。

至少需要：

1. 查询 FAILED Outbox。
2. 查看原始 Envelope。
3. 查看发送失败原因。
4. 查看聚合根当前阻塞序号。
5. 重新置为 PENDING。
6. 清理或修复 Lease。
7. 保持原始 eventId、aggregateSequence 和 Payload。
8. 记录人工操作人、时间、原因。

不允许通过删除失败消息来简单解除阻塞。

如果消息内容本身存在错误，应提供受控的业务修复和重新发布方案，而不是直接修改历史消息并假装它从未发生。

消费端 DLQ 恢复也必须遵循原始消息和原始序号。

如果同一聚合根后续事件已经进入 Broker，恢复前序消息后仍必须由消费者 Sequence Guard 确保业务状态按序推进。

---

# 14. Schema 和序列化

## 14.1 基本要求

生产端和消费端不得依赖 Java 类名作为消息类型。

Payload 使用 JSON。

要求：

- 明确字符编码 UTF-8。
- 时间统一使用 ISO-8601 格式。
- 枚举使用稳定字符串。
- VO 显式映射为契约字段。
- 不直接暴露 Hibernate/JPA Entity。
- 不直接序列化 Spring Bean。
- 不序列化代理对象。
- 不序列化带有循环引用的领域对象。
- 不允许默认把整个聚合根作为 Payload。

## 14.2 Payload 白名单

每个发布定义必须明确决定 Payload 的内容。

不能因为某个 DomainEvent 中存在字段，就认为这些字段可以自动对外发布。

需要特别检查：

- 身份证号。
- 手机号。
- 银行账户。
- 证件材料。
- 密钥。
- 内部权限数据。
- 内部风控信息。
- 其他个人敏感信息。

对外发布应遵循最小必要原则。

## 14.3 Schema 兼容

消费者必须显式支持声明的版本。

不支持的版本不能静默反序列化。

如果需要升级：

```text
account.opened v1
account.opened v2
```

应明确：

- 生产端使用哪个版本。
- 消费端支持哪些版本。
- 旧版本的保留时间。
- 兼容和迁移策略。

不允许通过忽略反序列化异常继续处理。

---

# 15. Spring Boot 自动配置

## 15.1 配置原则

组件应当低配置启动。

不启用 RocketMQ 时，不应强制创建 RocketMQ Bean。

不启用 Outbox Worker 时，不应自动启动发送调度。

不配置数据库时，不应误以为可靠消息能力已经启用。

## 15.2 配置示例

```yaml
foundation:
  event:
    enabled: true

    producer:
      producer-id: account-service
      enabled: true

    outbox:
      enabled: true
      poll-interval: 1s
      batch-size: 100
      lease-duration: 60s
      max-retries: 20
      initial-retry-delay: 1s
      max-retry-delay: 5m

    consumer:
      enabled: true
      consumer-name: account-service
      max-retries: 16

    rocketmq:
      enabled: true
```

以上为组件自己的配置示意。

具体 RocketMQ 地址、认证、Topic、Consumer Group 等配置应复用项目已有 RocketMQ Starter 的配置体系，避免重复定义同一套基础连接配置。

## 15.3 自动配置职责

- 自动注册 EventPublisher。
- 自动发现 DomainEventPublisherDefinition。
- 自动发现 EventHandler。
- 自动发现 IgnoredEventDefinition。
- 自动检查重复注册。
- 自动装配 JdbcClient Repository。
- 自动装配 EventContextProvider。
- 自动装配 EventTransport。
- 根据配置启动 Outbox Worker。
- 根据配置启动 MQ Consumer。

## 15.4 自动配置条件

建议使用条件装配：

- `@ConditionalOnClass`
- `@ConditionalOnMissingBean`
- `@ConditionalOnProperty`

业务可以覆盖默认实现，但不能在不明确配置的情况下同时启用两个 Outbox Worker 或两个相同 Consumer Group 的本地监听实例。

## 15.5 事务管理

自动配置不能随意创建第二个业务 TransactionManager。

默认应使用业务数据库已有的 PlatformTransactionManager。

如果项目存在多个 DataSource，必须明确指定 Outbox 和业务数据使用的同一事务管理器。

启动时应尽可能检测：

- JdbcClient 使用的 DataSource。
- TransactionManager 对应的 DataSource。
- Outbox Repository 使用的事务资源。

不一致时启动失败或明确禁止启用可靠发布能力。

---

# 16. 可观测性

## 16.1 Metrics

至少提供以下指标：

生产端：

```text
event.outbox.pending
event.outbox.processing
event.outbox.failed
event.outbox.published
event.outbox.send.success
event.outbox.send.failure
event.outbox.send.duration
event.outbox.lease.expired
event.outbox.sequence.blocked
```

消费端：

```text
event.consumer.received
event.consumer.processed
event.consumer.duplicate
event.consumer.failure
event.consumer.duration
event.consumer.sequence.gap
event.consumer.sequence.conflict
event.consumer.dlq
```

不要将 eventId、aggregateId、UserNo 等高基数字段作为 Metrics 标签。

## 16.2 Logging

日志应包含：

- eventId
- eventType
- aggregateType
- aggregateId
- aggregateSequence
- producer
- consumerName
- traceId
- correlationId

OperatorUserNo 根据日志安全规范决定是否记录。

不能记录完整敏感 Payload。

## 16.3 Observation

复用 Micrometer Observation。

建议覆盖：

- Outbox Claim。
- MQ Send。
- MQ Receive。
- Event Handle。
- Inbox Deduplication。

不得在事件组件中重新造一套 TraceId 传播协议。

---

# 17. 配置与运行约束

## 17.1 数据库

首期支持：

- MySQL 8.4。
- InnoDB。
- `DATETIME(3)`。
- JSON。
- `FOR UPDATE`。
- `SKIP LOCKED`。

所有数据库时间使用统一时区策略，建议数据库连接使用 UTC。

Outbox 和 Inbox 表应使用数据库迁移工具管理。

不允许应用启动时自动执行破坏性 DDL。

## 17.2 Outbox 清理

PUBLISHED 消息不能立即删除。

建议保留 7～30 天，具体由审计要求、故障恢复窗口和数据量决定。

清理任务：

- 只清理 PUBLISHED。
- 按时间分批删除。
- 不清理 PENDING、PROCESSING、FAILED。
- 不删除尚未完成的聚合根序列状态。
- 不允许通过清理 Outbox 数据重置 aggregateSequence。

Cursor 表是长期序列状态，不能随意删除。

## 17.3 Inbox 清理

Inbox 用于幂等。

不能简单按照很短的时间窗口删除。

删除历史 Inbox 之后，旧消息重放可能再次执行 Handler。

必须根据最大消息保留时间、DLQ 保留时间、人工重放窗口和业务幂等要求确定清理策略。

对于需要长期防重放的业务，必须保留足够长的幂等记录，或使用业务侧永久幂等约束。

Consumer Sequence Cursor 不能随 Inbox 清理而删除。

---

# 18. 安全要求

1. 禁止从消息中的 Java 类名动态加载类。
2. 禁止自动广播所有领域事件。
3. 禁止将完整聚合根序列化为消息。
4. 禁止默认传播敏感身份信息。
5. OperatorUserNo 不能作为授权凭证。
6. MQ 连接凭证通过安全配置管理。
7. Outbox 和 Inbox 查询接口需要权限控制。
8. 人工重放必须记录操作审计。
9. Payload 日志需要脱敏。
10. Schema 解析必须有明确白名单。
11. 未知事件不能自动执行。
12. MQ 消息不能被视为可信授权指令。

---

# 19. 测试要求

必须有单元测试、集成测试和多实例并发测试。

## 19.1 Domain 测试

- DomainEvent 提供 occurredAt。
- 聚合根注册多个事件。
- 事件顺序与注册顺序一致。
- `domainEvents()` 返回不可修改快照。
- `clearDomainEvents()` 清理事件。
- 聚合根不依赖 Spring。

## 19.2 Publisher 测试

- 没有发布定义的事件被跳过。
- 有发布定义的事件成功写入 Outbox。
- 直接发布 DomainEvent。
- 转换发布 IntegrationEvent。
- 多个事件按顺序写入。
- 多个聚合根分别分配序号。
- 同一事务多次 publish 不重复发布旧事件。
- 发布定义重复时启动失败。
- 没有事务时快速失败。
- Payload 转换失败时事务回滚。
- Outbox 插入失败时事务回滚。
- Outbox 写入失败时事件集合不清理。
- EventContext 正确捕获。
- operatorUserNo 在业务事务内固化。

## 19.3 Cursor 测试

- 第一个事件序号为 1。
- 一个聚合根多个事件序号连续。
- 一个事务多次 publish 序号连续。
- 多个聚合根各自独立计数。
- 事务回滚后 Cursor 更新回滚。
- 并发修改同一个聚合根不会产生重复序号。
- 并发事务出现乐观锁冲突时整个事务回滚。
- Outbox 清理不影响 Cursor。

## 19.4 Outbox Worker 测试

- 正常发送。
- 失败重试。
- 指数退避。
- 达到最大次数进入 FAILED。
- Lease 过期重新领取。
- Fencing 阻止旧 Worker 更新。
- MQ 成功但数据库更新失败时允许重复发送。
- 重复发送保持 eventId 不变。
- 同一聚合根后续事件不能越过前序事件。
- 不同聚合根可以并行发送。
- FAILED 阻塞后续事件。
- Worker 多实例不会同时发送同一聚合根的不同序号事件。

## 19.5 顺序测试

这是最高优先级测试。

构造：

```text
Aggregate A:
    E1
    E2
    E3

Aggregate B:
    E1
    E2
```

多个 Outbox Worker 并发运行。

必须证明：

```text
Aggregate A: E1 -> E2 -> E3
Aggregate B: E1 -> E2
```

但 A 和 B 可以交错：

```text
A.E1
B.E1
B.E2
A.E2
A.E3
```

同一聚合根内部不允许乱序。

同时模拟：

- A.E1 发送失败。
- A.E1 超时。
- A.E1 Lease 过期。
- Worker A 恢复。
- Worker B 接管。
- A.E2 到达。

必须证明 A.E2 不会越过 A.E1 被成功投递。

还必须在真实目标 MQ 环境中验证 FIFO 行为，不能只使用 Mock。

## 19.6 Inbox 测试

- 正常消费。
- 重复消息。
- 同一 eventId 并发消费。
- 同一序号不同 eventId。
- 序号缺口。
- 事务回滚。
- Handler 异常。
- DB 提交失败。
- 重复消息不重复执行业务逻辑。
- Sequence Cursor 与 Inbox 同事务。
- Ignore Definition 正常推进序号。
- 未知事件类型不静默 ACK。

## 19.7 消费顺序测试

输入：

```text
sequence=1
sequence=2
sequence=3
```

必须完成：

```text
Handler(1)
Handler(2)
Handler(3)
```

模拟：

```text
sequence=1
sequence=3
sequence=2
```

sequence=3 必须被拒绝，不能执行 Handler。

sequence=2 成功后，sequence=3 才能成功。

模拟 sequence=1 重复投递：

- Handler 不重复执行。
- Inbox 不产生重复记录。
- Cursor 不倒退。
- 消息可以 ACK。

## 19.8 事务一致性测试

生产端：

```text
业务表更新
Outbox 写入
```

两者必须同成功或同失败。

消费端：

```text
Inbox 插入
业务表更新
Sequence Cursor 更新
```

三者必须同成功或同失败。

必须使用真实 MySQL 8.4 集成测试验证，不允许只使用 H2 代替 MySQL 的锁和 SQL 语义测试。

---

# 20. 首期明确不做的能力

为了控制复杂度，以下能力不进入首期：

- Event Sourcing。
- 领域事件历史回放引擎。
- 本地事件总线。
- Spring Modulith Events。
- 通用流程编排。
- 跨服务 Saga。
- 自动补偿。
- 全局事件排序。
- 跨聚合根事务顺序。
- 多 Topic 跨 Topic 顺序保证。
- 动态事件路由。
- 多种消息中间件同时启用。
- 复杂事件 Schema Registry。
- 自动消息转换 DSL。
- 通用事件搜索平台。
- 通用管理后台。
- 独立 Delivery 表。
- 分布式 Exactly Once。

可以在后续确实出现需求时扩展。

---

# 21. 实施顺序

建议按以下批次实施，避免一次性开发过多模块。

## 第一批：API 与领域模型

完成：

- DomainEvent
- DomainEventSource
- EventPublisher
- DomainEventPublisherDefinition
- EventHandler
- EventContext
- EventContextProvider
- EventEnvelope 传输模型

验收：

- 纯 JDK 编译。
- Domain 无 Spring 依赖。
- 聚合根事件顺序可测试。

## 第二批：Event Core

完成：

- Publisher 实现。
- Definition 注册。
- 事件分类。
- Payload 转换。
- Context 捕获。
- Envelope 构建。
- Handler 注册。
- Schema 注册。

验收：

- 重复定义启动失败。
- 未定义事件不发布。
- 直接发布与转换发布均可用。

## 第三批：JDBC Outbox

完成：

- DDL。
- Outbox Repository。
- Aggregate Cursor。
- 序号分配。
- 事务一致性。
- Outbox 状态管理。

验收：

- 业务数据与 Outbox 同事务。
- 同聚合根序号连续。
- 事务回滚 Cursor 一起回滚。

## 第四批：Outbox Worker

完成：

- Polling。
- Lease。
- Fencing。
- 顺序领取。
- 重试。
- FAILED 阻塞。
- 指标。

验收：

- 多实例并发安全。
- 同聚合根严格顺序发送。
- 不同聚合根可并行。

## 第五批：RocketMQ Adapter

完成：

- FIFO 发送。
- Ordering Key。
- 消费监听。
- 有序消费。
- ACK。
- Retry。
- DLQ。

验收：

- 真实 Broker 顺序测试。
- 发送确认语义测试。
- 消费失败阻塞测试。

## 第六批：Inbox 与消费端

完成：

- Inbox Repository。
- Consumer Sequence Cursor。
- EventHandler 调用。
- Ignore Definition。
- 事务管理。
- 幂等处理。

验收：

- 同聚合根严格顺序处理。
- 重复消息不重复执行。
- Handler 失败事务回滚。
- 序号缺口拒绝处理。

## 第七批：Spring Boot Starter

完成：

- 自动配置。
- 配置属性。
- Mapper/Definition 自动发现。
- Handler 自动发现。
- Worker 生命周期。
- 条件装配。
- Micrometer Observation。
- 日志与指标。

验收：

- 仅引入 Starter 不会意外启动未启用的 MQ Worker。
- 不重复创建 TransactionManager。
- 可以由业务项目覆盖明确允许替换的 Bean。

## 第八批：完整集成验证

使用 MySQL 8.4 和目标 RocketMQ 环境，验证：

- 事务一致性。
- 多实例 Outbox。
- 顺序投递。
- 顺序消费。
- 重复消息。
- Worker 宕机。
- MQ 网络故障。
- DLQ。
- 人工重放。

---

# 22. Coding Agent 实施约束

本节是强制执行规范。

## 22.1 不得擅自改变的架构决策

1. 使用 Transactional Outbox + Inbox。
2. 不引入 Spring Modulith Events。
3. DomainEvent 必须包含 occurredAt。
4. 不引入 RegisteredDomainEvent。
5. 不强制 DomainEvent 转换为 IntegrationEvent。
6. 只有显式定义的领域事件允许对外发布。
7. 使用稳定 eventType，不使用 Java 类名。
8. EventContext 自动获取 TraceId、CorrelationId、OperatorUserNo。
9. Outbox 与业务数据在同一事务。
10. Inbox 与 Handler 业务数据在同一事务。
11. 同一聚合根的对外事件必须严格顺序。
12. 同一聚合根同一时间最多只能有一条有效 Outbox 发送任务。
13. MQ 必须支持按聚合根的 FIFO。
14. 消费端必须维护 Aggregate Sequence Cursor。
15. 序号缺口不能直接跳过。
16. FAILED 事件不能自动跳过。
17. 不同聚合根可以并行。
18. 不承诺全局顺序。
19. 首期不引入 Delivery 表。
20. 不使用 REQUIRES_NEW 破坏事务一致性。

## 22.2 不得为了减少代码省略的能力

以下能力不能省略：

- Outbox 与业务数据同事务。
- Inbox 与业务数据同事务。
- 聚合根事件序号。
- 聚合根 Cursor 并发锁。
- Outbox Lease。
- Lease Fencing。
- MQ FIFO Ordering Key。
- 消费端 Sequence Cursor。
- 重复消息幂等。
- 序号缺口检测。
- FAILED 阻塞。
- Schema 版本检查。
- 未知事件处理。
- 真实 MySQL 集成测试。
- 真实 MQ 顺序测试。

## 22.3 不得擅自引入的复杂度

未经确认，不得引入：

- 通用 EventBus。
- EventRouter。
- 动态路由 DSL。
- EventStore。
- UnitOfWork 框架。
- 通用 Saga。
- 复杂事件插件体系。
- Event Sourcing。
- 多层无实际职责的 Facade。
- 大量泛型工厂。
- 为了设计模式而设计的抽象。

## 22.4 代码质量要求

- Java 25。
- Spring Boot 3.5.x。
- Maven。
- JUnit 5。
- Mockito 5。
- 重要 SQL 必须有集成测试。
- 生产代码不使用 Lombok 作为必需依赖。
- 使用构造器注入。
- 避免不必要的反射。
- 使用明确的异常类型。
- 关键事务边界必须有注释。
- 关键顺序控制 SQL 必须有注释。
- 所有状态变化必须有清晰的合法状态转换。
- 不能吞掉异常。
- 不允许空 catch。
- 不允许用日志替代异常处理。
- 不允许将失败消息当作成功处理。
- 代码必须能够通过 Maven 编译和测试。

## 22.5 每个批次的交付要求

每一批实施完成后必须提供：

1. 本批次完成的功能。
2. 新增和修改的文件清单。
3. 核心类和接口说明。
4. 事务边界说明。
5. 关键 SQL 说明。
6. 测试用例和执行结果。
7. 未完成事项。
8. 与 SPEC 不一致的地方。

如果发现 SPEC 中存在无法实现、相互冲突或依赖目标 MQ 特定能力的地方，应先提出问题，不得自行降低可靠性要求。

---

# 23. 最终验收标准

只有以下条件全部满足，才能认为首期完成：

- [ ] Domain 模块不依赖 Spring 和基础设施。
- [ ] 聚合根可以注册多个有序领域事件。
- [ ] DomainEvent 提供 occurredAt。
- [ ] 领域事件可以选择直接作为 Payload 发布。
- [ ] 领域事件可以通过 Definition 转换成独立 Payload。
- [ ] 未定义发布的领域事件不会对外广播。
- [ ] operatorUserNo 在业务事务内捕获。
- [ ] Outbox 与业务数据同事务。
- [ ] 多个聚合根可以在同一个事务发布。
- [ ] 同一聚合根多次 publish 不重复处理旧事件。
- [ ] 同一聚合根事件序号连续。
- [ ] Cursor 更新与 Outbox 插入同事务。
- [ ] 多实例 Worker 不会并发发送同一聚合根的不同事件。
- [ ] Lease Fencing 能阻止旧 Worker 覆盖新状态。
- [ ] 同一聚合根的消息严格按序交给 MQ。
- [ ] MQ Adapter 使用按聚合根维度的 FIFO。
- [ ] 前序消息失败时，后续消息不能越过。
- [ ] Inbox 与业务处理同事务。
- [ ] 消费端能够检测序号缺口。
- [ ] 同一聚合根的业务 Handler 严格按序完成。
- [ ] 重复消息不会重复执行业务操作。
- [ ] 未知事件和不支持 Schema 不会静默 ACK。
- [ ] FAILED 和 DLQ 具备明确恢复机制。
- [ ] 真实 MySQL 8.4 集成测试通过。
- [ ] 目标 RocketMQ 环境顺序测试通过。
- [ ] 多实例故障测试通过。

---

# 24. 最终架构决策总结

本组件的核心设计可以概括为：

**领域层表达业务事实，应用层决定发布，Event Core 管理契约，Outbox 保证事务一致性，MQ Adapter 负责可靠传输，Inbox
保证消费幂等，Aggregate Sequence 保证同一聚合根的事件顺序。**

核心接口保持精简：

```java
public interface DomainEvent {
  Instant occurredAt();
}
```

```java
public interface DomainEventSource {
  List<DomainEvent> domainEvents();

  void clearDomainEvents();
}
```

```java
public interface EventPublisher {
  void publish(DomainEventSource source);
}
```

```java
public interface DomainEventPublisherDefinition<
    D extends DomainEvent> {

  Class<D> domainEventType();

  String eventType();

  int schemaVersion();

  String topic();

  Object toPayload(D event);
}
```

```java
public interface EventHandler<T> {
  void handle(T event);
}
```

```java
public interface EventContextProvider {
    EventContext currentContext();
}
```

**最重要的架构约束：**

同一个聚合根的事件顺序不是依赖某一个组件偶然实现的，而是由以下多个环节共同保证：

```text
领域事件注册顺序
        |
        v
AggregateSequence 分配
        |
        v
Outbox 按序领取
        |
        v
每个聚合根单任务 Lease
        |
        v
MQ FIFO Ordering Key
        |
        v
Consumer Sequence Guard
        |
        v
Inbox + Handler 同事务
```

任何一个环节缺失，都不能宣称系统具备完整的聚合根事件顺序保证。

本 SPEC 是首期实施的基准。实现过程中允许在不改变上述语义和可靠性要求的前提下调整内部类结构、SQL
实现和代码组织，但不得擅自改变事务边界、消息顺序、幂等和失败恢复规则。
