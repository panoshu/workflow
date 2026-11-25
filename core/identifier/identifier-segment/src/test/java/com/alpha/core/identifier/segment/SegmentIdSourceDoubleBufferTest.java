package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdGenerationException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 双缓存（双 Buffer + 异步预加载）核心行为测试。
 * <p>
 * 正确性目标：跨段连续、不重号；预加载在低水位异步触发、失败静默降级为同步兜底；
 * LRU 淘汰浪费余号而不重号。
 */
class SegmentIdSourceDoubleBufferTest {

  @Test
  void idsAcrossManySegmentsAreContiguousWithoutOverlap() {
    try (SegmentIdSource source = new SegmentIdSource(new TestAllocators.Counting())) {
      List<Long> ids = new ArrayList<>(35);
      for (int i = 0; i < 35; i++) {
        ids.add(source.nextLong("order", 10));
      }
      assertThat(ids).isEqualTo(LongStream.rangeClosed(1, 35).boxed().toList());
    }
  }

  @Test
  void distinctSequencesProgressIndependently() {
    try (SegmentIdSource source = new SegmentIdSource(new TestAllocators.Counting())) {
      assertThat(source.nextLong("a", 10)).isEqualTo(1);
      assertThat(source.nextLong("b", 10)).isEqualTo(1);
      assertThat(source.nextLong("a", 10)).isEqualTo(2);
      assertThat(source.nextLong("b", 10)).isEqualTo(2);
    }
  }

  @Test
  void preloaderFetchesNextSegmentAtLowWaterWithoutBlockingTheCaller() throws Exception {
    TestAllocators.Counting allocator = new TestAllocators.Counting();
    CountDownLatch gate = new CountDownLatch(1);
    // 预加载线程的第 2 次取段被闸门拦住，用于观察"调用方未阻塞时预加载已在途"。
    allocator.setHook((call, fromPreloader) -> {
      if (fromPreloader && call == 2) {
        gate.await();
      }
    });
    try (SegmentIdSource source = new SegmentIdSource(allocator)) {
      List<Long> ids = new ArrayList<>(11);
      for (int i = 0; i < 9; i++) {
        ids.add(source.nextLong("order", 10));
      }
      awaitUntil(() -> allocator.calls() == 2);
      ids.add(source.nextLong("order", 10)); // 第 1 段最后一个号，预加载仍未完成
      gate.countDown();
      ids.add(source.nextLong("order", 10)); // 由预取的第 2 段供号
      assertThat(ids).isEqualTo(LongStream.rangeClosed(1, 11).boxed().toList());
      // 全程只发生过 2 次取段：第 2 段来自异步预加载，而不是号尽后的同步兜底。
      assertThat(allocator.calls()).isEqualTo(2);
    }
  }

  @Test
  void preloadFailureFallsBackToSynchronousAllocationWithoutGaps() {
    TestAllocators.Counting allocator = new TestAllocators.Counting();
    // 预加载线程的每次取段都失败；调用方线程的同步兜底不受影响。
    allocator.setHook((call, fromPreloader) -> {
      if (fromPreloader) {
        throw new IllegalStateException("db down");
      }
    });
    try (SegmentIdSource source = new SegmentIdSource(allocator)) {
      List<Long> ids = new ArrayList<>(20);
      for (int i = 0; i < 20; i++) {
        ids.add(source.nextLong("order", 10));
      }
      assertThat(ids).isEqualTo(LongStream.rangeClosed(1, 20).boxed().toList());
      assertThat(allocator.calls()).isGreaterThanOrEqualTo(2);
    }
  }

  @Test
  void closedSourceStillServesIdsSynchronously() {
    TestAllocators.Counting allocator = new TestAllocators.Counting();
    SegmentIdSource source = new SegmentIdSource(allocator);
    source.close(); // 预加载线程池已关闭，提交被拒绝后必须走同步兜底
    List<Long> ids = new ArrayList<>(20);
    for (int i = 0; i < 20; i++) {
      ids.add(source.nextLong("order", 10));
    }
    assertThat(ids).isEqualTo(LongStream.rangeClosed(1, 20).boxed().toList());
    assertThat(allocator.calls()).isEqualTo(2);
  }

  @Test
  void concurrentConsumersNeverDuplicateOrOverlap() throws Exception {
    TestAllocators.Counting allocator = new TestAllocators.Counting();
    try (SegmentIdSource source = new SegmentIdSource(allocator)) {
      int threads = 8;
      int perThread = 500;
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      CountDownLatch start = new CountDownLatch(1);
      List<Future<List<Long>>> futures = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        futures.add(pool.submit(() -> {
          start.await();
          List<Long> drawn = new ArrayList<>(perThread);
          for (int i = 0; i < perThread; i++) {
            drawn.add(source.nextLong("order", 100));
          }
          return drawn;
        }));
      }
      start.countDown();
      List<Long> all = new ArrayList<>(threads * perThread);
      for (Future<List<Long>> future : futures) {
        all.addAll(future.get(30, TimeUnit.SECONDS));
      }
      pool.shutdown();
      assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
      // 段切换只发生在号尽且持有 monitor 时，因此全局出号严格递增、恰好为 1..4000。
      Collections.sort(all);
      assertThat(all).isEqualTo(LongStream.rangeClosed(1, (long) threads * perThread).boxed().toList());
      assertThat(allocator.cursorOf("order")).isGreaterThanOrEqualTo((long) threads * perThread);
    }
  }

  @Test
  void evictsLeastRecentlyUsedBufferAndNeverReissuesIds() {
    TestAllocators.Counting allocator = new TestAllocators.Counting();
    try (SegmentIdSource source = new SegmentIdSource(allocator, 2)) {
      assertThat(source.nextLong("A", 10)).isEqualTo(1);
      assertThat(source.nextLong("B", 10)).isEqualTo(1);
      assertThat(source.nextLong("A", 10)).isEqualTo(2); // 访问 A 后，B 成为最久未使用
      assertThat(source.nextLong("C", 10)).isEqualTo(1); // 插入 C 应淘汰 B，而不是最早插入的 A
      assertThat(allocator.calls()).isEqualTo(3);

      assertThat(source.nextLong("A", 10)).isEqualTo(3); // A 仍在缓存
      assertThat(source.nextLong("C", 10)).isEqualTo(2); // C 仍在缓存
      assertThat(allocator.calls()).isEqualTo(3);

      // B 已被淘汰：重新取段得到 [11,20]，浪费 2..10 而不是重发旧号
      assertThat(source.nextLong("B", 10)).isEqualTo(11);
      assertThat(allocator.calls()).isEqualTo(4);
    }
  }

  @Test
  void stepMismatchOnSameSequenceIsRejected() {
    try (SegmentIdSource source = new SegmentIdSource(new TestAllocators.Counting())) {
      assertThat(source.nextLong("order", 10)).isEqualTo(1);
      assertThatThrownBy(() -> source.nextLong("order", 20))
          .isInstanceOfSatisfying(IdGenerationException.class,
              e -> assertThat(e.code()).isEqualTo(SegmentIdErrors.ID_STEP_MISMATCH.code()));
    }
  }

  @Test
  void invalidArgumentsAreRejected() {
    try (SegmentIdSource source = new SegmentIdSource(new TestAllocators.Counting())) {
      assertThatThrownBy(() -> source.nextLong(null, 10)).isInstanceOf(IdGenerationException.class);
      assertThatThrownBy(() -> source.nextLong(" ", 10)).isInstanceOf(IdGenerationException.class);
      assertThatThrownBy(() -> source.nextLong("k".repeat(65), 10)).isInstanceOf(IdGenerationException.class);
      assertThatThrownBy(() -> source.nextLong("order", 0)).isInstanceOf(IdGenerationException.class);
      assertThatThrownBy(() -> source.nextLong("order", -1)).isInstanceOf(IdGenerationException.class);
      assertThatThrownBy(() -> new SegmentIdSource(new TestAllocators.Counting(), 0))
          .isInstanceOf(IdGenerationException.class);
    }
  }

  private static void awaitUntil(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() >= deadline) {
        fail("condition not met within 5s");
      }
      Thread.sleep(5);
    }
  }
}
