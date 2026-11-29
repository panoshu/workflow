package com.alpha.core.observability.starter.aop;

import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.core.types.Identifier;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.Order;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.lang.reflect.Method;
import java.util.Objects;

/**
 * {@link WithBusinessId} 声明式切面，支持入参提取与返回值（#result）捕获。
 */
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
@RequiredArgsConstructor
public class BusinessIdAspect {

  private static final String RESULT_VAR = "result";

  private final BusinessIdContext businessIdContext;
  private final ExpressionParser parser = new SpelExpressionParser();
  private final ParameterNameDiscoverer nameDiscoverer = new DefaultParameterNameDiscoverer();

  @Around("@annotation(withBusinessId)")
  public Object around(ProceedingJoinPoint pjp, WithBusinessId withBusinessId) throws Throwable {
    String expr = withBusinessId.value();
    boolean usesResult = expr.contains("#" + RESULT_VAR);

    if (usesResult) {
      if (withBusinessId.mode() != WithBusinessId.ScopeMode.REQUEST) {
        throw new IllegalStateException(
            "@WithBusinessId 使用 #result 提取返回值时，必须指定 mode = ScopeMode.REQUEST");
      }
      Object result = pjp.proceed();
      String id = evaluateId(pjp, expr, result);
      if (id == null && withBusinessId.ignoreNull()) {
        return result;
      }
      businessIdContext.bindToRequest(id);
      return result;
    }

    String id = evaluateId(pjp, expr, null);
    if (id == null && withBusinessId.ignoreNull()) {
      return pjp.proceed();
    }

    if (withBusinessId.mode() == WithBusinessId.ScopeMode.REQUEST) {
      businessIdContext.bindToRequest(id);
      return pjp.proceed();
    }

    try (BusinessIdContext.Scope ignored = businessIdContext.openScope(id)) {
      return pjp.proceed();
    }
  }

  private String evaluateId(ProceedingJoinPoint pjp, String expression, Object result) {
    Method method = ((MethodSignature) pjp.getSignature()).getMethod();
    MethodBasedEvaluationContext context =
        new MethodBasedEvaluationContext(pjp.getTarget(), method, pjp.getArgs(), nameDiscoverer);
    if (result != null) {
      context.setVariable(RESULT_VAR, result);
    }
    Object raw = parser.parseExpression(expression).getValue(context);
    if (raw == null) {
      return null;
    }
    if (raw instanceof Identifier<?> identifier) {
      Object val = identifier.value();
      return val != null ? val.toString() : null;
    }
    return Objects.toString(raw, null);
  }
}
