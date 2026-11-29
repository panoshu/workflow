# File Service & Demo App 全链路联调指南（curl 版）

## 0. 启动与端口说明
* 确保本地 Docker 已启动：MySQL 8.4 (`127.0.0.1:3306/app`)、Redis (`127.0.0.1:6379`)、RocketMQ 5.3.2 (`127.0.0.1:9876`)。
* 启动 `FileServiceApplication`（端口 `58085`）和 `DemoApplication`（端口 `58082`）。
* 在 `file-service/samples/` 目录下执行以下 `curl` 命令。

---

## 场景 A：上传 -> 自动解析拆分（多产品）-> RocketMQ 自动联动创建多笔申请单并生成标准表单

### 1. 申请上传 Token（携带 `X-Business-Id`）
```bash
curl -i -X POST "http://127.0.0.1:58082/api/v1/demo/files/upload-tokens?bizType=ANNUITY_ENROLL&customerCode=000234&usage=FORM&userId=u-1" \
  -H "X-Business-Id: BIZ-SPLIT-001"
```
* 响应头会原样回写 `X-Business-Id: BIZ-SPLIT-001`，日志打印 `[biz:BIZ-SPLIT-001]`。
* 复制返回体 `data.token` 为 `UPLOAD_TOKEN`。

### 2. 直传多产品表单 `示例表单_多产品拆分.xlsx` 到 `file-service`
```bash
curl -i -X POST "http://127.0.0.1:58085/public/v1/files/upload?token=替换为UPLOAD_TOKEN" \
  -H "X-Business-Id: BIZ-SPLIT-001" \
  -F "file=@./示例表单_多产品拆分.xlsx;type=application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
```
* **无需手动调用其他接口**，观察控制台日志即可看到完整自动化链路：
  1. `file-service` 日志：上传落库 + 按 `CPBH` 拆分为 `PROD-A`、`PROD-B`、`PROD-C` 三份 NDJSON + 发布 `file.uploaded.v1` 与 `file.form.parsed.v1`。
  2. `demo-app` 日志：RocketMQ 虚拟线程消费 `file.form.parsed.v1` -> 自动按 3 个拆分维度创建 3 个 `ApplyAggregate` -> 拉取各拆分数据 -> 自动回填生成 3 份标准回执 Excel（日志中会打印每个 `generatedFileId`）。

### 3. 按日志中的 `generatedFileId` 下载生成后的标准表单
```bash
# 3.1 申请下载 Token
curl -s -X POST "http://127.0.0.1:58082/api/v1/demo/files/替换为GENERATED_FILE_ID/download-tokens?userId=u-1" \
  -H "X-Business-Id: BIZ-SPLIT-001"

# 3.2 直连下载
curl -L -o "标准回执表单.xlsx" "http://127.0.0.1:58085/public/v1/files/download?token=替换为DOWNLOAD_TOKEN"
```

---

## 场景 B：上传含错误表单 -> 自动生成带“校验错误原因”列的错误 Excel 并下载

### 1. 重新申请表单上传 Token 并上传 `示例表单_含校验错误.xlsx`
```bash
curl -s -X POST "http://127.0.0.1:58082/api/v1/demo/files/upload-tokens?bizType=ANNUITY_ENROLL&customerCode=000234&usage=FORM&userId=u-1" \
  -H "X-Business-Id: BIZ-ERR-001"
```
```bash
curl -s -X POST "http://127.0.0.1:58085/public/v1/files/upload?token=替换为UPLOAD_TOKEN" \
  -H "X-Business-Id: BIZ-ERR-001" \
  -F "file=@./示例表单_含校验错误.xlsx;type=application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
```
* `demo-app` 消费到 `file.form.parsed.v1` 后会在日志打印 `WARN`：`请下载错误明细 Excel: errorReportFileId=xxx`。

### 2. 下载带错误标注的 Excel 文件
```bash
# 2.1 用 errorReportFileId 换取下载 Token
curl -s -X POST "http://127.0.0.1:58082/api/v1/demo/files/替换为ERROR_REPORT_FILE_ID/download-tokens?userId=u-1" \
  -H "X-Business-Id: BIZ-ERR-001"

# 2.2 下载错误明细 Excel（打开后最后一列即“校验错误原因”）
curl -L -o "校验错误明细.xlsx" "http://127.0.0.1:58085/public/v1/files/download?token=替换为DOWNLOAD_TOKEN"
```
