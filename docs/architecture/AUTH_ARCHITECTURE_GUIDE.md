# 企业年金用户与三渠道权限体系架构指南

> 本文档说明 `core/auth`、`auth-service` 与 `gateway-service` 的总体架构设计、权限计算模型、联动机制、越权防护、扩展方式及日常数据配置方法。

---

## 1. 总体架构设计

权限体系采用 **“边端统一鉴权 + 业务服务细粒度校验 + 中心化权限计算”** 的轻量化分层架构，基于 [Sa-Token 1.45.0](https://sa-token.cc/doc.html) 与 Redis 实现：

1. **`core/auth`（公共 SDK 层）**：
   - `auth-sdk-api`：纯 Java 契约，定义 `ChannelType`（三渠道与各自 Token Header）、`AuthSessionContext`、`AuthContextAccessor`、`@CheckPlanScope`、`@ReplayProtected`。
   - `auth-sdk-spring-boot-starter`：Servlet 端自动装配，提供 `StpChannelManager`、`SaTokenAuthContextAccessor`、`PlanScopeAspect`、`ReplayProtectionAspect`，并桥接 `annuity-process-kernel` 的 `OperatorContextPort`。
2. **`auth-service`（中心化认证与授权服务，DDD 四层架构，端口 `58086`）**：
   - `auth-api` / `auth-domain` / `auth-application` / `auth-infrastructure` / `auth-adapter` / `auth-starter`。
   - 负责三渠道登录认证、Token 签发、计划上下文切换、网点二次授权、客户渠道开通、计划创建、经办人开户、代办授权与计划业务准入规则计算。
3. **`gateway-service`（WebFlux 边端网关，端口 `58080`）**：
   - `GatewayAuthConfiguration` 复用 `ChannelType` 为三个渠道构建独立的 `StpLogic`（读取 `X-Internet-Token` / `X-Hq-Token` / `X-Branch-Token`），通过 Redis 共享 Sa-Token 会话状态。
   - `trustedChannelEdgeFilter` 统一规范化 `X-Channel` 请求头并透传下游，防止客户端伪造。
   - 未登录或 Token 失效时统一返回平台标准 `ApiResult`（HTTP `401`，`code = "WEB.0002"`）。

---

## 2. 三渠道隔离与登录模型

| 渠道 (`ChannelType`) | 适用人群 | 专属 Token Header | 并发/互斥策略 | 会话特点 |
| :--- | :--- | :--- | :--- | :--- |
| `INTERNET` | 企业经办人 | `X-Internet-Token` | 单人互斥 (`isConcurrent=false`) | 仅能操作授权计划及有效代办计划；单计划用户登录后自动锁定计划 |
| `HQ` | 总部运营人员 | `X-Hq-Token` | 允许并发 (`isConcurrent=true`) | 可跨客户选定任意计划办理，但仍受该计划自身运作模式/账管人准入规则约束 |
| `BRANCH` | 合作银行柜员 | `X-Branch-Token` | 单人互斥 (`isConcurrent=false`) | 柜员主登录后需经“经办人二次授权”，每次锁定 1 个计划并自动踢出经办人互联网会话 |

> **网点双审计标识**：网点二次登录后，`AuthSessionContext` 同时记录 `tellerId`（柜员）与 `operatorId`（经办人），内核 `OperatorContextPort` 自动将其组合为 `tellerId:operatorId` 写入业务操作人与 Outbox 审计日志。

---

## 3. 权限模型与计算方法

### 3.1 四维权限模型
体系维度为：**客户 (`customerCode`) → 产品 (`productCode`) → 计划 (`planCode`) → 用户 (`userId`)**。

- **用户-计划-角色 (`auth_user_plan_role`)**：同一用户在不同计划上可拥有不同角色（如在 `PLAN-ST-1` 上为 `ROLE_OP`，内部全局角色绑定 `plan_code = 'GLOBAL'`）。
- **角色-权限 (`auth_role_permission`)**：角色绑定细粒度权限编码（格式推荐 `业务域:操作`，如 `ANNUITY_PAY:APPLY`、`SYS:CUSTOMER:OPEN`）。
- **计划准入规则 (`auth_plan_biz_rule`)**：按 `OPERATION_MODE`、`ACCOUNT_MANAGER`、`PRODUCT`、`CUSTOMER`、`PLAN_OVERRIDE` 五个维度配置 `allow_biz_types_json` 与 `deny_biz_types_json`。
  - 例如：`OPERATION_MODE = SINGLE_TRUSTEE` 禁用 `ANNUITY_TRANSFER`；`ACCOUNT_MANAGER = ABC` 开放 `ABC_REPORT`。
- **计划代办授权 (`auth_biz_delegation`)**：支持将某计划的指定业务类型在有效期内授权给其他计划或用户，授权限额不能超出源计划自身准入范围。

### 3.2 服务端权限计算公式（`AuthApplicationService.buildLoginResponse`）
1. **计算当前计划可办业务全集 `planBiz`**：基于基础业务集合，按 `auth_plan_biz_rule` 依次叠加 `allow` 并剔除 `deny`。
2. **计算用户在该计划上的最终权限 `perms`**：
   - 若为 `HQ` 渠道：赋予 `planBiz` 中每个业务类型的通配权限 `BIZ_TYPE:*`，并叠加 `GLOBAL` 权限。
   - 若为 `INTERNET` / `BRANCH`：取用户在 `activePlan` 上分配的 `ROLE -> PERMISSION` 集合，再与 `planBiz` 求交集（`SYS:` 系统管理类权限除外）。
3. **计算可见菜单 `menus`**：按 `channel` 查询 `auth_sys_menu`，同时满足三个条件才下发给前端：
   - `!planRequired || activePlan != null`（需要计划的菜单必须先选定计划）
   - `operationMode == 'ALL' || operationMode == activePlan.operationMode`（运作模式匹配）
   - `permissionCode == null || perms` 命中该权限或存在 `:*` 通配

---

## 4. 人员、权限、菜单、接口四者联动与前后端协作

```
[登录 / 切换计划]
   │
   ▼
auth-service 计算 (availablePlans, activePlanCode, menus, permissions) 并写入 Sa-Token TokenSession
   │
   ├──▶ 前端：按 menus 渲染侧栏导航；按 operationMode 适配表单/卡片；请求头携带 X-Channel + Token
   │
   ├──▶ gateway-service：校验 Token 在 Redis 中的登录态；规范化 X-Channel；转发下游
   │
   └──▶ 业务服务 (demo-app / file-service)：
          ├── AuthContextAccessor.checkPermission("...")  // 接口权限校验
          ├── @CheckPlanScope("#req.planCode")            // 水平越权防护
          └── @ReplayProtected                            // 防重放校验
```

---

## 5. 越权防护与扩展点

### 5.1 越权防护机制
1. **水平越权防护 (`@CheckPlanScope`)**：业务方法标注 `@CheckPlanScope("#planCode")` 后，`PlanScopeAspect` 从 `TokenSession` 取出当前已选定计划 `activePlanCode` 与代办计划集合，若请求传入的 `planCode` 不在允许范围内，直接抛出 `AUTH_403_PLAN`。
2. **交易防重放 (`@ReplayProtected`)**：校验请求头 `X-Nonce` 与 `X-Timestamp`（默认 300s 时间窗口），并通过 `CacheClient`（`replay-nonce`）拦截重复 Nonce。
3. **网点互斥防双端并发**：网点二次登录调用 `StpLogic.kickout(operatorUserId)` 强制下线互联网会话。

### 5.2 扩展方式
- **新增接入渠道**：在 `ChannelType` 枚举新增枚举值并指定 Token Header，`StpChannelManager` 与 `GatewayAuthConfiguration` 会自动为其装配独立 `StpLogic`。
- **替换验证码/UKey 核验**：实现 `AuthModels.SmsVerifierPort` 或 `AuthModels.UkeyVerifierPort` 覆盖默认实现即可。

---

## 6. 日常数据配置方法（新增权限 / 菜单 / 计划规则）

1. **新增权限并授权给角色**：
   ```sql
   INSERT INTO auth_role_permission (role_code, permission_code)
   VALUES ('ROLE_OP', 'ANNUITY_TRANSFER:APPLY');
   ```
2. **新增渠道/运作模式菜单**：
   ```sql
   INSERT INTO auth_sys_menu (menu_code, menu_name, path, channel, operation_mode, permission_code, plan_required)
   VALUES ('TRANSFER_31', '受托转移办理', '/transfer/31', 'INTERNET', 'TRUSTEE_AND_ACCOUNT_MANAGER', 'ANNUITY_TRANSFER:APPLY', TRUE);
   ```
3. **新增计划准入规则**：
   ```sql
   INSERT INTO auth_plan_biz_rule (rule_id, match_dimension, match_value, allow_biz_types_json, deny_biz_types_json)
   VALUES ('R_CUST_888', 'CUSTOMER', '000888', '["SPECIAL_BIZ"]', '[]');
   ```
4. **总部新增客户、计划与经办人（推荐通过前端或 API）**：
   - 开通渠道：`POST /api/v1/auth/customers/open-channel`
   - 新建计划：`POST /api/v1/auth/plans`
   - 新增经办人并绑定计划：`POST /api/v1/auth/operators`
