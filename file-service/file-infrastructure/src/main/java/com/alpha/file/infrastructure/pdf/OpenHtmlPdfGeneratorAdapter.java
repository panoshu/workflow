package com.alpha.file.infrastructure.pdf;

import com.alpha.file.domain.port.PdfGeneratorPort;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.stereotype.Component;

import java.io.OutputStream;
import java.util.Map;

@Component
public class OpenHtmlPdfGeneratorAdapter implements PdfGeneratorPort {

  @Override
  public void generate(String templateCode, Map<String, Object> dataModel, OutputStream outputStream) {
    try {
      String planCode = String.valueOf(dataModel.getOrDefault("planCode", ""));
      String customerName = String.valueOf(dataModel.getOrDefault("customerName", ""));
      String html = "<html><body style='font-family:sans-serif;'>"
          + "<h1>Form Report: " + escapeXml(templateCode) + "</h1>"
          + "<p>Plan Code: " + escapeXml(planCode) + "</p>"
          + "<p>Customer: " + escapeXml(customerName) + "</p>"
          + "</body></html>";
      PdfRendererBuilder builder = new PdfRendererBuilder();
      builder.withHtmlContent(html, null);
      builder.toStream(outputStream);
      builder.run();
    } catch (Exception ex) {
      throw new RuntimeException("PDF 生成失败: template=" + templateCode, ex);
    }
  }

  private String escapeXml(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
