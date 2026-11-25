package com.alpha.core.web;

import com.alpha.core.exception.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.*;
import org.springframework.lang.Nullable;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.util.DisconnectedClientHelper;
import org.springframework.web.util.WebUtils;

import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 全局异常处理器
 * <p>
 * 设计要点：
 * <ol>
 *   <li>继承 {@link ResponseEntityExceptionHandler}：Spring MVC 自身抛出的标准异常
 *       （400/404/405/406/415/413/503 等）全部由父类路由，这里只统一把响应体改写为 {@link ApiResult}，
 *       不再需要逐个手写，也不会漏掉。</li>
 *   <li>业务 / 领域异常：HTTP 200 + 业务码（沿用原有约定）。</li>
 *   <li>系统异常 / 兜底：HTTP 500，error 日志带堆栈，响应不泄露内部信息。</li>
 *   <li>认证 / 授权异常：HTTP 401 / 403，便于网关、前端拦截器、监控按状态码判断。</li>
 *   <li>日志分级：预期内异常（业务、校验、404）warn 且不打堆栈；仅真正的系统错误打堆栈。</li>
 * </ol>
 * 多个 {@code @RestControllerAdvice} 并存时，可按需在类上加 {@code @Order}。
 *
 * @author <a href="mailto: panoshu@gmail.com">panoshu</a>
 * @since 2025/12/16 21:19
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final String VALIDATION_FALLBACK_MESSAGE = "参数校验失败";

  // ======================================================================
  // 一、业务层异常（HTTP 200 + 业务码）
  // ======================================================================

  @ExceptionHandler({DomainException.class, BusinessException.class})
  public ApiResult<Void> handleBizException(BaseException e, HttpServletRequest request) {
    var event = log.atWarn()
        .setMessage("业务异常 | URI: [{}] | {}")
        .addArgument(request.getRequestURI())
        .addArgument(e.logMessage())
        .addKeyValue("errorCode", e.code());
    e.getLogContext().forEach(event::addKeyValue); // 结构化日志（JSON layout / ELK）可按字段检索
    if (e.getCause() != null) {
      event.setCause(e); // 带 cause 说明背后有非预期原因，保留堆栈
    }
    event.log();
    return ApiResult.failure(e.errorDefinition(), e.displayMessage());
  }

  // ======================================================================
  // 二、系统异常（HTTP 500）
  // ======================================================================

  @ExceptionHandler(SystemException.class)
  @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
  public ApiResult<Void> handleSystemException(SystemException e, HttpServletRequest request) {
    log.error("系统异常 | URI: [{}] | {}", request.getRequestURI(), e.logMessage(), e);
    return ApiResult.failure(e.errorDefinition(), e.displayMessage());
  }

  // ======================================================================
  // 二、参数校验
  //   MethodArgumentNotValidException / HandlerMethodValidationException 由父类路由到
  //   handleExceptionInternal，这里只需补上父类不处理的两类，并走同一条出口。
  // ======================================================================

  @ExceptionHandler({BindException.class, ConstraintViolationException.class})
  public ResponseEntity<Object> handleValidationException(Exception e, WebRequest request) {
    return handleExceptionInternal(e, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
  }

  // ======================================================================
  // 三、Spring MVC 标准异常 + 校验异常的统一出口
  // ======================================================================

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      @NonNull Exception ex, @Nullable Object body, @NonNull HttpHeaders headers,
      @NonNull HttpStatusCode status, @NonNull WebRequest request) {

    ErrorDefinition error = errorFor(ex, status);
    String validation = validationMessage(ex, status);
    String message = validation != null ? validation : messageFor(status, error);

    if (status.is5xxServerError()) {
      log.error("请求处理异常 [{}] | URI: [{}]", status.value(), uriOf(request), ex);
    } else {
      // 4xx 是客户端问题（含爬虫探测 404）：warn、不打堆栈；堆栈放 debug
      log.warn("请求异常 [{}] | URI: [{}] | {} | {}", status.value(), uriOf(request),
          ex.getClass().getSimpleName(), validation != null ? validation : ex.getMessage());
      log.debug("请求异常详情", ex);
    }

    // 与父类行为保持一致：500 时把异常暴露给容器的错误页机制
    if (status.value() == HttpStatus.INTERNAL_SERVER_ERROR.value()) {
      request.setAttribute(WebUtils.ERROR_EXCEPTION_ATTRIBUTE, ex, WebRequest.SCOPE_REQUEST);
    }
    return respond(status, headers, error, message);
  }

  // ======================================================================
  // 四、兜底
  // ======================================================================

  @ExceptionHandler(Exception.class)
  public ResponseEntity<Object> handleUnknownException(
      Exception e, HttpServletRequest request, HttpServletResponse response) {

    // [防线1] 客户端已断开：没人接收响应，不是服务端错误，debug 即可
    if (DisconnectedClientHelper.isClientDisconnectedException(e)) {
      log.debug("Client disconnected: {} {}", request.getMethod(), request.getRequestURI());
      return null;
    }

    // [防线2] 响应已提交：无法再写 JSON，只记录
    if (response.isCommitted()) {
      log.warn("Response already committed, skip writing error body | URI: [{}]", request.getRequestURI(), e);
      return null;
    }

    // [防线3] 真正的未知异常
    log.error("Unexpected error | URI: [{}]", request.getRequestURI(), e);
    return respond(HttpStatus.INTERNAL_SERVER_ERROR, null, WebError.UNKNOWN_ERROR, null);
  }

  // ======================================================================
  // 内部工具方法
  // ======================================================================

  /**
   * 唯一的响应出口：显式 JSON（避免 406 场景再次写出失败）、保留父类给的响应头（如 405 的 Allow）、
   * 自动填充 traceId（MDC 中没有则省略）。message 为 null 时使用错误定义的标准话术。
   */
  private ResponseEntity<Object> respond(
      HttpStatusCode status, @Nullable HttpHeaders headers, ErrorDefinition error, @Nullable String message) {

    HttpHeaders responseHeaders = new HttpHeaders();
    if (headers != null) {
      responseHeaders.putAll(headers);
    }
    responseHeaders.setContentType(MediaType.APPLICATION_JSON);

    ApiResult<Void> body = ApiResult.failure(error, message);
    return new ResponseEntity<>(body, responseHeaders, status);
  }

  /**
   * 异常 / HTTP 状态码 -> 错误定义。需要更细的错误码时，在 WebError 中新增常量再补分支。
   */
  private ErrorDefinition errorFor(Exception ex, HttpStatusCode status) {
    if (ex instanceof AsyncRequestTimeoutException) {
      return WebError.TIMEOUT_ERROR;
    }
    return switch (status.value()) {
      case 400 -> WebError.BAD_REQUEST;
      case 401 -> WebError.UNAUTHORIZED;
      case 403 -> WebError.FORBIDDEN;
      case 404 -> WebError.NOT_FOUND;
      case 405 -> WebError.METHOD_NOT_ALLOWED;
      case 408, 504 -> WebError.TIMEOUT_ERROR;
      case 429 -> WebError.TOO_MANY_REQUESTS;
      case 503 -> WebError.SERVICE_DEGRADATION;
      default -> status.is5xxServerError() ? WebError.INTERNAL_SERVER_ERROR : WebError.BAD_REQUEST;
    };
  }

  /**
   * 对外话术：默认取错误定义的标准话术，个别状态码细化。
   * 建议后续把 406 / 413 / 415 也沉淀为 WebError 常量，这里就可以删掉。
   */
  private String messageFor(HttpStatusCode status, ErrorDefinition error) {
    return switch (status.value()) {
      case 406 -> "不支持的响应格式";
      case 413 -> "上传内容过大";
      case 415 -> "不支持的请求内容类型";
      default -> error.message();
    };
  }

  /**
   * 提取校验类异常的明细（合并全部错误并去重，避免用户"改一个、再报一个"）。
   * 非校验异常、或状态码是 5xx（如返回值校验失败，属服务端问题）时返回 null。
   * 若产品只想提示一条，把 joining 换成 findFirst 即可。
   */
  @Nullable
  private String validationMessage(Exception ex, HttpStatusCode status) {
    if (!status.is4xxClientError()) {
      return null;
    }

    Stream<String> parts;
    switch (ex) {
      case BindException e ->  // 含 MethodArgumentNotValidException
          parts = e.getBindingResult().getAllErrors().stream().map(this::formatError);
      case HandlerMethodValidationException e -> parts = e.getAllErrors().stream().map(this::formatError);
      case ConstraintViolationException e -> parts = e.getConstraintViolations().stream().map(v -> {
        String path = v.getPropertyPath().toString();
        return path.substring(path.lastIndexOf('.') + 1) + " " + v.getMessage();
      });
      case null, default -> {
        return null;
      }
    }

    String joined = parts.filter(Objects::nonNull).distinct().collect(Collectors.joining("; "));
    return joined.isEmpty() ? VALIDATION_FALLBACK_MESSAGE : joined;
  }

  @Nullable
  private String formatError(MessageSourceResolvable error) {
    String text = error.getDefaultMessage();
    if (text == null) {
      return null;
    }
    return error instanceof FieldError fe ? fe.getField() + " " + text : text;
  }

  private String uriOf(WebRequest request) {
    return request instanceof ServletWebRequest swr ? swr.getRequest().getRequestURI() : "unknown";
  }
}
