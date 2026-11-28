package com.alpha.external.infrastructure.decoder;

import com.alpha.core.exception.SystemException;
import com.alpha.external.infrastructure.error.ExternalCallError;
import com.github.lianjiatech.retrofit.spring.boot.core.ErrorDecoder;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Request;
import okhttp3.Response;
import retrofit2.Invocation;

import java.io.IOException;

/**
 * 外部交易接口错误解码器：HTTP 错误与 IO 异常统一翻译为项目异常体系。
 *
 * <p>方法名与主机信息直接在此补充（原先由独立的全局拦截器负责），
 * 避免为一段日志上下文多注册一个 Bean 和一层调用。</p>
 */
@Slf4j
public class TradeErrorDecoder implements ErrorDecoder {

  private static final int NOT_FOUND = 404;

  @Override
  public RuntimeException invalidRespDecode(Request request, Response response) {
    return response.isSuccessful() ? null : decodeFailure(request, response);
  }

  @Override
  public RuntimeException ioExceptionDecode(Request request, IOException cause) {
    return new SystemException(ExternalCallError.CONNECTION_FAILED, cause)
        .withLogDetail("Network IO Error [%s %s]: %s"
            .formatted(methodDescription(request), request.url().host(), cause.getMessage()));
  }

  @Override
  public RuntimeException exceptionDecode(Request request, Exception cause) {
    return new SystemException(ExternalCallError.UNKNOWN_ERROR, cause)
        .withLogDetail("Host: %s, method: %s"
            .formatted(request.url().host(), methodDescription(request)));
  }

  private RuntimeException decodeFailure(Request request, Response response) {
    String serviceName = request.url().host();
    int code = response.code();

    if (code == NOT_FOUND) {
      return new SystemException(ExternalCallError.HTTP_STATUS_ERROR)
          .withLogDetail("Service [%s] 404 Not Found: %s"
              .formatted(serviceName, request.url().encodedPath()));
    }

    return new SystemException(ExternalCallError.REMOTE_SERVICE_ERROR)
        .withLogDetail("Service [%s] responded %s. Body: %s"
            .formatted(serviceName, code, readBody(response)));
  }

  private String methodDescription(Request request) {
    Invocation invocation = request.tag(Invocation.class);
    return invocation != null
        ? "%s.%s".formatted(
        invocation.method().getDeclaringClass().getSimpleName(), invocation.method().getName())
        : request.url().encodedPath();
  }

  private String readBody(Response response) {
    try {
      return response.body() != null ? response.body().string() : "";
    } catch (Exception e) {
      log.warn("TradeErrorDecoder 读取响应体失败", e);
      return "无法读取响应体";
    }
  }
}
