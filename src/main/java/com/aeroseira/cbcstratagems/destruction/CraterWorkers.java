// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.registry.ModConfigs;
import java.util.IdentityHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;

/** Accessed by the server thread. Changing the setting resizes its shared pool for subsequent blasts. */
final class CraterWorkers {
    private static final IdentityHashMap<MinecraftServer, ThreadPoolExecutor> POOLS = new IdentityHashMap<>();

    static Executor forServer(MinecraftServer server) {
        int size = ModConfigs.WORKER_THREADS.get();
        if (size == 1) return Runnable::run;
        if (size == 0) size = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 2, 4);
        var pool = POOLS.computeIfAbsent(server, ignored -> new ThreadPoolExecutor(0, 8, 10, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), Thread.ofPlatform().daemon().name("crater-planner-", 0).factory()));
        pool.setCorePoolSize(size);
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    static void stop(MinecraftServer server) {
        var pool = POOLS.remove(server);
        if (pool != null) pool.shutdownNow();
    }
}
