package com.alpha.core.identifier.segment;

/**
 * 号段分配器：从持久层取走一段连续 ID，返回该段的**上界**（含）。
 *
 * <p>返回上界而不是区间对象，是因为调用方只需要"我知道了到哪儿为止"；
 * 区间下界由上界与步长推得，多余的结构只会让实现被测试绑死。
 */
@FunctionalInterface
public interface SegmentAllocator {

    /**
     * 原子地取走一段号段。
     *
     * @param seqKey 物理序列键（{@code namespace:businessKey}）
     * @param step   请求步长，必须为正，且必须与该 seqKey 在数据库首次创建时固定的 step 一致
     * @return 本段上界（含）；下界为 {@code 返回值 - step + 1}
     */
    long nextMaxId(String seqKey, int step);
}
