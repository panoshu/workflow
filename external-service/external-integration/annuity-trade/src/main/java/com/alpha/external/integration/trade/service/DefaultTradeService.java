package com.alpha.external.integration.trade.service;

import com.alpha.core.exception.SystemException;
import com.alpha.external.integration.trade.api.TradeRequest;
import com.alpha.external.integration.trade.api.TradeService;
import com.alpha.external.integration.trade.client.TradeApiClient;
import com.alpha.external.integration.trade.config.ExternalTradeProperties;
import com.alpha.external.integration.trade.error.TradeErrorCode;
import com.alpha.external.integration.trade.protocol.TradeRequestHead;
import com.alpha.external.integration.trade.protocol.TradeRootRequest;
import com.alpha.external.integration.trade.protocol.TradeRootResponse;
import com.alpha.external.integration.trade.registry.TradeCodeRegistry;
import com.alpha.external.integration.trade.registry.TradeDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Objects;

/**
 * 统一外部交易调用服务实现。
 *
 * <p>负责：
 * <ul>
 *     <li>根据请求 DTO 获取交易定义</li>
 *     <li>组装外部交易请求报文</li>
 *     <li>调用外部交易系统</li>
 *     <li>将外部响应转换为对应的响应 DTO</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class DefaultTradeService implements TradeService {

  private final static int MAX_LOG_LENGTH = 1024;

  private final TradeApiClient tradeApiClient;
  private final TradeCodeRegistry tradeCodeRegistry;
  private final ExternalTradeProperties tradeProperties;
  private final ObjectMapper objectMapper;

  private static String truncateForLog(ObjectMapper mapper, JsonNode node) {
    if (node == null || node.isNull()) {
      return "null";
    }
    StringBuilder sb = new StringBuilder(Math.min(DefaultTradeService.MAX_LOG_LENGTH + 32, 256));
    try {
      mapper.writeValue(new BoundedWriter(sb, DefaultTradeService.MAX_LOG_LENGTH), node);
    } catch (IOException e) {
      // Jackson 会把 Writer 抛出的 LimitReachedException 包装在 IOException.getCause() 中
      if (e.getCause() instanceof LimitReachedException) {
        sb.append("...(truncated)");
      } else {
        return "<unserializable JsonNode: " + e.getMessage() + ">";
      }
    } catch (LimitReachedException ignored) {
      sb.append("...(truncated)");
    }
    return sb.toString();
  }

  @Override
  public <R> TradeRootResponse<R> execute(TradeRequest<R> request) {
    // 1. 参数校验
    Objects.requireNonNull(request, "Trade request must not be null");

    // 2. 根据请求 DTO 类型获取交易定义（统一收口异常体系）
    final TradeDefinition definition;
    try {
      definition = tradeCodeRegistry.getByRequestType(request.getClass());
    } catch (IllegalArgumentException ex) {
      throw new SystemException(TradeErrorCode.UNSUPPORTED_REQUEST, ex)
          .withLogDetail("requestType: " + request.getClass().getName());
    }

    // 3. 组装外部交易请求报文
    TradeRequestHead head = TradeRequestHead.of(
        definition.code(),
        tradeProperties.defaultReserved(),
        tradeProperties.toDefaultTradeSource()
    );
    TradeRootRequest<TradeRequest<R>> rootRequest = TradeRootRequest.assemble(head, request);

    // 4. 调用外部交易系统
    final JsonNode response;
    try {
      response = tradeApiClient.execute(rootRequest);
    } catch (RuntimeException ex) {
      throw new SystemException(TradeErrorCode.REMOTE_CALL_FAILED, ex)
          .withLogDetail("TradeEndpoint: " + definition.code())
          .withContext("causeType", ex.getClass().getSimpleName());
    }

    if (response == null || response.isNull()) {
      throw new SystemException(TradeErrorCode.EMPTY_RESPONSE)
          .withLogDetail("TradeEndpoint: " + definition.code());
    }

    // 5. 将 JSON 响应转换为对应的泛型响应对象
    try {
      return objectMapper
          .readerFor(definition.responseJavaType())
          .readValue(response);
    } catch (IOException | RuntimeException ex) {
      throw new SystemException(TradeErrorCode.INVALID_RESPONSE, ex)
          .withLogDetail("TradeEndpoint: " + definition.code())
          .withContext("causeType", ex.getClass().getSimpleName())
          .withContext("rawResponse", truncateForLog(objectMapper, response));
    }
  }

  private static final class BoundedWriter extends java.io.Writer {
    private final StringBuilder target;
    private final int maxLength;

    BoundedWriter(StringBuilder target, int maxLength) {
      this.target = target;
      this.maxLength = maxLength;
    }

    @Override
    public void write(@NotNull char[] cbuf, int off, int len) {
      int remaining = maxLength - target.length();
      if (remaining <= 0) {
        throw LimitReachedException.INSTANCE;
      }
      if (len > remaining) {
        target.append(cbuf, off, remaining);
        throw LimitReachedException.INSTANCE;
      }
      target.append(cbuf, off, len);
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
    }
  }

  private static final class LimitReachedException extends RuntimeException {
    static final LimitReachedException INSTANCE = new LimitReachedException();

    private LimitReachedException() {
      super(null, null, false, false); // 关闭堆栈采集，零开销控制流异常
    }
  }
}
