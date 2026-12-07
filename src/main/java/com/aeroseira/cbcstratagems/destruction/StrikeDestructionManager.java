package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.aeroseira.cbcstratagems.stratagem.StrikeGroundContact;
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
        int tick = Integer.MIN_VALUE;
        long edits, started, schedulerEnd, tail = 2_000_000L;

        void beginTick(int now) {
            if (tick != now) {
                tick = now;
                started = System.nanoTime();
                edits = 0;
                schedulerEnd = 0;
            }
        }
    }

    private static final Map<MinecraftServer, Schedule> SCHEDULES = new IdentityHashMap<>();
    private static final int QUANTUM = 64;
    private static final int WATER_BUDGET_PER_TICK = 384;

    private StrikeDestructionManager() {}

    public static boolean supports(StrikeImpactVfxPreset preset) {
        return preset != null;
    }

    public static boolean trigger(
            ServerLevel level,
            Vec3 center,
            StrikeImpactVfxPreset preset,
            @Nullable Entity directSource,
            @Nullable Entity owner) {
        if (!ModConfigs.destructionEnabled() || !supports(preset)) return false;
        var schedule = SCHEDULES.computeIfAbsent(level.getServer(), ignored -> new Schedule());
        schedule.beginTick(level.getServer().getTickCount());
        StrikeDestructionTask task;
        int coreEdits;
        if (preset.tactical()) {
            var blast = TacticalDestruction.create(level, center, preset, directSource, owner, true);
            if (net.neoforged.neoforge.event.EventHooks.onExplosionStart(level, blast.explosion)) return true;
            NeoForge.EVENT_BUS.post(new StrikeDestructionEvent(level, center, preset,
                    preset == StrikeImpactVfxPreset.RAILCANNON ? ModConfigs.SCAR_RADIUS.get() : 0, blast.outerRadius(), owner));
            coreEdits = blast.impact();
            task = blast;
        } else if (preset.nuclear()) {
            long emission = level.getGameTime(), seed = level.random.nextLong();
            double scale = ModConfigs.destructionRadiusMultiplier();
            var blast = new NuclearDestruction(level, center, preset, directSource, owner, emission, seed, scale);
            if (blast.blocks.startCanceled()) return true;
            float clearance = (float) StrikeGroundContact.clearance(level, center, blast.outerRadius);
            NeoForge.EVENT_BUS.post(
                    new StrikeDestructionEvent(level, center, preset, blast.craterRadius, blast.outerRadius, owner));
            var packet = new ClientboundStratagemImpactFxPacket(
                    center.x,
                    center.y,
                    center.z,
                    preset.intensity,
                    preset,
                    emission,
                    seed,
                    scale,
                    BlastSurfaces.nextId(),
                    clearance, ProjectileAudio.explosion(directSource));
            blast.surfaces = new BlastSurfaces(level, packet);
            packet.broadcast(level);
            coreEdits = blast.impact(remaining(schedule));
            task = blast;
        } else {
            // Covers the widest conventional dust ring across client variations.
            float clearance = (float) StrikeGroundContact.clearance(level, center, 2 * preset.ring);
            var blast = new ConventionalDestruction(level, center, preset, directSource, owner);
            if (blast.blocks.startCanceled()) return true;
            NeoForge.EVENT_BUS.post(
                    new StrikeDestructionEvent(level, center, preset, blast.radius, blast.outerRadius(), owner));
            new ClientboundStratagemImpactFxPacket(center.x, center.y, center.z, preset.intensity, preset,
                    -1, 0, 1, 0, clearance, ProjectileAudio.explosion(directSource)).broadcast(level);
            coreEdits = blast.impact();
            task = blast;
        }
        schedule.edits += coreEdits;
        if (task.finished()) task.close();
        else schedule.queue.addLast(new Entry(level, task));
        return true;
    }

    public static void previewTactical(ServerLevel level, Vec3 center, StrikeImpactVfxPreset preset, Entity projectile) {
        TacticalDestruction.create(level, center, preset, projectile, null, false).impact();
    }

    private static int remaining(Schedule schedule) {
        return (int) Math.max(0, ModConfigs.destructionMaxBlocksPerTick() - schedule.edits);
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void start(ServerTickEvent.Pre event) {
        var schedule = SCHEDULES.computeIfAbsent(event.getServer(), ignored -> new Schedule());
        schedule.beginTick(event.getServer().getTickCount());
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var schedule = SCHEDULES.get(server);
        if (schedule == null) return;
        var queue = schedule.queue;
        if (queue.isEmpty()) return;
        if (!ModConfigs.destructionEnabled()) {
            queue.forEach(StrikeDestructionManager::close);
            queue.clear();
            return;
        }
        schedule.beginTick(server.getTickCount());
        // Clock callbacks can trigger another strike. Iterate a stable view of this tick's entries.
        for (var entry : queue.toArray(Entry[]::new)) {
            if (entry.task instanceof NuclearDestruction nuclear) {
                int clockEdits = nuclear.clock(remaining(schedule));
                schedule.edits += clockEdits;
            }
        }
        int limit = ModConfigs.destructionMaxBlocksPerTick();
        boolean nuclear = false, formingCore = false;
        for (var entry : queue) {
            if (entry.task instanceof NuclearDestruction blast) {
                nuclear = true;
                formingCore = !blast.carved(true);
                if (formingCore) break;
            }
        }
        long now = System.nanoTime();
        // Tall columns add writes during core formation. Use the opening window until the
        // last core tile commits, then leave more time for outer terrain and downstream updates.
        long target = nuclear && !formingCore ? 26_000_000L : 30_000_000L;
        if (nuclear) {
            // Snapshot copies and vanilla tracking updates allocate in bursts. Leave room for a collection
            // when the committed heap is nearly full, while keeping the same write ceiling.
            var heap = Runtime.getRuntime();
            if (heap.freeMemory() < heap.totalMemory() / 5) target = 12_000_000L;
        }
        long reserve = Math.min(Math.min(12_000_000L, target / 2), schedule.tail);
        long deadline = schedule.started + target - reserve;
        int probes = Math.min(24_000, limit * 8);
        if (nuclear) {
            limit = Math.min(limit, 64_000);
            probes = Math.min(600_000, limit * 32);
        }
        int idle = 0;
        // Only openings that need vanilla backflow spend the shared fluid allowance.
        int waterBudget = now - schedule.started > 12_000_000L ? WATER_BUDGET_PER_TICK / 8 : WATER_BUDGET_PER_TICK;

        while (schedule.edits < limit && probes > 0 && idle < queue.size() && System.nanoTime() < deadline) {
            Entry entry = queue.removeFirst();
            var task = entry.task;
            task.terrainBudget(deadline, waterBudget);
            if (task.ready(server.getTickCount())) {
                int quantum = task instanceof NuclearDestruction && limit >= 1024 ? 512 : QUANTUM;
                var work = task.advance((int) Math.min(quantum, limit - schedule.edits), Math.min(quantum * 8, probes));
                if (task instanceof NuclearDestruction blast) waterBudget = blast.waterBudgetRemaining();
                schedule.edits += work.edits();
                probes -= work.probes();
                idle = 0;
            } else {
                idle++;
            }
            if (!task.finished()) queue.addLast(entry);
            else close(entry);
        }
        for (var entry : queue) if (entry.task instanceof NuclearDestruction blast) blast.craterFront();
        schedule.schedulerEnd = System.nanoTime();
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void measureTail(ServerTickEvent.Post event) {
        var schedule = SCHEDULES.get(event.getServer());
        if (schedule != null && schedule.schedulerEnd != 0) {
            long tail = System.nanoTime() - schedule.schedulerEnd;
            schedule.tail = Math.max(2_000_000L, Math.max(tail, schedule.tail * 15 / 16));
        }
    }

    private static void close(Entry entry) {
        entry.task.close();
    }

    static boolean carved(ServerLevel level, boolean coreOnly) {
        var schedule = SCHEDULES.get(level.getServer());
        return schedule == null || schedule.queue.stream().noneMatch(entry -> entry.level == level
                && entry.task instanceof NuclearDestruction blast && !blast.carved(coreOnly));
    }

    static long activeTasks(ServerLevel level) {
        var schedule = SCHEDULES.get(level.getServer());
        return schedule == null
                ? 0
                : schedule.queue.stream().filter(entry -> entry.level == level).count();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var schedule = SCHEDULES.get(level.getServer());
            if (schedule != null) {
                schedule.queue.removeIf(entry -> {
                    if (entry.level != level) return false;
                    close(entry);
                    return true;
                });
                if (schedule.queue.isEmpty()) SCHEDULES.remove(level.getServer());
            }
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        var schedule = SCHEDULES.remove(event.getServer());
        CraterWorkers.stop(event.getServer());
        if (schedule != null) schedule.queue.forEach(StrikeDestructionManager::close);
    }
}
