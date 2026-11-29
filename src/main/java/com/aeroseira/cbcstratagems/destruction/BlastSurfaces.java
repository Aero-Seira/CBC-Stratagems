package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.BlastArrivalPacket;
import com.aeroseira.cbcstratagems.network.BlastSurfacePacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = CBCStratagems.MOD_ID)
final class BlastSurfaces {
    private static final Map<ServerLevel, List<BlastSurfaces>> ACTIVE = new IdentityHashMap<>();
    private static long nextId;

    static long nextId() {
        return ++nextId;
    }

    private static final class Patch {
        final BlastSurfacePacket.Anchor[] points = new BlastSurfacePacket.Anchor[32];
        int revision;
        long tick;

        BlastSurfacePacket packet(long id, long chunk) {
            var anchors = new ArrayList<BlastSurfacePacket.Anchor>();
            for (var point : points) if (point != null) anchors.add(point);
            return new BlastSurfacePacket(id, new ChunkPos(chunk), revision, tick, anchors);
        }
    }

    private final ClientboundStratagemImpactFxPacket start;
    private final ServerLevel level;
    private final Long2ObjectOpenHashMap<Patch> chunks = new Long2ObjectOpenHashMap<>();
    private final Map<UUID, it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue> replays = new java.util.HashMap<>();
    private final Map<UUID, Integer> arrivals = new java.util.HashMap<>();
    private final Set<UUID> started = new HashSet<>();
    private final LongLinkedOpenHashSet dirty = new LongLinkedOpenHashSet();

    BlastSurfaces(ServerLevel level, ClientboundStratagemImpactFxPacket start) {
        this.level = level;
        this.start = start;
        ACTIVE.computeIfAbsent(level, k -> new ArrayList<>()).add(this);
        for (var player : level.players()) if (inRange(player)) started.add(player.getUUID());
    }

    private boolean inRange(ServerPlayer player) {
        double radius = start.preset().broadcastRadius() * Math.max(1, start.radiusScale());
        return player.distanceToSqr(start.x(), start.y(), start.z()) <= radius * radius;
    }

    private void enter(ServerPlayer player) {
        if (!started.add(player.getUUID())) return;
        PacketDistributor.sendToPlayer(player, start);
        var age = arrivals.get(player.getUUID());
        if (age != null) PacketDistributor.sendToPlayer(player, new BlastArrivalPacket(start.blastId(), age));
        var pending = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
        for (long key : chunks.keySet()) {
            var pos = new ChunkPos(key);
            if (player.getChunkTrackingView().contains(pos.x, pos.z)) pending.enqueue(key);
        }
        if (!pending.isEmpty()) replays.put(player.getUUID(), pending);
    }

    void arrival(ServerPlayer player, int age) {
        enter(player);
        if (arrivals.putIfAbsent(player.getUUID(), age) == null)
            PacketDistributor.sendToPlayer(player, new BlastArrivalPacket(start.blastId(), age));
    }

    private void replay(ServerPlayer player) {
        var pending = replays.get(player.getUUID());
        if (pending == null) return;
        for (int i = 0; i < 8 && !pending.isEmpty(); i++) {
            long key = pending.dequeueLong();
            var pos = new ChunkPos(key);
            if (level.getChunkSource().chunkMap.getPlayers(pos, false).contains(player))
                PacketDistributor.sendToPlayer(player, chunks.get(key).packet(start.blastId(), key));
        }
        if (pending.isEmpty()) replays.remove(player.getUUID());
    }

    void commit(int x, int z, int contactY, int progress) {
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return;
        long key = chunk.getPos().toLong();
        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (level.isOutsideBuildHeight(y)) return;
        var pos = new BlockPos(x, y, z);
        var state = chunk.getBlockState(pos);
        var shape = state.getCollisionShape(level, pos);
        double solid = shape.isEmpty() ? 0 : shape.max(Direction.Axis.Y, .5, .5);
        double water = state.getFluidState().getHeight(level, pos);
        if (Math.max(solid, water) <= 0) return;
        var patch = chunks.computeIfAbsent(key, k -> new Patch());
        int slot = ((z & 15) >> 2) * 4 + ((x & 15) >> 2), local = (z & 15) * 16 + (x & 15);
        patch.points[slot] =
                new BlastSurfacePacket.Anchor(local, y + Math.max(solid, water), Direction.UP, water > solid, progress);
        patch.points[16 + slot] = null;
        if (contactY > y + 1) {
            var side = Direction.getNearest(start.x() - x, 0, start.z() - z);
            var wall = new BlockPos(x, contactY, z).relative(side.getOpposite());
            if (chunk.getPos().equals(new ChunkPos(wall))
                    && !chunk.getBlockState(wall).getCollisionShape(level, wall).isEmpty()) {
                patch.points[16 + slot] = new BlastSurfacePacket.Anchor(
                        (wall.getZ() & 15) * 16 + (wall.getX() & 15), contactY + .5, side, false, progress);
            }
        }
        patch.revision++;
        patch.tick = level.getGameTime();
        dirty.add(key);
    }

    @SubscribeEvent
    static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var active = ACTIVE.get(level);
        if (active == null) return;
        active.removeIf(blast -> {
            if (level.getGameTime() - blast.start.emissionTick() > blast.start.preset().duration * 1.12 + 2)
                return true;
            for (var player : level.players())
                if (blast.inRange(player)) {
                    blast.enter(player);
                    blast.replay(player);
                }
            for (int n = 0; n < 24 && !blast.dirty.isEmpty(); n++) {
                long key = blast.dirty.removeFirstLong();
                if (!level.players().isEmpty())
                    PacketDistributor.sendToPlayersTrackingChunk(
                            level, new ChunkPos(key), blast.chunks.get(key).packet(blast.start.blastId(), key));
            }
            return false;
        });
        if (active.isEmpty()) ACTIVE.remove(level);
    }

    @SubscribeEvent
    static void sent(ChunkWatchEvent.Sent event) {
        var active = ACTIVE.get(event.getLevel());
        if (active == null) return;
        for (var blast : active) {
            var fx = blast.start;
            double reach = fx.preset().broadcastRadius() * Math.max(1, fx.radiusScale());
            if (event.getPlayer().distanceToSqr(fx.x(), fx.y(), fx.z()) > reach * reach) continue;
            long key = event.getPos().toLong();
            var patch = blast.chunks.get(key);
            blast.enter(event.getPlayer());
            if (patch != null) PacketDistributor.sendToPlayer(event.getPlayer(), patch.packet(fx.blastId(), key));
        }
    }

    private static void forget(UUID player) {
        for (var list : ACTIVE.values())
            for (var blast : list) {
                blast.started.remove(player);
                blast.replays.remove(player);
            }
    }

    @SubscribeEvent
    static void leave(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void changedLevel(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void unload(LevelEvent.Unload event) {
        ACTIVE.remove(event.getLevel());
    }
}
