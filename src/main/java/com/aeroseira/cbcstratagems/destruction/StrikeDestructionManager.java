package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = CBCStratagems.MOD_ID)
public final class StrikeDestructionManager {
    private record Entry(ServerLevel level, StrikeDestructionTask task) {}
    private static final class Schedule {
        final ArrayDeque<Entry> queue = new ArrayDeque<>();
        int tick;
        long edits;

        void beginTick(int now) {
            if (tick != now) {
                tick = now;
                edits = 0;
            }
        }
    }

    private static final Map<MinecraftServer, Schedule> SCHEDULES = new IdentityHashMap<>();
    private static final int QUANTUM = 64;

    private StrikeDestructionManager() {}

    public static boolean supports(StrikeImpactVfxPreset preset) {
        return preset == StrikeImpactVfxPreset.HEAVY || preset == StrikeImpactVfxPreset.SUPER_HEAVY;
    }

    public static boolean trigger(ServerLevel level, Vec3 center, StrikeImpactVfxPreset preset,
            @Nullable Entity directSource, @Nullable Entity owner) {
        if (!ModConfigs.destructionEnabled() || !supports(preset)) return false;
        var blast = new ConventionalDestruction(level, center, preset, directSource, owner);
        NeoForge.EVENT_BUS.post(new StrikeDestructionEvent(level, center, preset, blast.radius, blast.radius * 2, owner));
        int coreEdits = blast.impact();
        var schedule = SCHEDULES.computeIfAbsent(level.getServer(), ignored -> new Schedule());
        schedule.beginTick(level.getServer().getTickCount());
        schedule.edits += coreEdits;
        schedule.queue.addLast(new Entry(level, blast));
        return true;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var schedule = SCHEDULES.get(server);
        if (schedule == null) return;
        var queue = schedule.queue;
        if (!ModConfigs.destructionEnabled()) {
            SCHEDULES.remove(server);
            return;
        }
        schedule.beginTick(server.getTickCount());
        int limit = ModConfigs.destructionMaxBlocksPerTick();
        int probes = limit * 8;
        int idle = 0;
        while (schedule.edits < limit && probes > 0 && idle < queue.size()) {
            Entry entry = queue.removeFirst();
            var task = entry.task;
            if (task.ready(server.getTickCount())) {
                var work = task.advance((int) Math.min(QUANTUM, limit - schedule.edits), Math.min(QUANTUM * 8, probes));
                schedule.edits += work.edits();
                probes -= work.probes();
                idle = 0;
            } else {
                idle++;
            }
            if (!task.finished()) queue.addLast(entry);
        }
        if (queue.isEmpty()) SCHEDULES.remove(server);
    }

    static long activeTasks(ServerLevel level) {
        var schedule = SCHEDULES.get(level.getServer());
        return schedule == null ? 0 : schedule.queue.stream().filter(entry -> entry.level == level).count();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var schedule = SCHEDULES.get(level.getServer());
            if (schedule != null) {
                schedule.queue.removeIf(entry -> entry.level == level);
                if (schedule.queue.isEmpty()) SCHEDULES.remove(level.getServer());
            }
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        SCHEDULES.remove(event.getServer());
    }
}
