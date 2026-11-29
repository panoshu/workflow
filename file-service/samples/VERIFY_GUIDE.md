# File Service & Demo App 端到端联调指南

## 前置条件
1. 已启动本地 Docker 容器：MySQL 8.4 (`127.0.0.1:3306/app`)、Redis (`127.0.0.1:6379`)、RocketMQ 5.3.2 (`127.0.0.1:9876`)。
2. 分别启动 `FileServiceApplication`（默认端口 `8085`）与 `DemoApplication`（默认端口 `8082`）。
3. 以下命令均在 `file-service/samples/` 目录下执行（确保当前目录存在 `示例表单.xlsx`）。

---

## 第一步：通过 demo-app 申请表单上传 Token
```bash
curl -s -X POST "http://127.0.0.1:8082/api/v1/demo/files/upload-tokens?bizType=ANNUITY_ENROLL&customerCode=000234&usage=FORM&userId=u-1"   -H "X-Business-Id: BIZ-FILE-001"
```
从返回 JSON 的 `data.token` 中复制值，记为 `UPLOAD_TOKEN`。

## 第二步：前端直传 `示例表单.xlsx` 到 file-service
```bash
curl -s -X POST "http://127.0.0.1:8085/public/v1/files/upload?token=替换为UPLOAD_TOKEN"   -H "X-Business-Id: BIZ-FILE-001"   -F "file=@./示例表单.xlsx;type=application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
```
* 返回中的 `data.fileId` 是**原始 Excel 文件 ID**（用于下载原文件，**不是**下一步的 `parsedDataFileId`）。
* 此时观察 `file-service` 控制台日志，会打印：
  `表单流式解析完成并发布事件: sourceFileId=..., parsedDataFileId=..., totalRows=3, errorCount=0`
* 同时 `demo-app` 控制台会通过 RocketMQ 消费到两条领域事件日志：
  `【文件上传事件消费】...` 与 `【表单解析事件消费】...`（其中包含 `parsedDataFileId`）。

## 第三步：通过 demo-app 流式拉取解析后的 NDJSON 数据
> 注意：路径中的 ID 必须是上一步日志或 `file.form.parsed.v1` 事件里的 **`parsedDataFileId`**，不能传原始 Excel 的 `fileId`（否则读取到的是 `PK` 开头的 xlsx 二进制流）。
```bash
curl -s -X GET "http://127.0.0.1:8082/api/v1/demo/files/parsed/替换为PARSED_DATA_FILE_ID/rows"   -H "X-Business-Id: BIZ-FILE-001"
```

## 第四步：通过 demo-app 调用 file-service 填充标准表单模板（生成 Excel）
```bash
curl -s -X POST "http://127.0.0.1:8082/api/v1/demo/files/generate-standard"   -H "Content-Type: application/json"   -H "X-Business-Id: BIZ-FILE-001"   -d '{
    "bizType": "ANNUITY_ENROLL",
    "bizContext": {"customerCode": "000234"},
    "templateCode": "enterprise-annuity-enroll-template",
    "targetFormat": "EXCEL",
    "outputFilename": "标准回执表单.xlsx",
    "createdBy": "demo-user",
    "headerData": {
      "planCode": "0200010001",
      "planName": "企业计划A",
      "customerCode": "000234",
      "customerName": "客户A",
      "preparer": "张三",
      "reviewer": "李四"
    },
    "detailRows": [
      {
        "seqNo": 1,
        "name": "张内Aa01",
        "idType": "身份证",
        "idNo": "999000198608060000",
        "gender": "男",
        "birthDate": "1986-08-06",
        "lastYearSalary": 201234.01,
        "workStartDate": "2020/01/01",
        "companyJoinDate": "2024/01/01",
        "mobile": "19109055001",
        "email": "15109055@qq.com"
      }
    ]
  }'
```
从返回 JSON 的 `data.fileId` 中复制生成的标准文件 ID，记为 `GENERATED_FILE_ID`。

## 第五步：申请下载 Token
```bash
curl -s -X POST "http://127.0.0.1:8082/api/v1/demo/files/替换为GENERATED_FILE_ID/download-tokens?userId=demo-user"   -H "X-Business-Id: BIZ-FILE-001"
```
复制返回 JSON 的 `data.token`，记为 `DOWNLOAD_TOKEN`。

## 第六步：前端直连 file-service 流式下载生成后的 Excel
```bash
curl -L -o "标准回执表单.xlsx" "http://127.0.0.1:8085/public/v1/files/download?token=替换为DOWNLOAD_TOKEN"
```
