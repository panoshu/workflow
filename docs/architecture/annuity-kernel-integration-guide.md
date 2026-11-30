# 企业年金业务办理 Kernel 对接与人工介入指南

## 1. 业务服务项目结构建议
* **平台级基础设施（如 `file-service`、`external-service`、`annuity-process-kernel`）**：采用 **DDD 多模块结构**（`api` / `domain` / `application` / `infrastructure` / `starter`），便于独立发布 `*-api` 给上游调用。
* **具体业务办理服务（引入 `annuity-process-kernel` 的几十种年金业务，类似 `demo-app`）**：推荐 **单模块按包分层**（`web` / `service` / `domain` / `infrastructure`），无需每个业务服务都拆成 5~6 个 Maven 子模块。

---

## 2. 统一流程驱动引擎：`advance(applyId, NEXT / PREV, payload)`
前端无需关心底层具体调用哪个步骤接口，只需两个统一接口：
1. `GET /applies/{applyId}/snapshot`：获取 `ProcessSnapshot`（含当前 `status`、`nextHumanAction`、`uiSchema`）。
2. `POST /applies/{applyId}/advance`：传入 `{"direction": "NEXT" | "PREV", "payload": {...}}`，由内核结合当前状态与 `ProcessProfile.steps` 自动决定推进到哪一步（或跳过未配置的步骤）、以及回退到哪一步。

### 状态与人工动作对照表
`AnnuityProcessService.getProcessSnapshot(applyId)` 会向前端返回 `ProcessSnapshot`，其中的 `nextHumanAction` 明确告知前端当前需要的人工操作：

| `ApplyStatus` | `nextHumanAction` | 前端交互与后端对接方式 |
| :--- | :--- | :--- |
| `DRAFT` | `UPLOAD_OR_INPUT_DATA` | 调 `KernelFileBridgeService.issueFormUploadToken` 上传表单（或页面单笔录入）。 |
| `FORM_PARSE_FAILED` | `DOWNLOAD_AND_FIX_FORM_ERRORS` | 展示 `errorReportFileId`，调 `issueDownloadToken` 下载带“校验错误原因”列的 Excel；用户修改后重新上传，调 `reuploadParsedForm`。 |
| `BLOCKED_FIX_REQUIRED` | `FIX_BLOCKER_ISSUES` | 展示 `blockerMessages`，用户修正数据或先办结前置业务后，重新调用 `validateApply(applyId, operatorId)`。 |
| `CONFIRM_REQUIRED` | `CONFIRM_WARNINGS` | 展示 `warningMessages` 与 `uiSchema.confirmPrompt`，用户勾选确认后调 `confirmWarnings(applyId, operatorId)`（自动落库并发布 `ApplyWarningConfirmedEvent` 审计事件）。 |
| `MATERIALS_PENDING` | `UPLOAD_MATERIALS` | 展示 `requiredMaterials`（计划级/员工级），调 `issueMaterialUploadToken` 上传单文件或 `.zip` 压缩包（系统不校验压缩包内容），再调 `bindMaterials(applyId, fileIds, operatorId)`。 |
| `READY_TO_SUBMIT` | `PREVIEW_AND_SUBMIT` | 前端展示预览页，用户核对后点击提交 -> 调 `submitOrStartApproval(applyId, operatorId)`。 |
| `PENDING_APPROVAL` | `APPROVE_OR_REJECT` | 使用 `currentEligibleApprovers` 控制按钮权限；审批人调 `approveNode`（全部通过后**自动提交外部受理并生成受理回执**）或 `rejectNode`（驳回结束）。 |
| `ACCEPTED` / `ARCHIVING` | `NONE_IN_TRANSIT` | **在途业务**：下载 `receiptFileId` 受理单；异步监听 `ApplyAcceptedEvent` 推送材料至外部系统归档；等待外部回调 `handleExternalCallback`。 |

---

## 3. 业务服务接入示例

### 3.1 引入依赖与配置（`application.yml`）
```yaml
alpha:
  file:
    base-url: http://127.0.0.1:58085
  cache:
    definitions:
      process-profile:
        mode: BOTH
        expire-seconds: 600
        local-limit: 500
        sync-local: true
```

### 3.2 业务策略配置（`classpath*:process-profiles/*.yml`）
```yaml
profileKey: "ANNUITY_ENROLL:000234:TRUSTEE_AND_ACCOUNT_MANAGER"
bizType: "ANNUITY_ENROLL"
customerCode: "000234"
operationMode: "TRUSTEE_AND_ACCOUNT_MANAGER"
steps:
  - "CONFLICT_CHECK"
  - "DATA_INPUT"
  - "EXTERNAL_VALIDATE"
  - "MATERIAL_COLLECT"
  - "PREVIEW"
  - "SUBMIT_EXTERNAL"
receiptTemplateCode: "enterprise-annuity-enroll-template"
approval:
  enabled: true
  nodes:
    - nodeOrder: 1
      planScope: "CURRENT_PLAN"       # 同层级当前计划
      roleScope: "SAME_ROLE_PEER"     # 同角色互审（自动排除发起人）
      roleCodes: ["OPERATOR"]
    - nodeOrder: 2
      planScope: "ALL_PLANS_OF_CUSTOMER" # 客户下所有产品的所有计划
      roleScope: "SPECIFIED_ROLE"
      roleCodes: ["CUSTOMER_MANAGER"]
```

### 3.3 实现两个轻量 SPI Bean
```java
@Component
@RequiredArgsConstructor
public class AnnuityExternalBusinessSpi implements KernelPorts.ExternalBusinessPort {
  private final TradeQueryApi tradeQueryApi; // 直接复用 external-api 能力

  @Override
  public KernelPorts.ConflictCheckResult checkConflict(String bizType, String customerCode, String planCode) {
    return new KernelPorts.ConflictCheckResult(true, null);
  }

  @Override
  public KernelPorts.ValidationOutcome validateBusiness(ApplyOrder order) {
    // 调用外部查询投资组合或账户状态，返回 blockers（阻断）与 warnings（提示）
    return new KernelPorts.ValidationOutcome(List.of(), List.of("存在历史待确认记录"));
  }
  // ... queryRequiredMaterials / submitToExternal / archiveMaterials
}
```
