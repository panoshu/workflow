package com.alpha.external.infrastructure.decoder;

import com.alpha.core.exception.SystemException;
import com.alpha.external.infrastructure.error.ExternalCallError;
import com.github.lianjiatech.retrofit.spring.boot.core.ErrorDecoder;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeoutException;

/**
 * Retrofit HTTP 层通用错误解码器。
 * 不解析具体外部系统的业务报文；HTTP 200 内的业务失败由对应 Integration 处理。
 */
public class ExternalCallErrorDecoder implements ErrorDecoder {

  @Override
  public RuntimeException invalidRespDecode(Request request, Response response) {
    if (!response.isSuccessful()) {
      return new SystemException(ExternalCallError.HTTP_STATUS_ERROR)
          .withLogDetail("httpStatus=%d, method=%s".formatted(response.code(), request.method()));
    }
    return null;
  }

  @Override
  public RuntimeException ioExceptionDecode(Request request, IOException cause) {
    ExternalCallError error = classify(cause);
    return new SystemException(error)
        .withLogDetail("method=%s, cause=%s".formatted(request.method(), cause.getClass().getSimpleName()));
  }

  @Override
  public RuntimeException exceptionDecode(Request request, Exception cause) {
    return new SystemException(ExternalCallError.REQUEST_FAILED)
        .withLogDetail("method=%s, cause=%s".formatted(request.method(), cause.getClass().getSimpleName()));
  }

  private ExternalCallError classify(Throwable cause) {
    for (Throwable current = cause; current != null; current = current.getCause()) {
      if (current instanceof SocketTimeoutException || current instanceof TimeoutException) {
        return ExternalCallError.TIMEOUT;
      }
      if (current instanceof ConnectException || current instanceof UnknownHostException) {
        return ExternalCallError.CONNECTION_FAILED;
      }
    }
    return ExternalCallError.REQUEST_FAILED;
  }
}
