package com.aeroseira.cbcstratagems.destruction;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/** Section copy-on-first-write, including edits by other strikes, players and world ticks. */
@net.neoforged.fml.common.EventBusSubscriber(modid = com.aeroseira.cbcstratagems.CBCStratagems.MOD_ID)
public final class IgnitionTerrain implements BlockGetter, AutoCloseable {
    private static final Map<ServerLevel, List<IgnitionTerrain>> ACTIVE = new IdentityHashMap<>();
    private final Long2ObjectOpenHashMap<PalettedContainer<BlockState>> sections = new Long2ObjectOpenHashMap<>();
    private final List<ClearedBlocks> boundaries = new ArrayList<>(2);
    private final Long2ObjectOpenHashMap<int[]> heights = new Long2ObjectOpenHashMap<>();

    private record Finish(BlockState replacement, double dose) {}

    private final Long2ObjectOpenHashMap<Finish> finishes = new Long2ObjectOpenHashMap<>();
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet unavailable =
            new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    int topologyRevision, levelWrites;
    final TerrainTransmission rays;
    final BlastBlocks blocks;
    private final int minX, maxX, minZ, maxZ;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    IgnitionTerrain(BlastBlocks blocks, Vec3 center, double range) {
        this.blocks = blocks;
        rays = new TerrainTransmission(this, center);
        minX = (int) Math.floor(center.x - range) >> 4;
        maxX = (int) Math.floor(center.x + range) >> 4;
        minZ = (int) Math.floor(center.z - range) >> 4;
        maxZ = (int) Math.floor(center.z + range) >> 4;
        ACTIVE.computeIfAbsent(blocks.level, ignored -> new ArrayList<>()).add(this);
    }

    /** Height to the first break in the natural cap, sampled before the strike makes any edits. */
    static double overburden(BlastBlocks blocks, Vec3 center) {
        var source = BlockPos.containing(center);
        var chunk = blocks.chunk(source.getX(), source.getZ());
        if (chunk == null || blocks.level.isOutsideBuildHeight(source)) return 0;
        for (var side : Direction.Plane.HORIZONTAL) {
            int x = source.getX() + side.getStepX(), z = source.getZ() + side.getStepZ();
            var neighbor = blocks.chunk(x, z);
            if (neighbor != null && neighbor.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) < source.getY()) return 0;
        }
        var pos = source.mutable();
        // A drilling fuze can leave its own cell empty immediately below the cap.
        if (chunk.getBlockState(pos).isAir()) pos.move(Direction.UP);
        int start = pos.getY();
        while (pos.getY() < blocks.level.getMaxBuildHeight()) {
            var state = chunk.getBlockState(pos);
            if (!(NuclearSurface.natural(state) || NuclearSurface.softSoil(state)) || blocks.coreImmune(state, pos)) break;
            pos.move(Direction.UP);
        }
        return pos.getY() == start ? 0 : Math.max(0, pos.getY() - center.y);
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void unload(net.neoforged.neoforge.event.level.ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return;
        var active = ACTIVE.get(level);
        if (active == null) return;
        var chunk = event.getChunk().getPos();
        for (var view : active) {
            if (chunk.x < view.minX || chunk.x > view.maxX || chunk.z < view.minZ || chunk.z > view.maxZ) continue;
            if (view.unavailable.add(chunk.toLong())) view.topologyRevision++;
            view.heights.remove(chunk.toLong());
            for (int y = level.getMinSection(); y < level.getMaxSection(); y++)
                view.sections.remove(SectionPos.asLong(chunk.x, y, chunk.z));
        }
    }

    @Nullable
    LevelChunk chunk(int x, int z) {
        return unavailable.contains(net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4))
                ? null
                : blocks.chunk(x, z);
    }

    ClearedBlocks trackClears() {
        var cleared = new ClearedBlocks();
        boundaries.add(cleared);
        return cleared;
    }

    public static void beforeWrite(LevelChunk chunk, BlockPos pos, BlockState replacement) {
        preserve(chunk, pos.getY(), pos, null, 0, null, replacement);
    }

    static void beforeBatch(LevelChunk chunk, int y, int[] columns, int count, int[] masks, BlockState replacement) {
        preserve(chunk, y, null, columns, count, masks, replacement);
    }

    private static void preserve(LevelChunk chunk, int y, @Nullable BlockPos pos, int[] columns, int count, int[] masks, BlockState replacement) {
        if (!(chunk.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return;
        var active = ACTIVE.get(level);
        if (active == null) return;
        int x = chunk.getPos().x, z = chunk.getPos().z;
        for (int i = 0; i < active.size(); i++) {
            var view = active.get(i);
            // Ordinary level callbacks can introduce a light source beside a pending section batch.
            if (pos != null) view.levelWrites++;
            if (x < view.minX || x > view.maxX || z < view.minZ || z > view.maxZ) continue;
            boolean refill = !view.boundaries.isEmpty() && !replacement.isAir();
            if (refill || !view.finishes.isEmpty()) {
                if (pos != null) view.invalidate(pos.getX(), pos.getY(), pos.getZ(), refill);
                else for (int j = 0; j < count; j++) {
                    int c = columns[j];
                    for (int bits = masks[c]; bits != 0; bits &= bits - 1)
                        view.invalidate(x * 16 + (c & 15), y + Integer.numberOfTrailingZeros(bits), z * 16 + (c >> 4), refill);
                }
            }
            long key = SectionPos.asLong(x, y >> 4, z);
            if (view.sections.containsKey(key)) continue;
            view.freezePalette(chunk, y >> 4);
            view.freezeHeights(chunk);
        }
    }

    private void invalidate(int x, int y, int z, boolean refill) {
        if (!finishes.isEmpty()) finishes.remove(BlockPos.asLong(x, y, z));
        if (refill) for (int i = 0; i < boundaries.size(); i++) boundaries.get(i).filled(x, y, z);
    }

    int[] freezeHeights(LevelChunk chunk) {
        return heights.computeIfAbsent(chunk.getPos().toLong(), ignored -> {
            var top = new int[256];
            for (int j = 0; j < 256; j++) top[j] = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, j & 15, j >> 4);
            return top;
        });
    }

    @Nullable
    PalettedContainer<BlockState> freezePalette(LevelChunk chunk, int sy) {
        long key = SectionPos.asLong(chunk.getPos().x, sy, chunk.getPos().z);
        var frozen = sections.get(key);
        if (frozen != null || sections.containsKey(key)) return frozen;
        var section = chunk.getSection(blocks.level.getSectionIndexFromSectionY(sy));
        frozen = section.hasOnlyAir() ? null : section.getStates().copy();
        sections.put(key, frozen);
        return frozen;
    }

    boolean matches(BlockPos p, BlockState live, BlockState original) {
        if (sameState(live, original)) return true;
        var finish = finishes.get(p.asLong());
        return finish != null && finish.replacement == live;
    }

    static boolean sameState(BlockState live, BlockState original) {
        return live == original || live.is(original.getBlock()) && original.getBlock() instanceof LeavesBlock
                && live.setValue(LeavesBlock.DISTANCE, original.getValue(LeavesBlock.DISTANCE)) == original;
    }

    boolean color(BlockPos p, BlockState original, BlockState live, BlockState replacement, double dose) {
        var last = finishes.get(p.asLong());
        if (last != null && last.replacement == live && last.dose >= dose) return false;
        if (!blocks.replace(p, replacement)) return false;
        var views = ACTIVE.get(blocks.level);
        if (views != null)
            for (var view : views) {
                if (view.getBlockState(p) == original) view.finishes.put(p.asLong(), new Finish(replacement, dose));
            }
        return true;
    }

    int top(LevelChunk chunk, int x, int z) {
        var old = heights.get(chunk.getPos().toLong());
        return old == null ? chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) : old[(z & 15) * 16 + (x & 15)];
    }

    @Nullable
    PalettedContainer<BlockState> palette(LevelChunk chunk, int sy) {
        long key = SectionPos.asLong(chunk.getPos().x, sy, chunk.getPos().z);
        var old = sections.get(key);
        if (old != null || sections.containsKey(key)) return old;
        var section = chunk.getSection(blocks.level.getSectionIndexFromSectionY(sy));
        return section.hasOnlyAir() ? null : section.getStates();
    }

    public BlockState getBlockState(BlockPos p) {
        if (blocks.level.isOutsideBuildHeight(p)) return AIR;
        var chunk = chunk(p.getX(), p.getZ());
        if (chunk == null) return Blocks.BEDROCK.defaultBlockState();
        var palette = palette(chunk, p.getY() >> 4);
        return palette == null ? AIR : palette.get(p.getX() & 15, p.getY() & 15, p.getZ() & 15);
    }

    public FluidState getFluidState(BlockPos p) {
        return getBlockState(p).getFluidState();
    }

    public @Nullable BlockEntity getBlockEntity(BlockPos p) {
        return null;
    }

    public int getHeight() {
        return blocks.level.getHeight();
    }

    public int getMinBuildHeight() {
        return blocks.level.getMinBuildHeight();
    }

    public void close() {
        var views = ACTIVE.get(blocks.level);
        if (views != null && views.remove(this) && views.isEmpty()) ACTIVE.remove(blocks.level);
        sections.clear();
        heights.clear();
        finishes.clear();
    }
}
