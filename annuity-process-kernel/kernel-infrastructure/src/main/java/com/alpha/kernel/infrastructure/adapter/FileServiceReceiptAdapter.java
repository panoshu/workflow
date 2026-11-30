package com.alpha.kernel.infrastructure.adapter;

import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 受理回执生成防腐层适配器：将领域回执请求转换为 file-service 模板生成协议。
 */
@Component
public class FileServiceReceiptAdapter implements KernelPorts.ReceiptDocumentPort {

  private final FileServiceClient fileServiceClient;

  public FileServiceReceiptAdapter(FileServiceClient fileServiceClient) {
    this.fileServiceClient = fileServiceClient;
  }

  @Override
  public String generateAcceptanceReceipt(
      ApplyOrder order, String acceptanceNo, String templateCode, String operatorId) {
    return fileServiceClient
        .generateFromTemplate(
            new FileDtos.FileGenerateRequest(
                order.bizType(),
                Map.of("planCode", order.planCode()),
                templateCode,
                "PDF",
                "受理回执_" + acceptanceNo + ".pdf",
                operatorId,
                Map.of(
                    "planCode", order.planCode(),
                    "customerName", order.customerCode(),
                    "acceptanceNo", acceptanceNo),
                List.of()))
        .data()
        .fileId();
  }
}
