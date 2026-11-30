# 企业年金业务流程编排内核（`annuity-process-kernel`）技术文档

## 一、 架构定位

`annuity-process-kernel` 是一个面向企业年金业务场景（受托、账管、投管等多角色协同办理）的**轻量化、配置驱动、SPI 可扩展的业务流程编排内核（Starter Library）**。

* **解决的核心痛点**：传统 BPMN 工作流引擎（如 Activiti / Camunda）过重且难以适配多维差异化业务规则，而硬编码 `if/else` 状态机在新增业务类型或定制客户/计划个性步骤时会导致核心代码频繁改动。
* **核心定位**：
1. **通用基础设施封装**：开箱即用提供批次拆单管理、表单解析衔接、证明材料收集、多级角色/计划范围审批、外部核心系统受理及回执单据生成等共性能力。
2. **配置驱动步骤管道**：通过六维上下文（业务类型、客户、产品、计划、运营模式、账管人）动态匹配流程配置（`ProcessProfile`），由配置中的 `steps` 序列驱动流程推进与回退。
3. **SPI 极简扩展**：各业务服务无需修改内核，只需实现 `ProcessStepHandler` 接口并注册为 Spring Bean，即可将自定义业务步骤编排进任意流程节点。
4. **纯拉取（Pull）交互与全链路审计**：天然适配无主动推送通道的纯 HTTP Request-Response 前端架构，每一步流转均沉淀结构化审计轨迹（`StepTrail`）并发布事务性 Outbox 领域事件。



---

## 二、 架构设计

### 1. 模块分层（DDD 洋葱架构）

```text
annuity-process-kernel
├── kernel-domain                 # 纯领域层（零框架依赖）
│   ├── model/                    # 聚合根（ApplyOrder, ApprovalInstance, BusinessBatch）、值对象（ProcessRule, StepExecutionModels）
│   ├── service/                  # 领域服务（ProcessOrchestrationDomainService：智能回退与逆序补偿）
│   ├── spi/                      # 业务扩展点契约（ProcessStepHandler, StepOutcome）
│   ├── port/                     # 领域仓储与外部防腐端口（KernelPorts）
│   └── event/ & exception/       # 领域事件（KernelEvents）与领域异常（KernelError）
├── kernel-application            # 应用编排层（纯业务编排，不依赖外部微服务协议）
│   ├── service/                  # 核心编排引擎（ProcessEngineService）与前端读模型（ProcessSnapshot）
│   ├── step/                     # 内置通用 SPI 步骤实现（表单解析、外部校验、材料收集、多级审批、外部受理）
│   ├── listener/                 # 领域事件监听器（BatchLifecycleEventListener：子单完成联动批次统计）
│   ├── profile/                  # 六维配置模型（ProcessProfile）
│   └── port/                     # 应用层外部能力端口（FileTransferPort, OperatorContextPort）
├── kernel-infrastructure         # 基础设施适配器层
│   ├── repository/               # Spring JdbcClient 持久化实现（JdbcKernelRepositories）
│   ├── adapter/                  # 外部服务防腐适配器（FileServiceTransferAdapter, FileServiceReceiptAdapter）
│   └── web/                      # 可选自动装配的通用 REST API（AnnuityKernelController）
└── kernel-spring-boot-starter    # Spring Boot 自动装配与数据库 Schema 初始化

```

### 2. 核心领域模型与交互模型

* **三大聚合根边界**：
* **`BusinessBatch`（业务批次）**：管理整批发起的业务头信息、拆单子集索引、成功/失败子单计数、整批自动办结（`COMPLETED` / `PARTIALLY_COMPLETED`）与整批作废（`CANCELLED`）。
* **`ApplyOrder`（业务受理单）**：维护配置步骤列表（`configuredSteps`）、步骤游标（`currentStepIndex`）、宏观生命周期状态（`RUNNING` / `WAITING_HUMAN` / `WAITING_ASYNC` / `COMPLETED` / `REJECTED`）、一等核心字段（`acceptanceNo`）、跨步骤属性黑板（`attributes`）以及全链路审计轨迹（`trails`）。
* **`ApprovalInstance`（审批流程实例）**：固化多级审批节点与有权审批人快照，支持同级互审回避、逐级审批、业务驳回（`REJECTED`）及申请人退回修改时的撤回作废（`CANCELLED`）。


* **Pull（拉取）式状态机交互**：
* 当流程进入需要人工介入的步骤时，步骤处理器返回 `StepOutcome.suspendForHuman(HumanActionSpec, outputs)`，引擎将挂起状态与前端渲染指令持久化后结束本次请求。
* 前端通过 `GET /applies/{applyId}` 拉取 `ProcessSnapshot` 渲染界面；用户操作后调用 `POST /applies/{applyId}/transition` 唤醒当前步骤继续执行。



---

## 三、 核心功能

1. **六维精准策略路由（`ProcessProfile`）**：
* 支持按 `bizType`（必选精确匹配） + `customerCode` + `productCode` + `planCode` + `operationMode` + `accountManagerCode` 进行特异性加权匹配（支持 `*` 通配），决定当前单据经过哪些步骤、是否启用多级审批以及使用哪套回执单模板。


2. **自动连续推进管道（Auto-Chaining Pipeline）**：
* 引擎从当前游标开始执行步骤处理器；只要处理器返回 `Proceed`，引擎自动将输出写入黑板并推进至下一步，连续穿透所有纯自动步骤，直到遇到需要人工操作（`SuspendForHuman`）、异步等待（`SuspendForAsync`）、业务阻断（`Block`）或流程办结。


3. **智能回退与逆序补偿（Smart Rollback）**：
* 用户触发 `PREV`（上一步）时，`ProcessOrchestrationDomainService` 自动跳过纯自动步骤（`isInteractive() == false`），精准定位到最近的前置人工交互节点；
* 校验路径上所有步骤均允许回退（`supportsRollback() == true`，已提交外部核心受理等不可逆里程碑自动拦截），并逆序触发沿途步骤的 `onRollback` 补偿钩子（如自动作废进行中的审批单、重置确认状态）。


4. **异步领域事件唤醒（Async Resume）**：
* 针对后台大文件解析或外部核心系统异步办理，步骤返回 `SuspendForAsync(expectedEventType)`；当对应 MQ/领域事件到达时，消费者调用 `engineService.resumeByAsyncEvent(...)` 精准唤醒并推进后续流程。


5. **批次与子单双向联动**：
* 子单办结或驳回时，通过领域事件自动更新所属 `BusinessBatch` 的完成计数，全部子单结束时批次自动完结；支持在外部受理前执行整批作废（`cancelBatch`）。


6. **全链路可观测性与 Outbox 审计**：
* 通过 `BusinessIdContext` 在批次（`BatchId`）与子单（`ApplyId`）之间自动切换作用域，保证日志（`[biz:...]`）、分布式链路追踪与 `domain_event_outbox` 事件表中的 `business_id` 100% 准确归集。



---

## 四、 详细用法

### 1. 业务服务引入依赖

在业务服务的 `pom.xml` 中引入 Starter（将自动装配内核引擎、内置步骤、Jdbc 仓储与通用 REST 接口）：

```xml
<dependency>
  <groupId>com.alpha</groupId>
  <artifactId>kernel-spring-boot-starter</artifactId>
  <version>1.0-SNAPSHOT</version>
</dependency>

```

### 2. 配置 YAML 流程规则（`ProcessProfile`）

在业务服务中配置不同业务场景的步骤编排与审批规则（示例）：

```yaml
profileKey: ANNUITY_ENROLL:000234:COLL:TWO_STEP
bizType: ANNUITY_ENROLL
customerCode: "000234"
productCode: PROD-COLL-1
planCode: "*"
operationMode: TRUSTEE_AND_ACCOUNT_MANAGER
accountManagerCode: "*"
steps:
  - FORM_PARSE             # 内置：表单解析检查
  - CUSTOM_RISK_CHECK      # 扩展：业务线自定义 SPI 步骤
  - EXTERNAL_VALIDATE      # 内置：外部核心业务校验
  - MATERIAL_COLLECT       # 内置：证明材料收集
  - APPROVAL               # 内置：多级角色/计划范围审批
  - SUBMIT_EXTERNAL        # 内置：外部核心受理与回执单据生成
receiptTemplateCode: enterprise-annuity-enroll-template
approval:
  enabled: true
  nodes:
    - nodeOrder: 1
      planScope: CURRENT_PLAN
      roleScope: SAME_ROLE_PEER
      roleCodes: ["OPER_MAKER"]
    - nodeOrder: 2
      planScope: CURRENT_PLAN
      roleScope: HIGHER_ROLE
      roleCodes: ["OPER_CHECKER"]
uiSchema:
  allowSplitByPlan: true
  showPreviewBeforeSubmit: true

```

### 3. 内置通用 REST API（开箱即用）

引入 Starter 后默认自动暴露以下接口（可通过 `alpha.kernel.web.base-path` 修改前缀，或 `alpha.kernel.web.enabled=false` 关闭）：

* `POST /api/v1/annuity/batches`：校验在途冲突并创建业务批次
* `POST /api/v1/annuity/batches/{batchId}/start`：按拆单维度创建子受理单并启动流程引擎
* `GET /api/v1/annuity/batches/{batchId}`：查询批次总览及所有子单快照
* `POST /api/v1/annuity/batches/{batchId}/cancel`：整批作废
* `GET /api/v1/annuity/applies/{applyId}`：拉取单笔受理单完整快照（含 `configuredSteps`、`currentStepIndex`、`pendingAction`、`trails`）
* `POST /api/v1/annuity/applies/{applyId}/transition`：推进下一步（`NEXT`）或智能回退上一步（`PREV`）
* `POST /api/v1/annuity/files/form-upload-token` & `material-upload-token` & `GET /files/{fileId}/download-token`：签发文件服务一次性传输凭证

### 4. 内置默认步骤编码清单

| 步骤编码（`stepCode`） | 交互属性 | 可回退 | 功能说明 |
| --- | --- | --- | --- |
| `FORM_PARSE` | 人工交互 | 是 | 检查表单解析结果，有错挂起下载错误明细并重传，无错自动放行 |
| `EXTERNAL_VALIDATE` | 人工交互 | 是 | 调用外部核心校验，阻断则停驻提示修正，警告则挂起等待确认 |
| `MATERIAL_COLLECT` | 人工交互 | 是 | 查询所需证明材料清单并挂起等待上传绑定 |
| `APPROVAL` | 人工交互 | 是（退回作废审批单） | 按六维规则解析审批人并驱动多级审批流转 |
| `SUBMIT_EXTERNAL` | 异步等待 | **否（不可逆）** | 提交外部核心受理、写入 `acceptanceNo`、生成 PDF 受理回执并等待外部办结事件 |

---

## 五、 扩展点（SPI 与适配端口）

业务服务可根据自身领域需求实现以下 5 个标准扩展点（全部基于 Spring Bean 自动发现与 `@ConditionalOnMissingBean` 覆盖机制）：

### 1. 自定义业务步骤扩展（核心 SPI：`ProcessStepHandler`）

当业务需要插入专属规则校验、额度试算或特定数据处理步骤时，只需实现 `ProcessStepHandler`：

```java
@Component
public class AnnuityQuotaCheckStepHandler implements ProcessStepHandler {

  private final FileTransferPort fileTransferPort;

  public AnnuityQuotaCheckStepHandler(FileTransferPort fileTransferPort) {
    this.fileTransferPort = fileTransferPort;
  }

  @Override
  public String stepCode() {
    return "CUSTOM_RISK_CHECK"; // 对应 YAML steps 中的编码
  }

  @Override
  public boolean isInteractive() {
    return false; // false 表示纯后台自动步骤，智能回退时会自动跳过此步骤
  }

  @Override
  public StepOutcome execute(StepContext context) {
    // 1. 从黑板读取前序步骤产出的解析文件 ID
    String parsedFileId = context.getAttribute("parsedDataFileId", String.class);

    // 2. 流式逐行消费解析数据（防大文件 OOM）
    long count = fileTransferPort.consumeParsedRecords(parsedFileId, row -> {
      // 执行自定义业务校验或额度计算
    });

    // 3. 返回流转指令：
    // - StepOutcome.proceed(outputs): 完成并自动推进下一步
    // - StepOutcome.suspendForHuman(action, outputs): 挂起等待前端人工处理
    // - StepOutcome.suspendForAsync(eventType, outputs): 挂起等待异步领域事件
    // - StepOutcome.block(blockers, errorFileId): 阻断并停留在当前步骤
    return StepOutcome.proceed(Map.of("riskChecked", true, "checkedCount", count));
  }
}

```

### 2. 外部核心业务系统防腐端口（`KernelPorts.ExternalBusinessPort`）

业务服务必须提供此端口的 `@Bean` 实现，用于对接具体的企业年金核心业务系统：

* `checkConflict(...)`：外部在途业务互斥检查；
* `validateBusiness(ApplyOrder)`：外部业务规则校验（返回阻断列表与提示列表）；
* `queryRequiredMaterials(ApplyOrder)`：动态计算所需证明材料清单；
* `submitToExternal(ApplyOrder)`：提交外部核心正式受理并返回唯一受理号（`acceptanceNo`）；
* `archiveMaterials(...)`：归档证明材料。

### 3. 审批人目录解析端口（`KernelPorts.ApproverDirectoryPort`）

业务服务实现此端口以对接企业权限/组织架构中心，根据节点配置的 `PlanScopeType`（当前计划/上级计划/产品下全计划等）与 `RoleScopeType`（同级角色排除提交人互审/上级角色/指定角色）返回有资格审批的用户 ID 列表。

### 4. 六维流程配置仓储（`ProcessProfile.Repository`）

默认提供基于本地 YAML 文件的 `YamlProcessProfileRepository`，业务服务可通过注册自定义 Bean 对接配置中心（Nacos / Apollo）或数据库动态流程配置表。

### 5. 当前操作人上下文端口（`OperatorContextPort`）

内核默认从 HTTP 请求头 `X-Operator-Id` 获取操作人；业务服务可注册自定义 `@Bean OperatorContextPort` 对接统一认证中心（Spring Security / JWT / Sa-Token），确保所有步骤流转与审批动作自动记录真实操作员身份。
