# 全链路联调启动与操作演示指南

## 一、 架构职责与 Kernel 引入关系
1. **`demo-app` 已引入 `annuity-process-kernel` 与 `auth-sdk-spring-boot-starter`**：
   * 业务服务只需引入 `kernel-spring-boot-starter` 并实现 `ExternalBusinessPort` 与 `ApproverDirectoryPort`（见 `DemoAnnuitySpiConfiguration`），即可自动获得 `/api/v1/annuity/**` 全套批次、拆单、推进/回退、时间线与文件令牌接口。
2. **核心接口归属**：
   * **网关 `gateway-service`（`58080`）**：统一入口，负责边缘渠道识别（`X-Channel`）、Sa-Token 登录校验与路由转发（`lb://auth-service`、`lb://file-service`、`lb://demo-app`）。
   * **权限中心 `auth-service`（`58086`）**：负责 `/api/v1/auth/**`（三渠道登录、切计划、退计划、网点二次登录互踢、代办校验）。
   * **文件服务 `file-service`（`58085`）**：负责 `/public/v1/files/upload`、`/download` 流式传输、Apache Fesod 表单解析拆分与错误明细 Excel 生成。
   * **业务服务 `demo-app`（`58082`）**：承载 `/api/v1/annuity/**`（Kernel 业务流程）与 `/api/v1/demo/config/**`（动态配置与码表），并通过 RocketMQ 消费 `file.form.parsed.v1` 自动拆单。

---

## 二、 后端服务启动顺序
1. **启动基础容器**：确认 Docker 中的 **MySQL 8.4**（`127.0.0.1:3306/app`）、**Redis**（`127.0.0.1:6379`，密码 `redis`）、**RocketMQ 5.3.2**（`127.0.0.1:9876`）和 **Nacos 3.3.1**（`127.0.0.1:8848`）均已健康运行。
2. **启动 `AuthServiceApplication`（`58086`）**：自动初始化用户、计划、角色、菜单与权限表及种子数据。
3. **启动 `FileServiceApplication`（`58085`）**：初始化 `file_object` 与 `domain_event_outbox` 表。
4. **启动 `DemoApplication`（`58082`）**：初始化 `annuity_*` 流程表与 `sys_config_item` / `sys_dict_item` 配置字典表，并连接 RocketMQ 监听文件事件。
5. **启动 `GatewayApplication`（`58080`）**：待上面三个服务注册到 Nacos 后启动网关。
6. **启动前端 `demo-frontend`（`5173`）**：
   ```bash
   cd demo-frontend
   npm install
   npm run dev
   ```
   浏览器访问 `http://localhost:5173`。

---

## 三、 页面操作与联调验证步骤
1. **三渠道登录与切菜单**：
   * 在「1. 三渠道登录与计划切换」点击 **登录互联网渠道（`op1`）**，切换 `单受托测试计划` vs `3+1测试计划`，观察左侧“当前可见业务菜单”实时切换。
   * 也可切换测试 **网点柜员 `br1` + 经办人 `op1` 二次登录**（自动踢掉互联网会话）。
2. **创建批次并上传表单**：
   * 切到「2. 年金业务办理工作台」，点击 **+ 创建批次**。
   * 选择 `file-service/samples/` 下的素材文件上传：
     * `示例表单.xlsx`：标准单计划表单
     * `示例表单_多产品拆分.xlsx`：多维度拆分示例
     * `示例表单_含校验错误.xlsx`：触发友好中文错误提示并生成错误明细 Excel
   * 上传后 2 秒点击 **刷新批次与拆单**，即可看到拆出的 `ApplyOrder`。
3. **统一推进、材料上传与审计查看**：
   * 依次点击 **推进下一步（NEXT）** -> 确认提示规则 -> 上传证明材料（支持 `.pdf` / `.png` / `.zip`）-> **回退上一步**（验证回退）-> 再推进提交审批与外部受理 -> 点击 **下载受理回执 PDF**。
   * 右侧 **历史操作审计** 会实时展示 `domain_event_outbox` 中的每一步领域事件明细。
