package com.alpha.core.event.starter.outbox;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.api.DomainEventHandler;
import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.BusinessIdValidator;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@SpringBootTest(
    classes = OutboxOrderingAndIdempotencyIntegrationTest.TestConfig.class,
    properties = {
        "spring.datasource.url=jdbc:h2:mem:event_e2e_db;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.schema-locations=classpath:schema/domain_event.sql",
        "alpha.domain-event.outbox.poll-interval-ms=60000", // 关闭干扰轮询，精确控制测试触发时机
        "alpha.domain-event.outbox.base-backoff-ms=10"
    })
@DisplayName("领域事件同 BusinessId 顺序发布、队头阻塞保序与幂等消费集成测试")
class OutboxOrderingAndIdempotencyIntegrationTest {

  @Autowired
  private BusinessIdContext businessIdContext;
  @Autowired
  private DomainEventPublisher domainEventPublisher;
  @Autowired
  private OutboxRelayScheduler relayScheduler;
  @Autowired
  private OutboxRepository outboxRepository;
  @Autowired
  private TransactionTemplate transactionTemplate;
  @Autowired
  private JdbcClient jdbcClient;
  @Autowired
  private RecordingOrderEventHandler eventHandler;

  @BeforeEach
  void cleanTables() {
    jdbcClient.sql("DELETE FROM domain_event_outbox").update();
    jdbcClient.sql("DELETE FROM domain_event_consumed").update();
    eventHandler.reset();
  }

  @Test
  @DisplayName("1. 业务事务回滚时，Outbox 事件必须随事务一同回滚，绝不发生幽灵投递")
  void shouldNotPersistOrDeliverEventsWhenTransactionRollsBack() {
    assertThatThrownBy(
        () ->
            businessIdContext.runWith(
                "BIZ-ROLLBACK-01",
                () ->
                    transactionTemplate.executeWithoutResult(
                        status -> {
                          OrderAggregate order = new OrderAggregate(new OrderId("ORD-RB"));
                          order.create();
                          order.pay();
                          domainEventPublisher.publishFrom(order);

                          throw new IllegalStateException("模拟后续数据库操作失败导致回滚");
                        })))
        .isInstanceOf(IllegalStateException.class);

    Integer count =
        jdbcClient
            .sql("SELECT COUNT(*) FROM domain_event_outbox")
            .query(Integer.class)
            .single();
    assertThat(count).isZero();
    assertThat(eventHandler.consumedRecords()).isEmpty();
  }

  @Test
  @DisplayName("2. 同一 BusinessId 连续产生多个事件，事务提交后自动按序投递并恢复消费者 BusinessId 上下文")
  void shouldDeliverEventsInStrictOrderWithRestoredBusinessIdContext() {
    businessIdContext.runWith(
        "BIZ-ORDER-888",
        () ->
            transactionTemplate.executeWithoutResult(
                status -> {
                  OrderAggregate order = new OrderAggregate(new OrderId("ORD-888"));
                  order.create(); // step 1
                  order.pay(); // step 2
                  order.ship(); // step 3
                  domainEventPublisher.publishFrom(order);
                }));

    // 等待 afterCommit 异步触发的投递完成
    await()
        .atMost(5, TimeUnit.SECONDS)
        .untilAsserted(
            () ->
                assertThat(eventHandler.consumedRecords())
                    .containsExactly(
                        "step=1|ctx=BIZ-ORDER-888|mdc=BIZ-ORDER-888",
                        "step=2|ctx=BIZ-ORDER-888|mdc=BIZ-ORDER-888",
                        "step=3|ctx=BIZ-ORDER-888|mdc=BIZ-ORDER-888"));
  }

  @Test
  @DisplayName("3. 队头阻塞保序：同 BusinessId 下第 1 条事件消费失败时，必须阻断第 2 条事件，待第 1 条重试成功后按 1->2 顺序执行")
  void shouldBlockSubsequentEventsOnSameBusinessIdUntilHeadEventSucceeds() throws Exception {
    // 预设第 1 步消费首次失败
    eventHandler.failOnStep1Once.set(true);

    businessIdContext.runWith(
        "BIZ-HOL-001",
        () ->
            transactionTemplate.executeWithoutResult(
                status -> {
                  OrderAggregate order = new OrderAggregate(new OrderId("ORD-HOL"));
                  order.create(); // step 1（首次将失败）
                  order.pay(); // step 2（必须被队头阻塞，绝不能先于 step 1 消费）
                  domainEventPublisher.publishFrom(order);
                }));

    // 等待首次投递调度结束（step 1 失败回滚，step 2 被阻断未执行）
    await()
        .atMost(5, TimeUnit.SECONDS)
        .untilAsserted(
            () -> {
              Integer retryCount =
                  jdbcClient
                      .sql(
                          "SELECT retry_count FROM domain_event_outbox WHERE business_id = 'BIZ-HOL-001' ORDER BY id ASC LIMIT 1")
                      .query(Integer.class)
                      .single();
              assertThat(retryCount).isEqualTo(1);
            });

    // 验证此时没有任何事件被成功消费（step 2 绝未越过 step 1 执行）
    assertThat(eventHandler.consumedRecords()).isEmpty();

    // 等待退避窗口（10ms）过去后手动触发下一轮补偿扫描，此时 step 1 恢复正常
    Thread.sleep(30);
    relayScheduler.relayPendingEvents();

    // 验证最终严格按 step=1 -> step=2 顺序完成消费
    assertThat(eventHandler.consumedRecords())
        .containsExactly(
            "step=1|ctx=BIZ-HOL-001|mdc=BIZ-HOL-001",
            "step=2|ctx=BIZ-HOL-001|mdc=BIZ-HOL-001");
  }

  @Test
  @DisplayName("4. 消费端幂等防重：即使同一条事件被重复投递，Handler 也只执行一次")
  void shouldDeduplicateRepeatedDelivery() {
    businessIdContext.runWith(
        "BIZ-IDEMP-01",
        () ->
            transactionTemplate.executeWithoutResult(
                status -> {
                  OrderAggregate order = new OrderAggregate(new OrderId("ORD-IDEMP"));
                  order.create();
                  domainEventPublisher.publishFrom(order);
                }));

    await()
        .atMost(5, TimeUnit.SECONDS)
        .untilAsserted(() -> assertThat(eventHandler.consumedRecords()).hasSize(1));

    // 模拟数据库状态被意外重置为 PENDING 导致重复投递
    jdbcClient.sql("UPDATE domain_event_outbox SET status = 'PENDING'").update();
    relayScheduler.relayPendingEvents();

    // 消费记录依然只有 1 条，业务副作用未被重复触发
    assertThat(eventHandler.consumedRecords()).hasSize(1);
  }

  // ==================== 测试领域模型与配置 ====================

  record OrderId(String value) implements Identifier<String> {
  }

  record OrderStepEvent(String orderId, int step, String action, Instant occurredAt)
      implements DomainEvent {
  }

  static class OrderAggregate extends AggregateRoot<OrderId> {
    OrderAggregate(OrderId id) {
      super(id);
    }

    void create() {
      registerEvent(new OrderStepEvent(id().value(), 1, "CREATED", Instant.now()));
    }

    void pay() {
      registerEvent(new OrderStepEvent(id().value(), 2, "PAID", Instant.now()));
    }

    void ship() {
      registerEvent(new OrderStepEvent(id().value(), 3, "SHIPPED", Instant.now()));
    }
  }

  static class RecordingOrderEventHandler implements DomainEventHandler<OrderStepEvent> {
    final AtomicBoolean failOnStep1Once = new AtomicBoolean(false);
    private final BusinessIdContext businessIdContext;
    private final List<String> records = new CopyOnWriteArrayList<>();

    RecordingOrderEventHandler(BusinessIdContext businessIdContext) {
      this.businessIdContext = businessIdContext;
    }

    @Override
    public Class<OrderStepEvent> supportedEventType() {
      return OrderStepEvent.class;
    }

    @Override
    public void handle(OrderStepEvent event) {
      if (event.step() == 1 && failOnStep1Once.compareAndSet(true, false)) {
        throw new RuntimeException("模拟 step=1 瞬时消费失败");
      }
      String ctxBiz = businessIdContext.current().orElse("null");
      String mdcBiz = MDC.get(BusinessIdValidator.MDC_KEY);
      records.add("step=" + event.step() + "|ctx=" + ctxBiz + "|mdc=" + mdcBiz);
    }

    List<String> consumedRecords() {
      return List.copyOf(records);
    }

    void reset() {
      records.clear();
      failOnStep1Once.set(false);
    }
  }

  @Configuration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  static class TestConfig {
    @Bean
    public RecordingOrderEventHandler recordingOrderEventHandler(
        BusinessIdContext businessIdContext) {
      return new RecordingOrderEventHandler(businessIdContext);
    }
  }
}
