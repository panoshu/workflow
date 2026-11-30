package com.alpha.core.auth.starter;

import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.CheckPlanScope;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;

@Aspect
public class PlanScopeAspect {

  private final AuthContextAccessor authContext;
  private final ExpressionParser parser = new SpelExpressionParser();
  private final DefaultParameterNameDiscoverer nameDiscoverer = new DefaultParameterNameDiscoverer();

  public PlanScopeAspect(AuthContextAccessor authContext) {
    this.authContext = authContext;
  }

  @Before("@annotation(checkPlanScope)")
  public void verifyPlanScope(JoinPoint jp, CheckPlanScope checkPlanScope) {
    MethodSignature sig = (MethodSignature) jp.getSignature();
    StandardEvaluationContext ctx = new StandardEvaluationContext();
    String[] names = nameDiscoverer.getParameterNames(sig.getMethod());
    Object[] args = jp.getArgs();
    if (names != null) {
      for (int i = 0; i < names.length; i++) {
        ctx.setVariable(names[i], args[i]);
      }
    }
    String targetPlan = parser.parseExpression(checkPlanScope.value()).getValue(ctx, String.class);
    authContext.checkPlanScope(targetPlan);
  }
}
