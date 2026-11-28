package com.alpha.core.identifier.segment;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared in-memory SegmentAllocator fakes for the segment module tests.
 */
final class TestAllocators {

  private TestAllocators() {
  }

  /**
   * In-memory stand-in for the {@code max_id = max_id + step} row increment: every call
   * atomically advances that seq_key's cursor by one step and returns the new upper bound.
   */
  static final class Counting implements SegmentAllocator {

    private final AtomicInteger calls = new AtomicInteger();
    private final Map<String, Long> cursors = new HashMap<>();
    private volatile Hook hook;

    private static boolean isPreloaderThread() {
      return Thread.currentThread().getName().contains("foundation-id-preloader");
    }

    void setHook(Hook hook) {
      this.hook = hook;
    }

    int calls() {
      return calls.get();
    }

    long cursorOf(String seqKey) {
      synchronized (this) {
        return cursors.getOrDefault(seqKey, 0L);
      }
    }

    @Override
    public synchronized long nextMaxId(String seqKey, int step) {
      int call = calls.incrementAndGet();
      Hook current = hook;
      if (current != null) {
        try {
          current.onCall(call, isPreloaderThread());
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException("allocator hook interrupted", e);
        } catch (RuntimeException e) {
          throw e;
        } catch (Exception e) {
          throw new IllegalStateException("allocator hook failed", e);
        }
      }
      return cursors.merge(seqKey, (long) step, Long::sum);
    }

    /**
     * Optional test hook invoked before the cursor advances.
     */
    interface Hook {
      void onCall(int callNumber, boolean fromPreloaderThread) throws Exception;
    }
  }
}
