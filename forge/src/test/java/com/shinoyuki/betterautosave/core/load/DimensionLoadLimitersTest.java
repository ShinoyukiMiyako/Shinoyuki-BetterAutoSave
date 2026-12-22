package com.shinoyuki.betterautosave.core.load;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 跨维度死锁回归: 主线程同步等维度 A 的区块时只会跑 A 的任务队列, 所以 A 的加载不能被维度 B 占住的名额挡住。
 */
class DimensionLoadLimitersTest {

    private static ResourceKey<Level> OVERWORLD;
    private static ResourceKey<Level> MINING;

    private final DimensionLoadLimiters limiters = new DimensionLoadLimiters(() -> 4);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        OVERWORLD = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("overworld"));
        MINING = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("miningdim", "mining"));
    }

    @Test
    void load_finishes_while_another_dimension_holds_every_permit() {
        Queue<Runnable> overworldTasks = new ArrayDeque<>();
        Queue<Runnable> miningTasks = new ArrayDeque<>();
        for (int i = 0; i < 20; i++) {
            load(MINING, miningTasks);
        }
        CompletableFuture<Void> awaited = load(OVERWORLD, overworldTasks);

        drain(overworldTasks);

        assertTrue(awaited.isDone(), "主线程只跑主世界的任务队列时, 被等的主世界区块也必须能加载完");
        assertFalse(miningTasks.isEmpty(), "前提: 矿洞的 replay 仍排在矿洞自己的队列里没人跑");
    }

    @Test
    void queued_loads_of_one_dimension_finish_by_draining_its_own_queue() {
        Queue<Runnable> tasks = new ArrayDeque<>();
        for (int i = 0; i < 20; i++) {
            load(OVERWORLD, tasks);
        }
        CompletableFuture<Void> last = load(OVERWORLD, tasks);

        drain(tasks);

        assertTrue(last.isDone(), "同一维度排队的加载, 跑完本维度的任务队列就应全部完成");
    }

    /** 与 ChunkMapLoadMixin 同形的链: 取名额 -> 投递 -> 在该维度的队列里 replay -> 归还名额。 */
    private CompletableFuture<Void> load(ResourceKey<Level> dimension, Queue<Runnable> dimensionTasks) {
        LoadInFlightLimiter limiter = limiters.of(dimension);
        return limiter.acquire()
                .thenRunAsync(() -> { }, dimensionTasks::add)
                .whenComplete((ignored, error) -> limiter.release());
    }

    private static void drain(Queue<Runnable> tasks) {
        for (Runnable task = tasks.poll(); task != null; task = tasks.poll()) {
            task.run();
        }
    }
}
