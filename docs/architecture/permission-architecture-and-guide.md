# 多维权限体系设计与开发使用指南

## 1. 整体架构与五维融合模型

本平台面向企业年金多渠道（互联网营业厅 `INTERNET`、总部运营 `HQ`、银行网点 `BRANCH`）与多计划（单受托 / 3+1）场景，采用**“渠道隔离 + 计划作用域 + 多维业务规则裁剪 + RBAC 动作分级 + 跨计划代办”**五维融合权限模型。

```mermaid
flowchart LR
  U["登录主体 (User + Channel)"] --> P["可选计划池 (Plan + Delegation)"]
  P --> R["PlanBizRuleEvaluator 五维规则融合"]
  R --> B["当前计划可用业务域 (planBiz)"]
  U --> RBAC["auth_user_plan_role -> auth_role_permission"]
  RBAC --> F["按 planBiz 过滤 & 叠加 GLOBAL 权限"]
  B --> F
  F --> S["写入 Sa-Token TokenSession (ALPHA_AUTH_PERMS)"]
  F --> M["过滤 auth_sys_menu 动态菜单"]
  S --> SDK["各微服务 @CheckPermission + @CheckPlanScope"]
  M --> FE["前端 session.menus + matchPermission()"]
```

### 核心表与组件职责
| 组件 / 表名 | 职责说明 |
| :--- | :--- |
| `auth_customer_channel_config` | 客户级渠道开关（互联网/网点）与允许的登录方式 |
| `auth_plan_metadata` | 计划元数据（归属客户、产品、运作模式、账管人） |
| `auth_plan_biz_rule` | 多维度业务类型准入/禁用规则（支持 5 个维度） |
| `auth_user_plan_role` | 用户在指定 `plan_code`（或 `GLOBAL`）上担任的角色 |
| `auth_role_permission` | 角色绑定的细粒度权限码（`<BIZ>:<ACTION>`） |
| `auth_biz_delegation` | 有效期内的跨计划/跨主体业务代办授权 |
| `auth_sys_menu` | 受渠道、计划绑定、运作模式、权限码四重过滤的动态菜单 |
| `PlanBizRuleEvaluator` | 纯领域服务，按维度粒度优先级融合计算当前计划可办业务集 |
| `AlphaStpInterface` / `PermissionAspect` | `auth-sdk` 组件，从 `TokenSession` 读取生效权限并拦截 `@CheckPermission` |

---

## 2. 多维度业务规则融合机制（`PlanBizRuleEvaluator`）

系统支持从**“计划能办哪些业务”**与**“业务能被哪些计划使用”**两个方向配置规则，底层统一收口在 `auth_plan_biz_rule` 表，按**粒度从粗到细**依次叠加融合：

1. **基础默认集**：`ANNUITY_ENROLL`、`ANNUITY_PAY`、`ANNUITY_TRANSFER`
2. **`OPERATION_MODE`（优先级 10）**：按运作模式（如 `SINGLE_TRUSTEE` 单受托）批量配置
3. **`ACCOUNT_MANAGER`（优先级 20）**：按账管人机构（如 `ABC`、`CCB`）配置
4. **`PRODUCT`（优先级 30）**：按年金产品代码配置
5. **`CUSTOMER`（优先级 40）**：按企业客户号配置
6. **`PLAN_OVERRIDE`（优先级 50）**：单个计划号特例覆盖（优先级最高）

### 跨维度冲突示例
假设存在以下三条规则（即使数据库查询返回顺序乱序，`PlanBizRuleEvaluator` 也会先按维度优先级排序）：
- `R1 (OPERATION_MODE = SINGLE_TRUSTEE)`：`deny = ["ANNUITY_TRANSFER"]`
- `R2 (CUSTOMER = 000999)`：`allow = ["VIP_FAST_TRACK"]`
- `R3 (PLAN_OVERRIDE = PLAN-ST-VIP)`：`allow = ["ANNUITY_TRANSFER"]`

对于客户 `000999` 的单受托计划 `PLAN-ST-VIP`，最终融合结果依次为：
`基础集` $\rightarrow$ `R1` 剔除 `ANNUITY_TRANSFER` $\rightarrow$ `R2` 增加 `VIP_FAST_TRACK` $\rightarrow$ `R3` 重新放行 `ANNUITY_TRANSFER`，最终得到 `{ANNUITY_ENROLL, ANNUITY_PAY, VIP_FAST_TRACK, ANNUITY_TRANSFER}`。

---

## 3. 经办类权限 vs 管理审核类权限（SoD 四眼原则）

实际业务中“经办办理”与“管理审核/查详情”必须分离，禁止同一人既制单又审批：

### 3.1 配置层面拆解
- **权限码按动作正交分级**：
  - 查询只读：`*:VIEW` / `*:QUERY`（如 `ANNUITY_ENROLL:VIEW`）
  - 经办办理：`*:APPLY`（如 `ANNUITY_ENROLL:APPLY`）
  - 管理审核：`*:APPROVE`（如 `ANNUITY_ENROLL:APPROVE`）
- **角色职责分离（SoD）**：
  - `ROLE_OP`（经办岗）：授予 `ANNUITY_ENROLL:VIEW` + `ANNUITY_ENROLL:APPLY`
  - `ROLE_AUDITOR`（复核/管理岗）：授予 `ANNUITY_ENROLL:VIEW` + `ANNUITY_ENROLL:APPROVE`
  - `HQ` 渠道不再无条件授予 `:*` 通配，总部内部同样按 `auth_user_plan_role` 区分经办岗、复核岗与系统管理员（`ROLE_HQ_ADMIN`）。

### 3.2 后端代码层面用法（多层次示例）

```java
// 1. 详情查询接口：经办岗与审核岗均具备 *:VIEW，支持 Mode.ANY 兼容只读或办理视图
@GetMapping("/applies/{applyId}")
@CheckPermission(value = {"ANNUITY_ENROLL:VIEW", "ANNUITY_ENROLL:APPLY"}, mode = CheckPermission.Mode.ANY)
@CheckPlanScope("#planCode")
public ApiResult<ApplyDetail> getDetail(@PathVariable String applyId, @RequestParam String planCode) {
  ...
}

// 2. 经办办理接口：强校验 *:APPLY 与计划作用域
@PostMapping("/batches/{batchId}/submit")
@CheckPermission("ANNUITY_ENROLL:APPLY")
@CheckPlanScope("#req.planCode")
public ApiResult<Void> submit(@PathVariable String batchId, @RequestBody SubmitReq req) {
  ...
}

// 3. 管理审核接口：强校验 *:APPROVE，并在领域层强制校验同人互斥
@PostMapping("/applies/{applyId}/approve")
@CheckPermission("ANNUITY_ENROLL:APPROVE")
public ApiResult<Void> approve(@PathVariable String applyId) {
  AuthSessionContext ctx = authContext.requireAuthenticated();
  if (ctx.loginUserId().equals(apply.applicantUserId())) {
    throw new BusinessException(WebError.FORBIDDEN); // 四眼原则：不可自办自审
  }
  ...
}
```

### 3.3 前端代码层面用法
登录与切换计划接口会返回 `menus` 与 `permissions`：
```js
import { matchPermission } from '../composables/useSession';

// 按钮级细粒度显隐控制
const canApply = matchPermission(session.permissions, 'ANNUITY_ENROLL:APPLY');
const canApprove = matchPermission(session.permissions, 'ANNUITY_ENROLL:APPROVE');
```
在 Vue 模板中：
```html
<button v-if="matchPermission(session.permissions, 'ANNUITY_ENROLL:APPLY')">提交办理</button>
<button v-if="matchPermission(session.permissions, 'ANNUITY_ENROLL:APPROVE')">审核通过</button>
```

---

## 4. 高频配置场景速查

1. **新增一个企业计划**：在 `auth_plan_metadata` 插入 1 条记录，并在 `auth_user_plan_role` 为经办人绑定 `ROLE_OP` 即可；业务类型、菜单、按钮权限按运作模式/账管人自动继承。
2. **新增一个业务类型**：在 `auth_plan_biz_rule` 按对应维度添加 `allow_biz_types`；在 `auth_role_permission` 为对应角色补充 `NEW_BIZ:VIEW/APPLY/APPROVE`；在 `auth_sys_menu` 添加菜单并配置流程/表单模板。
3. **新增一个菜单**：在 `auth_sys_menu` 插入 1 条记录（指定 `channel`、`operation_mode`、`permission_code`、`plan_required`）。
4. **新增一个后端接口**：在 Controller 方法上标注 `@CheckPermission("BIZ:ACTION")`（按需叠加 `@CheckPlanScope`）。
5. **新增一个角色**：在 `auth_role_permission` 维护该角色对应的 `<BIZ>:<ACTION>` 权限码集合。
6. **新增一个用户**：在 `auth_sys_user` 建档，并在 `auth_user_plan_role` 绑定 `(user_id, plan_code 或 GLOBAL, role_code)`。
