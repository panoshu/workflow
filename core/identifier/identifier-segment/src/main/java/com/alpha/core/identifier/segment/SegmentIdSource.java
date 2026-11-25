package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdErrors;
import com.alpha.core.identifier.api.IdGenerationException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 号段内存缓存：双 Buffer + 异步预加载（Leaf segment 模式）。
 *
 * <p><b>正确性不依赖锁</b>：号段不重叠由持久层的原子 {@code max_id = max_id + step} 保证。
 * 锁与状态机只负责防重复取段、削平取号毛刺——把并发正确性寄托在进程内的锁上，
 * 多实例部署时立刻失效。
 *
 * <p><b>一致性模型：单写者状态机。</b> 取号线程只读 {@link Buffer#current} 并 CAS 游标，纯内存，
 * 不碰数据库；段的加载与切换只发生在预加载线程或持有 monitor 的兜底路径。
 * 允许跳号（切换瞬间的浪费），不允许重号。
 *
 * <p><b>预加载失败不静默降级</b>：预取失败时 {@code next} 保持为空，号尽时同步兜底会重新取段，
 * 于是失败表现为"这次多等一个数据库往返"，而不是"号尽之后才炸"。
 */
public class SegmentIdSource implements AutoCloseable {

    /** 低水位：当前段剩余不足 10% 时触发预加载。 */
    private static final double PRELOAD_THRESHOLD = 0.10;

    private final SegmentAllocator allocator;

    /** 默认最多缓存的 seqKey 数。 */
    private static final int DEFAULT_MAX_BUFFERS = 1024;

    /**
     * 号段缓冲。按访问顺序淘汰（LRU）。
     *
     * <p>为什么要上限：{@code seqKeyTemplate} 含 {@code %d} 时每个日期都是新 key，
     * 没有上限就意味着内存随天数单调增长。被淘汰的缓冲只是浪费当前段的剩余号——
     * 数据库游标是权威，不会重号。
     *
     * <p>为什么自己实现而不引本地缓存库：这里的键通常只有几十到几千个，访问模式是纯
     * 单键查找，LRU 与 W-TinyLFU 的命中率差异不可测量；为一个 {@code LinkedHashMap}
     * 就能表达的语义引入第三方缓存，会让使用方在依赖治理上被迫接受一个缓存实现。
     * 缓冲是<b>可变状态持有者</b>而不是缓存值，也不该被 CacheManager 之类按值语义
     * 序列化的抽象接管。
     */
    private final Map<String, Buffer> buffers;

    private final ExecutorService preloader;

    public SegmentIdSource(SegmentAllocator allocator) {
        this(allocator, DEFAULT_MAX_BUFFERS);
    }

    public SegmentIdSource(SegmentAllocator allocator, int maxBuffers) {
        if (maxBuffers <= 0) {
            throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
        }

        this.allocator = allocator;
        this.buffers = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Buffer> eldest) {
                return size() > maxBuffers;
            }
        };
        this.preloader = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "foundation-id-preloader");

            thread.setDaemon(true);

            return thread;
        });
    }

    /**
     * 取下一个 ID。
     *
     * @param seqKey 物理序列键
     * @param step   每次向持久层申请的段长，必须为正
     */
    public long nextLong(String seqKey, int step) {
        if (seqKey == null || seqKey.isBlank() || seqKey.length() > 64 || step <= 0) {
            throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
        }

        Buffer buffer;

        synchronized (buffers) {
            buffer = buffers.computeIfAbsent(seqKey, key -> new Buffer(step));
            if (buffer.step != step) {
                throw new IdGenerationException(SegmentIdErrors.ID_STEP_MISMATCH);
            }
        }

        return buffer.next(seqKey, step);
    }

    @Override
    public void close() {
        preloader.shutdownNow();
    }

    /** 单个 seqKey 的双缓冲状态。 */
    private final class Buffer {

        private final int step;

        private Buffer(int step) {
            this.step = step;
        }

        /** 正在消费的段；取号线程无锁读。 */
        private volatile Segment current;

        /** 预取到的下一段；仅预加载线程与持有 monitor 的兜底路径写入。 */
        private volatile Segment next;

        /** 预加载任务防重复提交。 */
        private final AtomicBoolean preloadScheduled = new AtomicBoolean(false);

        long next(String seqKey, int step) {
            Segment consuming = current;

            if (consuming != null) {
                Long id = consuming.tryNext();

                if (id != null) {
                    maybePreload(seqKey, step, consuming);
                    return id;
                }
            }

            return reload(seqKey, step);
        }

        /** 取号路径顺手触发，非阻塞。 */
        private void maybePreload(String seqKey, int step, Segment consuming) {
            if (next != null || !consuming.lowWater()) {
                return;
            }

            if (!preloadScheduled.compareAndSet(false, true)) {
                return;
            }

            try {
                preloader.execute(() -> {
                    try {
                        synchronized (this) {
                            if (next == null) {
                                next = new Segment(allocator.nextMaxId(seqKey, step), step);
                            }
                        }
                    } catch (RuntimeException prefetchFailure) {
                        // 预加载失败不影响当前号段；耗尽时同步兜底重试。
                    } finally {
                        preloadScheduled.set(false);
                    }
                });
            } catch (RejectedExecutionException rejected) {
                preloadScheduled.set(false);
            }
        }

        /** 号尽：优先切换到预取段，否则同步取段。 */
        private synchronized long reload(String seqKey, int step) {
            // Recheck after taking the monitor: another waiter may already have replenished current.
            Segment active = current;
            if (active != null) {
                Long available = active.tryNext();
                if (available != null) return available;
            }

            Segment ready = next;

            if (ready != null) {
                next = null;
                current = ready;

                Long id = ready.tryNext();

                if (id != null) {
                    return id;
                }
            }

            Segment loaded = new Segment(allocator.nextMaxId(seqKey, step), step);
            next = null;
            current = loaded;

            Long id = loaded.tryNext();

            if (id == null) {
                throw new IdGenerationException(SegmentIdErrors.ID_SEGMENT_EXHAUSTED);
            }

            return id;
        }
    }

    /** 一段号，闭区间 {@code [minId, maxId]}。 */
    private static final class Segment {

        private final long minId;

        private final long maxId;

        private final AtomicLong cursor;

        Segment(long maxId, int step) {
            this.minId = maxId - step + 1;
            this.maxId = maxId;
            this.cursor = new AtomicLong(minId - 1);
        }

        /**
         * @return 下一个号；本段已用尽返回 {@code null}
         */
        Long tryNext() {
            long id = cursor.incrementAndGet();

            return id > maxId ? null : id;
        }

        boolean lowWater() {
            long remaining = maxId - cursor.get();
            long span = maxId - minId + 1;

            return remaining <= span * PRELOAD_THRESHOLD;
        }
    }
}
