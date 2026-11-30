package com.alpha.core.observability.api;

import com.alpha.core.types.Identifier;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 业务 ID 上下文管理接口。
 *
 * <p>设计原则：
 * <ul>
 *   <li>应用层优先使用强类型 {@link Identifier} 重载方法（如 {@code ApplyId}、{@code BatchId}），避免原始字符串透传。</li>
 *   <li>底层边界与基础设施适配器（HTTP 拦截器、Outbox Relay、MQ 消费者）直接使用 {@code String} 契约。</li>
 * </ul>
 */
public interface BusinessIdContext {

  /**
   * 将业务 ID 绑定到当前 HTTP 请求的整个剩余生命周期（随请求结束自动释放）。
   * 适用于单笔请求流程中动态生成主业务 ID 的场景，避免业务代码嵌套 Lambda。
   *
   * @throws IllegalStateException 若当前不在 Web 请求线程中（如定时任务、MQ 消费线程），
   *                               请改用 {@link #callWith} 或 {@link #runWith} 显式控制作用域。
   */
  default <ID extends Identifier<String>> void bindToRequest(ID businessId) {
    Objects.requireNonNull(businessId, "businessId 不能为 null");
    bindToRequest(businessId.value());
  }

  void bindToRequest(String businessId);

  // ==================== 1. 强类型 Identifier<String> 契约（应用层推荐） ====================

  /**
   * 在指定强类型业务标识（如 {@code ApplyId}、{@code BatchId}）作用域下执行有返回值的业务操作。
   */
  default <ID extends Identifier<String>, T> T callWith(ID businessId, Supplier<T> action) {
    Objects.requireNonNull(businessId, "businessId 不能为 null");
    return callWith(businessId.value(), action);
  }

  /**
   * 在指定强类型业务标识作用域下执行无返回值的业务操作。
   */
  default <ID extends Identifier<String>> void runWith(ID businessId, Runnable action) {
    Objects.requireNonNull(businessId, "businessId 不能为 null");
    runWith(businessId.value(), action);
  }

  /**
   * 获取当前执行上下文绑定的业务 ID，并映射为指定的强类型 {@link Identifier}（如 {@code businessIdContext.currentAs(ApplyId::new)}）。
   */
  default <ID extends Identifier<String>> Optional<ID> currentAs(Function<String, ID> mapper) {
    Objects.requireNonNull(mapper, "mapper 不能为 null");
    return current().map(mapper);
  }

  // ==================== 2. 原始 String 契约（基础设施边界与兼容重载） ====================

  /**
   * 在指定 businessId 作用域下执行有返回值的业务操作，退出（含异常）时自动恢复外层上下文。
   */
  <T> T callWith(String businessId, Supplier<T> action);

  /**
   * 在指定 businessId 作用域下执行无返回值的业务操作。
   */
  default void runWith(String businessId, Runnable action) {
    Objects.requireNonNull(action, "action 不能为 null");
    callWith(
        businessId,
        () -> {
          action.run();
          return null;
        });
  }

  /**
   * 获取当前执行上下文绑定的 businessId。
   */
  Optional<String> current();

  /**
   * 打开需要跨越框架回调生命周期的作用域（仅限 HTTP 拦截器、MQ 消费者等基础设施适配器使用）。
   *
   * <p>调用方必须确保在打开该 Scope 的同一线程上调用 {@link Scope#close()}。
   */
  Scope openScope(String businessId);

  @FunctionalInterface
  interface Scope extends AutoCloseable {
    @Override
    void close();
  }
}
