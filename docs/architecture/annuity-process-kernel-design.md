# 企业年金业务办理核心流程（Kernel）轻量化设计方案

## 1. 架构选型：共享内核（Kernel Library）vs 独立服务
**建议采用“共享内核（`annuity-process-kernel` Starter）”引入业务服务，而非独立部署流程微服务或引入 Camunda/Flowable 等重型 BPMN 引擎。**

* **原因**：
  1. 业务办理的每一步（冲突检查、本地/外部校验、提示规则确认、材料收集、外部受理提交与回调）均与业务表及 Outbox 领域事件处于同一本地数据库事务中；若拆成独立流程服务，会导致跨服务分布式事务与高频 RPC 交互。
  2. 几十种企业年金业务共享同一套状态机骨架，差异主要集中在**步骤裁剪、策略路由与页面展示**，通过“声明式步骤管线 + 6 维策略配置（`ProcessProfile`）”即可轻量实现。

## 2. DDD 核心领域模型
* **`BusinessBatch`（业务批次聚合根，`BatchId`）**：经办人进入特定业务菜单并通过冲突校验后创建，绑定 `bizType`、`operatorId`、`customerCode`、`planCode`，关联拆分产生的一个或多个 `ApplyId`。
* **`ApplyOrder`（业务申请单聚合根，`ApplyId`）**：上传表单按 `planCode`（`file-service` 的 `splitBy: ["planCode"]`）拆分后，每个计划生成独立 `ApplyOrder`；状态机流转：
  `DRAFT -> LOCAL_VALIDATED -> EXTERNAL_VALIDATED -> (CONFIRM_REQUIRED) -> MATERIALS_PENDING -> READY_TO_SUBMIT -> ACCEPTED -> ARCHIVING -> COMPLETED`
  其中 `ACCEPTED` 至 `COMPLETED` 之前均视为**在途业务**，用于后续同计划/同员工的业务冲突拦截。

## 3. 六维差异化配置路由（`ProcessProfile`）
路由键按 `(bizType, customerCode, productCode, planCode, operationMode, accountManagerCode)` 进行**精准度评分匹配**（命中非通配字段越多优先级越高，兜底为 `bizType:DEFAULT`），并通过 `core/cache`（`CacheClient` + JetCache）缓存配置：
* `steps`：有序步骤编码列表（如 `CONFLICT_CHECK`, `DATA_INPUT`, `LOCAL_VALIDATE`, `EXTERNAL_VALIDATE`, `EXTRA_INPUT`, `MATERIAL_COLLECT`, `PREVIEW`, `SUBMIT_EXTERNAL`, `ARCHIVE_MATERIALS`），未配置的步骤自动跳过。
* `uiSchema`：按步骤配置前端展示字段、提示语与受理单模板编码（`receiptTemplateCode`）。

## 4. 平台现有能力复用清单
* **`file-service`**：表单上传与按 `planCode` 拆分（`splitBy`）、友好中文错误 Excel 下载、计划/员工/压缩包材料上传、受理单 PDF/Excel 生成（`generateFromTemplate`）。
* **`core/event`**：Outbox + RocketMQ 虚拟线程投递，消费 `file.form.parsed.v1` 自动拆单，发布 `ApplyAcceptedEvent` 异步触发材料归档至外部系统。
* **`core/identifier` & `core/web/observability`**：`BatchId`（`BAT...`）与 `ApplyId`（`APP...`）嵌套 `BusinessIdContext` 链路透传。
