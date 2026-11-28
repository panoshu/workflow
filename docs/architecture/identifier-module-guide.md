# Identifier 模块使用与扩展指南

> 面向后续 Agent / 开发者的模块说明。本文以当前 `identifier.zip` 源码为准；“现状注意事项”单独标出源码中值得修正或验证的行为，不把推断当作既有能力。

## 1. 模块定位与能力

这是一个可插拔的 ID 生成组件，目标是把**强类型 ID 值对象的声明**与**具体生成算法**分离。

当前实现提供：

| 能力 | 算法 | 适用场景 | 返回值 |
|---|---|---|---|
| 强类型 ULID | `ULID` | 分布式生成、时间可排序的字符串 ID | `Identifier<String>` |
| 强类型 UUIDv7 | `UUID_V7` | 标准 UUID 格式、时间有序倾向的字符串 ID | `Identifier<String>` |
| 强类型数据库号段 | `SEGMENT` | 业务单号、内部数字主键、可格式化流水号 | `Identifier<String>` 或 `Identifier<Long>` |
| 临时 ULID / UUIDv7 | `ULID` / `UUID_V7` | 不值得单独定义值对象的临时 ID | `String` |
| 配置式临时业务号 | `SEGMENT` | 配置驱动的业务编号，无需声明 Java ID 类型 | `String` |

当前 `SNOWFLAKE` 仅存在于 `IdAlgorithm` 枚举中，**没有对应 Generator、Strategy 或自动配置，不可实际使用**。

核心设计原则：

- `identifier-api` 定义纯 Java 契约和注解，不依赖 Spring。
- `identifier-core` 负责扫描结果注册、定义校验、按算法分发。
- 每种算法独立实现 `IdStrategy`，算法模块可按需引入。
- `identifier-spring-boot-starter` 提供 Spring Boot 自动配置、注解扫描和号段 JDBC 集成。
- `SEGMENT` 的全局唯一性依赖数据库原子分配，不依赖单实例 JVM 锁；本地双缓冲只用于降低取号延迟。

## 2. Maven 模块结构

```text
identifier/
├── identifier-api/
│   └── IdAlgorithm / IdDefinition / IdDescriptor
│       IdGenerator / IdStrategy / IdGenerationException / IdErrors
├── identifier-core/
│   └── IdDefinitionRegistry / DispatchingIdGenerator
├── identifier-ulid/
│   └── UlidGenerator / UlidIdStrategy
├── identifier-uuid/
│   └── UuidV7Generator / UuidV7IdStrategy
├── identifier-segment/
│   └── SegmentDefinition / SegmentIdFormatter
│       SegmentIdStrategy / SegmentIdSource
│       SegmentAllocator / JdbcSegmentAllocator
├── identifier-spring-boot-starter/
│   └── 注解扫描、各算法 Bean 自动配置、号段配置及 Schema 校验
└── t_id_generator.sql
```

### 2.1 各模块职责及依赖边界

| 模块 | 主要职责 | 依赖特点 |
|---|---|---|
| `identifier-api` | 对外 API、算法枚举、`@IdDefinition`、运行时描述符、策略接口 | 依赖项目的 `types`（`Identifier<T>`）和 `exception`；不依赖 Spring / JDBC |
| `identifier-core` | 注册 ID 类型、检查结构、按算法路由 | 只依赖 `identifier-api` |
| `identifier-ulid` | ULID 编码和策略实现 | 只依赖 API、JDK |
| `identifier-uuid` | UUIDv7 生成和策略实现 | 只依赖 API、JDK |
| `identifier-segment` | 数据库号段、双缓冲、格式化 | 依赖 API、Spring JDBC / TX |
| `identifier-spring-boot-starter` | 自动装配、扫描配置、号段 Bean 和表结构检查 | 依赖 core、segment；ULID / UUID 依赖声明为 optional |

注意：虽然 ULID / UUID 依赖在 starter 的 POM 中为 optional，但 `identifier-segment` 当前是 starter 的普通依赖。因此只引入 starter 时仍会带入 segment 及 Spring JDBC 相关依赖；这不是一个完全不含 JDBC 依赖的轻量 starter。

## 3. 关键 API 与运行流程

### 3.1 声明式 ID 类型

ID 值对象实现项目中的 `com.alpha.core.types.Identifier<T>`，并标注 `@IdDefinition`。

推荐使用单字段 record：

```java
public record CustomerId(String value) implements Identifier<String> {}
```

实际要求：

1. 类型必须标注 `@IdDefinition`。
2. 类型必须实现 `Identifier<String>`、`Identifier<Long>`（或 `Identifier<long>` 对应的泛型解析路径；Java 泛型通常使用包装类型 `Long`）。
3. 当前注册器只检查类的**直接泛型接口**，推荐直接 `implements Identifier<String>`，不要通过中间父接口间接继承。
4. 必须存在一个参数类型与 `Identifier<T>` 一致的构造器。
5. 如果是 record，必须且只能有一个 record component。
6. 普通 class 也可以，但必须有对应构造器；构造器可通过 `privateLookupIn` 访问。
7. 允许的值类型只有 `String`、`Long` / `long`。
8. ULID / UUIDv7 只允许 `String` 类型；SEGMENT 可使用 `String` 或 `Long`。

### 3.2 注册与生成调用链

Spring Boot 场景下：

1. `identifier.scan-packages` 指定扫描包。
2. `IdDefinitionScanner` 扫描 `@IdDefinition` 类型。
3. `IdDefinitionRegistry` 解析 `Identifier<T>`、构造器及注解，生成 `IdDescriptor`。
4. Spring 收集各算法模块提供的 `IdStrategy`。
5. `DispatchingIdGenerator` 建立 `IdAlgorithm -> IdStrategy` 映射。
6. 调用 `nextId(IdType.class, prefix)` 时，先从 registry 取描述符，再调用匹配策略生成底层值，最后包装成强类型 ID。

```text
业务代码
  |
  v
IdGenerator
  |
  v
DispatchingIdGenerator
  |-- IdDefinitionRegistry.require(IdType.class)
  |-- 根据 descriptor.algorithm() 找到 IdStrategy
  |-- strategy.generate(descriptor, prefix)
  `-- descriptor.wrap(value) -> 强类型 ID
```

相同算法只能注册一个 `IdStrategy`；重复算法策略会在 `DispatchingIdGenerator` 构造时失败。

## 4. `@IdDefinition` 注解完整使用说明

`@IdDefinition` 标注在**强类型 ID 类/record 上**，不是标注在字段、方法或生成器上。每种 ID 算法的注解写法如下。

### 4.1 ULID

```java
import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.types.Identifier;

@IdDefinition(algorithm = IdAlgorithm.ULID)
public record CustomerId(String value) implements Identifier<String> {
}
```

调用：

```java
CustomerId customerId = idGenerator.nextId(CustomerId.class);
```

约束：

- `value` 必须为 `String`。
- `namespace`、`businessKey`、`format`、`sequenceKeyFormat`、`sequenceLength` 等 SEGMENT 属性保持默认值。
- ULID 实现为 48-bit 毫秒时间戳 + 80-bit SecureRandom 熵，编码为 26 位 Crockford Base32 字符串。
- 当前实现每次调用均随机生成熵；不提供严格的同毫秒单调递增保证。

### 4.2 UUIDv7

```java
@IdDefinition(algorithm = IdAlgorithm.UUID_V7)
public record RequestId(String value) implements Identifier<String> {
}
```

调用：

```java
RequestId requestId = idGenerator.nextId(RequestId.class);
```

约束：

- `value` 必须为 `String`。
- SEGMENT 专属属性必须保持默认值。
- 实现生成 RFC 9562 UUIDv7 格式，返回标准 UUID 字符串。
- 时间有序倾向不等于跨节点严格全局顺序。

### 4.3 SEGMENT：字符串业务编号

```java
@IdDefinition(
    algorithm = IdAlgorithm.SEGMENT,
    namespace = "annuity",
    businessKey = "order",
    format = "ORD-%d-%p-%s",
    sequenceKeyFormat = "annuity:order:%d",
    datePattern = "yyyyMMdd",
    sequenceLength = 8
)
public record OrderNo(String value) implements Identifier<String> {
}
```

调用：

```java
OrderNo orderNo = idGenerator.nextId(OrderNo.class, "BJ");
// prefix = "BJ"
```

例如在日期为 2026-11-28、序列为 1 时，结果为：

```text
ORD-20261128-BJ-00000001
```

不需要前缀时：

```java
OrderNo orderNo = idGenerator.nextId(OrderNo.class);
// %p 会被替换为空字符串
```

### 4.4 SEGMENT：Long 数值 ID

```java
@IdDefinition(
    algorithm = IdAlgorithm.SEGMENT,
    namespace = "annuity",
    businessKey = "order-pk"
)
public record OrderPk(Long value) implements Identifier<Long> {
}
```

调用：

```java
OrderPk orderPk = idGenerator.nextId(OrderPk.class);
Long rawValue = orderPk.value();
```

`Long` 类型会直接返回号段数字，不经过字符串格式化。因此：

- `format`、`sequenceLength`、`prefix` 不影响 Long 的返回值。
- `namespace` / `businessKey` 仍然用于确定数据库物理序列。
- `sequenceKeyFormat` 仍可用于自定义物理序列键。

### 4.5 SEGMENT 模板 token 规则

注解中有两个不同模板，不能混淆：

| Token | `format`（返回 ID 字符串） | `sequenceKeyFormat`（数据库物理序列键） |
|---|---|---|
| `%s` | 支持，流水号；非空 `format` 必须包含它 | 不支持 |
| `%n` | 支持，展开为 `namespace_businessKey` | 支持，展开为 `namespace_businessKey` |
| `%p` | 支持，来自 `nextId(idClass, prefix)`；null 替换为空串 | 支持，同样来自调用前缀 |
| `%d` | 支持，按 `datePattern` 格式化当前时间 | 支持，按 `datePattern` 格式化当前时间 |

默认行为：

- `format = ""`：返回格式默认使用 `%s`。
- `sequenceKeyFormat = ""`：物理序列键默认使用 `namespace:businessKey`。
- `datePattern = "yyyyMMdd"`。
- `sequenceLength = 0`：不补零；大于实际流水号长度时左侧补零。
- `namespace` 和 `businessKey` 对 SEGMENT 都是必填项。

示例：

```java
@IdDefinition(
    algorithm = IdAlgorithm.SEGMENT,
    namespace = "annuity",
    businessKey = "payment",
    format = "%n-%d-%s",
    sequenceKeyFormat = "%n:%d",
    datePattern = "yyyyMMdd",
    sequenceLength = 10
)
public record PaymentNo(String value) implements Identifier<String> {
}
```

返回字符串形如 `annuity_payment-20261128-0000000001`，物理序列键形如 `annuity_payment:20261128`。

### 4.6 多个 ID 类型共享一个物理序列

`sequenceKeyFormat` 展开后相同，就会共享数据库中的同一条序列记录。例如：

```java
@IdDefinition(
    algorithm = IdAlgorithm.SEGMENT,
    namespace = "annuity",
    businessKey = "shared",
    sequenceKeyFormat = "annuity:common"
)
public record AId(String value) implements Identifier<String> {}

@IdDefinition(
    algorithm = IdAlgorithm.SEGMENT,
    namespace = "annuity",
    businessKey = "shared",
    sequenceKeyFormat = "annuity:common"
)
public record BId(String value) implements Identifier<String> {}
```

两个类型会消费同一条物理序列，号码不会因为 Java 类型不同而隔离。启动时 `SegmentIdStrategy` 会对当前时间下解析出的重复 key 打 warning，但仍允许共享。

如果希望各自独立递增，必须确保最终物理 `seq_key` 不同。不要仅依赖 Java 类型名来区分。

## 5. 临时 ID 与配置式业务号

临时 ID 不要求声明 `Identifier<T>` 类型：

```java
String ulid = idGenerator.nextId(IdAlgorithm.ULID);
String uuid = idGenerator.nextId(IdAlgorithm.UUID_V7);
```

临时 SEGMENT 业务编号通过配置定义：

```java
String orderNo = idGenerator.nextBusinessId("ORDER");
// 等价于 idGenerator.nextId(IdAlgorithm.SEGMENT, "ORDER")
```

临时 SEGMENT 的配置由 `identifier.segment.business-types` 提供，配置项字段与 `TemporarySegmentDefinition` 对应：

| 配置字段 | 作用 |
|---|---|
| `namespace` | 命名空间，必填 |
| `business-key` | 业务序列名，必填 |
| `format` | 返回字符串模板，默认 `%s` |
| `sequence-key-format` | 物理序列键模板；空值时默认 `namespace:businessKey` |
| `date-pattern` | `%d` 日期格式，默认 `yyyyMMdd` |
| `sequence-length` | 流水号补零宽度 |

示例（注意模板使用 `%d`，不是 `{yyyyMMdd}`）：

```yaml
identifier:
  segment:
    business-types:
      ORDER:
        namespace: annuity
        business-key: order
        format: "ORD-%d-%s"
        sequence-key-format: "annuity:order:%d"
        date-pattern: "yyyyMMdd"
        sequence-length: 8
      PAYMENT:
        namespace: annuity
        business-key: payment
        format: "PAY-%d-%s"
        sequence-key-format: "annuity:payment:%d"
        date-pattern: "yyyyMMdd"
        sequence-length: 10
```

调用：

```java
String orderNo = idGenerator.nextBusinessId("ORDER");
String paymentNo = idGenerator.nextBusinessId("PAYMENT");
```

业务类型 key 区分大小写；实现会 trim key 前后的空格。未知业务类型会抛出 ID 配置异常。

## 6. Spring Boot 接入

### 6.1 Maven 依赖

根据应用实际使用的算法引入对应模块。典型用法：

```xml
<dependency>
    <groupId>com.alpha</groupId>
    <artifactId>identifier-spring-boot-starter</artifactId>
</dependency>

<!-- 按需引入：强类型或临时 ULID -->
<dependency>
    <groupId>com.alpha</groupId>
    <artifactId>identifier-ulid</artifactId>
</dependency>

<!-- 按需引入：强类型或临时 UUIDv7 -->
<dependency>
    <groupId>com.alpha</groupId>
    <artifactId>identifier-uuid</artifactId>
</dependency>
```

SEGMENT 当前由 starter 的普通依赖引入，且依赖 DataSource 才会装配 JDBC 实现。

### 6.2 注解扫描

```yaml
identifier:
  scan-packages:
    - com.example.order.domain
    - com.example.customer.domain
```

只扫描指定包及其子包中的 `@IdDefinition` 类型。配置了扫描包但没有扫描到任何定义会启动失败。若 `scan-packages` 为空，当前 scanner 返回空列表，registry 也为空；此时强类型 ID 调用会因找不到定义失败。

建议只扫描业务 ID 类型所在的明确包，不要扫描整个第三方依赖树。

### 6.3 SEGMENT 配置

```yaml
identifier:
  segment:
    enabled: true
    step: 100
    buffer-cache-size: 1024
    verify-schema: true
```

- `step`：每次向数据库申请的号段长度，必须大于 0。
- `buffer-cache-size`：本地最多缓存多少个物理 `seq_key` 的双缓冲状态，必须大于 0。
- `verify-schema`：启动时是否检查号段表结构。
- `business-types`：临时业务号定义。

`step` 对同一个物理 `seq_key` 必须保持一致；数据库记录首次建立时固定 step，后续不同 step 会报错。修改 step 前必须规划已有序列数据迁移，不能直接滚动改配置。

### 6.4 数据库表

执行 `identifier-segment/src/main/resources/t_id_generator.sql` 创建表：

```sql
CREATE TABLE t_id_generator (
    seq_key     VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    max_id      BIGINT NOT NULL DEFAULT 0,
    step        INT NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
                ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (seq_key),
    CHECK (step > 0),
    CHECK (max_id >= 0)
) ENGINE=InnoDB;
```

生产表结构以模块内 SQL 文件为准。`seq_key` 最长 64 字符；区分大小写（`utf8mb4_bin`）。使用 MySQL / InnoDB 的事务与原子更新语义。

## 7. SEGMENT 内部实现与一致性

### 7.1 数据库分配

`JdbcSegmentAllocator` 在事务中：

1. `INSERT ... ON DUPLICATE KEY UPDATE` 确保 `seq_key` 行存在。
2. 执行 `UPDATE t_id_generator SET max_id = max_id + step ...` 原子占用一个号段。
3. 在同一事务连接读取新的 `max_id`。
4. 调用方根据 `max_id` 和 `step` 计算区间 `[max_id-step+1, max_id]`。

多实例下号段不重叠的正确性由数据库原子更新与行锁保证，不依赖 JVM 内锁。

### 7.2 本地双缓冲

`SegmentIdSource` 为每个 `seq_key` 维护：

- `current`：当前消费号段。
- `next`：后台预加载的下一号段。
- 低水位触发异步预加载。
- 当前号段耗尽时优先切换 `next`，没有可用预取段时同步取段。
- 本地缓冲按访问顺序 LRU 淘汰，默认最多 1024 个 key。
- 允许因进程退出、缓存淘汰、号段切换而跳号；不允许重号。

预加载失败不会破坏当前号段，号段耗尽时同步重试。`SegmentIdSource` 有后台 daemon 线程池，`SegmentIdStrategy.close()` 会关闭 source。

## 8. 扩展点

### 8.1 新增一种算法

实现 `IdStrategy`：

```java
public final class MyIdStrategy implements IdStrategy {
    @Override
    public IdAlgorithm algorithm() {
        return IdAlgorithm.MY_ALGORITHM;
    }

    @Override
    public Object generate(IdDescriptor definition, String prefix) {
        // 返回与定义 valueType 相匹配的底层值
    }

    @Override
    public String generateTemporary() {
        // 可选：支持 IdGenerator.nextId(algorithm)
    }
}
```

扩展步骤：

1. 在 `IdAlgorithm` 增加枚举值。
2. 新建独立算法模块，实现 generator 与 `IdStrategy`。
3. 确定 `IdDescriptor` 对该算法允许的值类型和注解属性；目前非 SEGMENT 算法会拒绝所有 SEGMENT 专属非默认属性。
4. 提供 Spring Boot 自动配置，将 Strategy 注册为 Bean，并用 `@ConditionalOnClass` / `@ConditionalOnMissingBean` 保持可选和可替换。
5. 若要支持临时 ID，实现 `generateTemporary()`；否则保留默认“不支持”异常。
6. 增加算法格式、边界、并发和 Spring 装配测试。

### 8.2 替换号段持久层

`SegmentAllocator` 是号段持久层扩展接口：

```java
public interface SegmentAllocator {
    long nextMaxId(String seqKey, int step);
}
```

可实现其他数据库或远程分配器，但必须满足：

- 对相同 `seqKey` 的号段分配是跨实例原子的。
- 不同调用返回的号段永不重叠。
- `step` 不匹配时明确失败。
- 返回值是分配区间上界（含）。
- 持久化事务失败不能返回一个实际上未占用的区间。

然后以自定义 Bean 替换默认 `JdbcSegmentAllocator` / `SegmentIdSource` 相关 Bean。当前自动配置的条件和 Bean 粒度需结合实际替换需求验证。

### 8.3 自定义 ID 策略或生成器

- 可提供自定义 `IdStrategy`，但同一 `IdAlgorithm` 只能有一个策略。
- 可提供自定义 `IdGenerator` Bean，starter 的默认 `DispatchingIdGenerator` 使用 `@ConditionalOnMissingBean(IdGenerator.class)`，因此可整体替换。
- 可提供自定义 `Clock` Bean；默认使用 `Clock.systemDefaultZone()`。SEGMENT 的日期格式化使用该 Clock。
- ULID / UUID generator 可通过替换对应 Bean 自定义，但要确保策略引用到预期 Generator。

## 9. 错误与校验边界

主要校验位置：

| 位置 | 校验内容 |
|---|---|
| `IdDefinitionRegistry` | 是否标注、是否实现 Identifier、泛型值类型、构造器、record 字段数 |
| `IdDescriptor` | 支持值类型；ULID / UUIDv7 必须 String；非 SEGMENT 不允许设置 SEGMENT 属性 |
| `SegmentDefinition` | namespace / businessKey 非空；模板 token 合法；非空 format 必须包含 `%s`；日期模板合法 |
| `SegmentIdStrategy` | step、临时业务类型、最终 sequence key 长度和非空 |
| `JdbcSegmentAllocator` | seqKey、step、step 一致性、Long 溢出 |
| `SegmentSchemaValidator` | `t_id_generator` 所需列是否存在 |

业务代码应依赖 `IdGenerator` 与具体 ID 值对象，不应直接依赖 `UlidGenerator`、`UuidV7Generator` 或 `JdbcSegmentAllocator`。

## 10. 当前源码需要注意 / 建议修正

以下是从当前源码直接观察到的行为，Agent 修改模块时应先核对：

1. **`IdDefinition` 原注释不够准确**：原注释把 `%n` 称为“logical name”，没有说明它的精确展开值是 `namespace_businessKey`；没有解释 `%p` 的调用来源、两个模板的 token 差异、默认格式和 Long 行为。已建议将 `IdDefinition.java` Javadoc 更新为本文所列的完整契约。
2. **测试资源中的示例 YAML 与实现不一致**：`identifier-spring-boot-starter/src/test/resources/application.yml` 使用 `sequence-key-format: "ORDER_{yyyyMMdd}"` 形式，但实现只识别 `%n`、`%p`、`%d`，花括号日期写法不会被格式化，并会作为普通字符保留。应改为 `ORDER_%d` 等形式。
3. **测试 YAML 的 `format: "%s%s"` 会重复输出流水号**：这不是“前缀 + 序列号”；前缀 token 应写 `%p`，例如 `"ORDER-%p-%s"`。
4. **`SegmentProperties.enabled` 默认值与条件注解存在不一致风险**：record 的 `enabled` 默认值是 `false`，但 `SegmentAutoConfiguration` 的 `@ConditionalOnProperty` 设置 `matchIfMissing = true`，即配置缺失时条件仍匹配；当前代码也没有读取 `properties.enabled()` 再判断。需要明确期望默认启用还是默认禁用，并统一 `@DefaultValue`、`matchIfMissing` 与测试。
5. **starter 当前不是纯可选算法聚合器**：`identifier-segment` 是普通依赖，而 ULID / UUID 是 optional；即使业务只用 ULID，starter 的依赖图仍可能引入 JDBC / TX。若目标是算法实现完全按需引入，应重新拆分 starter 或将 segment 依赖改为 optional 并调整自动配置装配。
6. **`IdDefinitionRegistry.resolveIdentifierValueType` 只遍历直接接口**：直接实现 `Identifier<T>` 是当前可靠用法；通过父接口间接实现可能无法识别。若希望支持继承层次，需要增强泛型解析并补测试。
7. **日期切换与物理 key**：当 `sequenceKeyFormat` 含 `%d`，日期变化会产生新的物理序列 key；这意味着每天独立计数。若 `format` 含 `%d` 但 `sequenceKeyFormat` 不含 `%d`，只是输出带日期，序列本身不会每日重置。
8. **共享序列 warning 只按启动时的当前日期解析**：动态日期 key 可能在后续日期发生碰撞，而启动时检查无法穷举所有日期。物理 key 的唯一性应由设计者保证。
9. **Long 型 SEGMENT 的格式属性不参与返回值格式化**：它只返回数值。不要在 Long ID 注解上配置期望生效的字符串前缀或补零。
10. **`SNOWFLAKE` 枚举暂不可用**：除非补齐实现和自动配置，否则不要在业务 ID 上选择它。

## 11. Agent 修改与使用约定

Agent 在扩展或使用该模块时遵守：

- 先读取 `identifier-api` 的契约，再修改算法实现；不要把 Spring / JDBC 类型引入 API。
- 新业务 ID 优先使用一字段 record + `@IdDefinition`。
- ULID / UUIDv7 注解只写 `algorithm`；不要配置 SEGMENT 属性。
- 业务单号使用 SEGMENT String；内部数值主键可使用 SEGMENT Long。
- `namespace` + `businessKey` 定义逻辑序列归属；最终 `sequenceKeyFormat` 决定物理共享边界。
- `%s` 只属于 `format`；`sequenceKeyFormat` 不支持 `%s`。
- `%p` 只有调用 `nextId(type, prefix)` 时才有值；临时业务号 API 不传 prefix。
- 号段 step 对同一物理 key 必须固定；上线后不要随意调整。
- 生成 ID 不代表业务数据已持久化；业务事务、唯一约束和幂等仍由业务模块负责。
- 修改模板规则、注册约束、自动配置条件时，必须同步更新 Javadoc、配置示例和测试。

