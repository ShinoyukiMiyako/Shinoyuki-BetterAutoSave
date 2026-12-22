package com.shinoyuki.betterautosave.core.load;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;

/**
 * 每个维度各自一份 {@link LoadInFlightLimiter}。
 *
 * <p>名额必须按维度分开: 许可在 replay 跑完时归还, 而 replay 排在<b>该维度自己</b>的 {@code mainThreadProcessor} 里;
 * 主线程在 {@code ServerChunkCache.getChunk} 里同步等区块时, 只 drain 被等那个维度的队列。全维度共用一份名额时, 名额
 * 可以全被维度 B 占住、B 的 replay 全在 B 的队列里等主线程, 主线程却停在维度 A 等一个排不上队的加载 —— 互等到看门狗
 * 判定卡死 (2026-12-23 压测实录: 两个维度同时有人进服, 单 tick 180 秒)。按维度分开后, 主线程 drain A 的队列就足以归还
 * A 的名额, 无环等待。
 */
public final class DimensionLoadLimiters {

    private final IntSupplier maxSupplier;
    private final Map<ResourceKey<Level>, LoadInFlightLimiter> limiters = new ConcurrentHashMap<>();

    /**
     * @param maxSupplier 每个维度的在飞上限, 动态读取以支持配置热重载
     */
    public DimensionLoadLimiters(IntSupplier maxSupplier) {
        this.maxSupplier = maxSupplier;
    }

    public LoadInFlightLimiter of(ResourceKey<Level> dimension) {
        return limiters.computeIfAbsent(dimension, ignored -> new LoadInFlightLimiter(maxSupplier));
    }
}
