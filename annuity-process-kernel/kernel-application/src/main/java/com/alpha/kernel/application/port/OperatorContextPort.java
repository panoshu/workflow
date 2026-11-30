package com.alpha.kernel.application.port;

/**
 * 当前操作人上下文端口：
 * 内核默认提供基于 HTTP Header (X-Operator-Id) 的兜底实现；
 * 业务服务可注册自定义 Bean 对接 Spring Security / JWT / 统一认证中心。
 */
@FunctionalInterface
public interface OperatorContextPort {

  String currentOperatorId();
}
