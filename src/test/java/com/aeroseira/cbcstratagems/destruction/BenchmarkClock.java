// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;

/** Vanilla's GameTestServer skips the dedicated server's inter-tick wait. Restore it for timed fixtures. */
final class BenchmarkClock {
    private long deadline;
    private long first;
    private int samples;

    void afterTick(MinecraftServer server, long start) {
        if (samples++ == 0) first = deadline = start;
        deadline += 50_000_000L;
        if (server instanceof GameTestServer) {
            long until = deadline;
            // Post has finished when the server consumes this task in waitUntilNextTick().
            server.tell(new TickTask(server.getTickCount() - 4,
                    () -> server.managedBlock(() -> System.nanoTime() >= until)));
        }
    }

    double measuredTps() {
        return samples * 1.e9 / (System.nanoTime() - first);
    }
}
