package com.alpha.kernel.application.port;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 通用文件传输与流式读取端口（隔离底层 file-service 协议与 HTTP/RestClient 细节）。
 */
public interface FileTransferPort {

  TransferCredential issueFormUploadToken(
      String batchId, String bizType, String customerCode, String userId);

  TransferCredential issueMaterialUploadToken(
      String applyId, String bizType, String userId, int maxCount);

  TransferCredential issueDownloadToken(String fileId, String userId);

  List<Map<String, Object>> readParsedRecords(String parsedDataFileId);

  /**
   * 适用于大批量明细的流式逐行消费（边拉取边处理，防止大文件 OOM）。
   */
  long consumeParsedRecords(String parsedDataFileId, Consumer<Map<String, Object>> rowConsumer);

  record TransferCredential(
      String token, String transferUrl, String fileId, long expireAtEpochSeconds) {
  }
}
