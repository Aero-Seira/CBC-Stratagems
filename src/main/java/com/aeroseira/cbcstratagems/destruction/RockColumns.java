package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.mixin.NavigatingMobsAccessor;
import com.aeroseira.cbcstratagems.mixin.SectionCountAccessor;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.material.Fluids;

/** One server-thread batch. Runs never cross a section, a replacement change or a caller's quantum. */
final class RockColumns {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState FALLING_WATER = Fluids.FLOWING_WATER.getFlowing(8, true).createLegacyBlock();
    private final BlastBlocks blocks;
    private final IgnitionTerrain view;
    private final Long2ByteOpenHashMap lightSources = new Long2ByteOpenHashMap();
    private long lightTick = Long.MIN_VALUE;
    private int lightRevision;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos adjacent = new BlockPos.MutableBlockPos();
    private final Reference2ByteOpenHashMap<BlockState> stateChanges = new Reference2ByteOpenHashMap<>();
    private static final class Batch {
        final int[] masks = new int[256], columns = new int[256];
        final BlockState[] original = new BlockState[4096];
        LevelChunk chunk;
        int baseY, count, size;
        BlockState replacement;
        boolean interior;
    }

    private final Long2ObjectOpenHashMap<Batch> dry = new Long2ObjectOpenHashMap<>(), wet = new Long2ObjectOpenHashMap<>();
    private final ArrayDeque<Batch> batches = new ArrayDeque<>();
    private final ArrayDeque<Batch> pool = new ArrayDeque<>();
    private final BitSet collisions = new BitSet(4096);
    private static final ClassValue<Boolean> DEFAULT_NAVIGATION = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("shouldRecomputePath", BlockPos.class).getDeclaringClass() == PathNavigation.class
                        && type.getMethod("getPath").getDeclaringClass() == PathNavigation.class;
            } catch (NoSuchMethodException ignored) {
                return false;
            }
        }
    };
    private final ArrayList<PathNavigation> paths = new ArrayList<>();
    private Batch recent;

    RockColumns(IgnitionTerrain view) {
        this.view = view;
        blocks = view.blocks;
    }

    // The default removal callback only removes block entities. Custom callbacks use Level.setBlock.
    private static final ClassValue<Boolean> SIMPLE = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            while (type != net.minecraft.world.level.block.state.BlockBehaviour.class) {
                try {
                    type.getDeclaredMethod("onRemove", BlockState.class, net.minecraft.world.level.Level.class,
                            BlockPos.class, BlockState.class, boolean.class);
                    return false;
                } catch (NoSuchMethodException ignored) {
                    type = type.getSuperclass();
                }
            }
            return true;
        }
    };

    static boolean simple(BlockState state) {
        return state.getClass() == BlockState.class && !state.hasBlockEntity() && SIMPLE.get(state.getBlock().getClass());
    }

    static boolean vanilla(BlockState state) {
        return state.getBlock().builtInRegistryHolder().key().location().getNamespace().equals("minecraft");
    }

    static boolean inertFace(BlastBlocks blocks, BlockState s, BlockPos pos) {
        Block block = s.getBlock();
        return vanilla(s) && (NuclearSurface.inertRock(s)
                || block instanceof RotatedPillarBlock && s.is(BlockTags.LOGS)
                || block.getClass() == Block.class && s.is(BlockTags.PLANKS))
                && simple(s) && !(block instanceof FallingBlock) && s.getFluidState().isEmpty()
                && !s.isSignalSource() && !s.hasAnalogOutputSignal() && s.isSolidRender(blocks.level, pos);
    }

    boolean enabled() {
        return !blocks.level.captureBlockSnapshots && !blocks.level.isDebug();
    }

    boolean canWrite(BlockState s) {
        return enabled() && simple(s);
    }

    private boolean stateChange(BlockState s) {
        byte flags = stateChanges.getByte(s);
        if (flags == 0) {
            flags = (byte) (1 | (PoiTypes.forState(s).isPresent() ? 2 : 0) | (vanilla(s) ? 0 : 4));
            stateChanges.put(s, flags);
        }
        return flags != 1;
    }

    private Batch queuedBatch(LevelChunk chunk, int x, int y, int z) {
        if (batches.isEmpty()) return null;
        int c = (z & 15) * 16 + (x & 15), bit = 1 << (y & 15);
        if (recent != null && recent.chunk == chunk && recent.baseY == (y & ~15)
                && (recent.masks[c] & bit) != 0) return recent;
        long key = SectionPos.asLong(chunk.getPos().x, y >> 4, chunk.getPos().z);
        var batch = dry.get(key);
        if (batch != null && (batch.masks[c] & bit) != 0) return batch;
        batch = wet.get(key);
        return batch != null && (batch.masks[c] & bit) != 0 ? batch : null;
    }

    boolean queued(LevelChunk chunk, int x, int y, int z) {
        return queuedBatch(chunk, x, y, z) != null;
    }

    boolean waterOverhead(LevelChunk chunk, int x, int y, int z) {
        var batch = queuedBatch(chunk, x, y + 1, z);
        if (batch != null) return batch.replacement == FALLING_WATER;
        var above = chunk.getBlockState(pos.set(x, y + 1, z));
        return above == FALLING_WATER || above.is(Blocks.WATER) && above.getFluidState().isSource();
    }

    void excavate(LevelChunk chunk, int x, int z, int first, int last, boolean flood, boolean coreInterior) {
        if (blocks.protectedChunk(x, z)) return;
        var target = flood ? FALLING_WATER : AIR;
        long key = SectionPos.asLong(chunk.getPos().x, first >> 4, chunk.getPos().z);
        var indexBySection = flood ? wet : dry;
        var batch = recent;
        if (batch == null || batch.chunk != chunk || batch.baseY != (first & ~15) || batch.replacement != target)
            batch = indexBySection.get(key);
        if (batch == null) {
            batch = pool.isEmpty() ? new Batch() : pool.removeFirst();
            batch.chunk = chunk;
            batch.baseY = first & ~15;
            batch.replacement = target;
            batch.interior = coreInterior;
            batches.addLast(batch);
            indexBySection.put(key, batch);
        }
        recent = batch;
        batch.interior &= coreInterior;
        int index = (z & 15) * 16 + (x & 15);
        int mask = (0xffff << (first & 15)) & (0xffff >>> (15 - (last & 15)));
        if (batch.masks[index] == 0) batch.columns[batch.count++] = index;
        batch.size += Integer.bitCount(mask & ~batch.masks[index]);
        batch.masks[index] |= mask;
        var section = chunk.getSection(chunk.getSectionIndex(first));
        for (int y = first; y <= last; y++)
            batch.original[index * 16 + (y & 15)] = section.getBlockState(x & 15, y & 15, z & 15);
    }

    boolean removeFragile(LevelChunk column, BlockPos p, BlockState state, ClearedBlocks cleared) {
        if (blocks.protectedChunk(p.getX(), p.getZ())) return false;
        var fluid = state.getFluidState();
        if (fluid.isEmpty() && canWrite(state)) {
            excavate(column, p.getX(), p.getZ(), p.getY(), p.getY(), false, false);
        } else {
            flush();
            if (column.getBlockState(p) != state) return false;
            if (!fluid.isEmpty()) {
                var target = fluid.createLegacyBlock();
                if (!blocks.replace(p, target)) return false;
                notifyReplacement(p, target);
                return true;
            }
            if (!blocks.clear(p, state)) return false;
        }
        cleared.add(p.getX(), p.getZ(), p.getY(), p.getY());
        return true;
    }

    void notifyAirBoundary(int x, int baseY, int z, int mask, Direction side) {
        var column = blocks.chunk(x, z);
        if (column == null) return;
        var neighbor = blocks.chunk(x + side.getStepX(), z + side.getStepZ());
        if (neighbor == null) return;
        for (int bits = mask; bits != 0; bits &= bits - 1) {
            pos.set(x, baseY + Integer.numberOfTrailingZeros(bits), z);
            adjacent.setWithOffset(pos, side);
            if (blocks.level.isOutsideBuildHeight(adjacent) || !column.getBlockState(pos).isAir()) continue;
            var state = neighbor.getBlockState(adjacent);
            if (!state.isAir() && !inertFace(blocks, state, adjacent)) blocks.notifyFace(pos.immutable(), side);
        }
    }

    void notifyReplacement(BlockPos p, BlockState target) {
        for (var side : BlastBlocks.FACES) notifyBoundary(p, side, target);
    }

    private void notifyBoundary(BlockPos source, Direction side, BlockState target) {
        var other = source.relative(side);
        if (blocks.level.isOutsideBuildHeight(other)) return;
        var chunk = blocks.chunk(other.getX(), other.getZ());
        if (chunk == null) return;
        var state = chunk.getBlockState(other);
        if (!state.isAir() && !inertFace(blocks, state, other)) blocks.notifyFace(source.immutable(), side, true, target);
    }

    private boolean wholeSection(Batch batch, LevelChunkSection section) {
        // Every queued cell is a distinct, live, non-air core cell whose own tile has already arrived.
        // Equality proves that no unvisited cell (including a later tile) can be lost.
        if (!batch.interior || batch.replacement != AIR || batch.size != ((SectionCountAccessor) section).cbcStratagems$nonEmptyBlockCount()
                || section.maybeHas(s -> s != AIR && (s.isAir() || !simple(s) || stateChange(s) || !TerrainTransmission.fixedResistance(s)
                    || s.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) < 0
                    || s.getBlock().getExplosionResistance() >= blocks.shieldThreshold))) return false;
        for (var p : batch.chunk.getBlockEntitiesPos()) if ((p.getY() & ~15) == batch.baseY) return false;
        return true;
    }

    private static final byte[] EMPTY_PALETTE = emptyPalette();

    private static byte[] emptyPalette() {
        var empty = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES);
        var buf = new FriendlyByteBuf(Unpooled.buffer(empty.getSerializedSize()));
        try {
            empty.write(buf);
            var bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            return bytes;
        } finally {
            buf.release();
        }
    }

    private static void resetToAir(LevelChunkSection section) {
        // Use the vanilla palette codec in place, preserving section, state container and biome identities.
        var buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(EMPTY_PALETTE));
        try {
            section.getStates().read(buf);
            section.recalcBlockCounts();
        } finally {
            buf.release();
        }
    }

    void flush() {
        if (batches.isEmpty()) return;
        recent = null;
        dry.clear();
        wet.clear();
        while (!batches.isEmpty()) {
            var batch = batches.removeFirst();
            commit(batch);
            batch.chunk = null;
            batch.count = batch.size = 0;
            if (pool.size() < 16) pool.addLast(batch);
        }
    }

    private void commit(Batch batch) {
        var chunk = batch.chunk;
        var replacement = batch.replacement;
        int baseY = batch.baseY, count = batch.count;
        int[] columns = batch.columns, masks = batch.masks;
        var section = chunk.getSection(blocks.level.getSectionIndex(baseY));
        // A callback during an earlier section commit may have replaced an admitted cell.
        // Check the live states before writing or proving that a palette can be reset.
        boolean ordinary = !enabled();
        BlockState lastChecked = null;
        for (int j = 0; j < count; j++) {
            int c = columns[j];
            for (int bits = masks[c]; bits != 0; bits &= bits - 1) {
                int h = Integer.numberOfTrailingZeros(bits);
                var live = section.getBlockState(c & 15, h, c >> 4);
                if (live != batch.original[c * 16 + h]) {
                    masks[c] &= ~(1 << h);
                    batch.size--;
                } else if (live != lastChecked) {
                    ordinary |= !simple(live);
                    lastChecked = live;
                }
            }
        }
        if (batch.size == 0) return;
        if (ordinary) {
            writeNormally(batch);
            return;
        }
        IgnitionTerrain.beforeBatch(chunk, baseY, columns, count, masks, replacement);
        // Sample the palette before removal, including emitters being cleared by this batch.
        var skySources = chunk.getSkyLightSources();
        boolean dark = skySources != null && batch.size > count && !nearLightSource(chunk, baseY);
        boolean whole = wholeSection(batch, section);
        if (whole && !LithiumListener.presentOn(section)) resetToAir(section);
        else {
            section.acquire();
            try {
                for (int j = 0; j < count; j++) {
                    int c = columns[j];
                    for (int bits = masks[c]; bits != 0; bits &= bits - 1)
                        section.setBlockState(c & 15, Integer.numberOfTrailingZeros(bits), c >> 4, replacement, false);
                }
            } finally {
                section.release();
            }
        }
        var source = blocks.level.getChunkSource();
        var lights = source.getLightEngine();
        int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ();
        if (section.hasOnlyAir()) lights.updateSectionStatus(pos.set(bx, baseY, bz), true);
        chunk.setUnsaved(true);
        var mobs = ((NavigatingMobsAccessor) blocks.level).cbcStratagems$navigatingMobs();
        boolean navigation = !mobs.isEmpty();
        boolean notifyReplacement = stateChange(replacement);
        for (int j = 0; j < count; j++) {
            int c = columns[j], x = c & 15, z = c >> 4, mask = masks[c];
            masks[c] = 0;
            if (mask == 0) continue;
            int oldSky = skySources == null ? 0 : skySources.getLowestSourceY(x, z);
            updateColumn(batch, x, z, mask);
            int sky = skySources == null ? 0 : skySources.getLowestSourceY(x, z);
            int first = Integer.numberOfTrailingZeros(mask), last = 31 - Integer.numberOfLeadingZeros(mask);
            boolean directSky = skySources != null && dark && sky <= baseY + first && oldSky > baseY + last
                    && last - first + 1 == Integer.bitCount(mask);
            boolean skyChecked = false;
            for (int bits = mask; bits != 0; bits &= bits - 1) {
                int h = Integer.numberOfTrailingZeros(bits), i = c * 16 + h;
                pos.set(bx + x, baseY + h, bz + z);
                var previous = batch.original[i];
                source.blockChanged(pos);
                blocks.level.getPathTypeCache().invalidate(pos);
                if (navigation && !previous.getCollisionShape(blocks.level, pos).isEmpty()) collisions.set(i);
                if ((!directSky || !skyChecked) && (previous.hasDynamicLightEmission()
                        || LightEngine.hasDifferentLightProperties(chunk, pos, previous, replacement))) {
                    lights.checkBlock(pos);
                    skyChecked = true;
                }
                if (notifyReplacement || stateChange(previous)) blocks.level.onBlockStateChange(pos, previous, replacement);
            }
        }
        if (!collisions.isEmpty()) invalidatePaths(mobs, bx, baseY, bz);
    }

    private static final class LithiumListener {
        private static final Class<?> TYPE = findType();

        private static Class<?> findType() {
            try {
                return Class.forName("net.caffeinemc.mods.lithium.common.block.BlockListeningSection",
                        false, RockColumns.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError absent) {
                return null;
            }
        }

        static boolean presentOn(LevelChunkSection section) {
            return TYPE != null && TYPE.isInstance(section);
        }
    }

    private void writeNormally(Batch batch) {
        int bx = batch.chunk.getPos().getMinBlockX(), bz = batch.chunk.getPos().getMinBlockZ();
        for (int j = 0; j < batch.count; j++) {
            int c = batch.columns[j];
            for (int bits = batch.masks[c]; bits != 0; bits &= bits - 1) {
                int h = Integer.numberOfTrailingZeros(bits);
                pos.set(bx + (c & 15), batch.baseY + h, bz + (c >> 4));
                var original = batch.original[c * 16 + h];
                if (batch.chunk.getBlockState(pos) != original) continue;
                if (batch.replacement == AIR) blocks.clear(pos, original);
                else blocks.replace(pos, batch.replacement);
            }
            batch.masks[c] = 0;
        }
    }

    private void invalidatePaths(Set<Mob> mobs, int bx, int baseY, int bz) {
        for (var mob : mobs) {
            var path = mob.getNavigation();
            if (DEFAULT_NAVIGATION.get(path.getClass())) {
                var route = path.getPath();
                if (route == null || route.isDone() || route.getNodeCount() == 0) continue;
                // Vanilla tests distance to the midpoint of the mob and its end node. The
                // closest cell center in this section bounds every changed position inside it.
                var end = route.getEndNode();
                pos.set(nearest((end.x + mob.getX()) * .5, bx), nearest((end.y + mob.getY()) * .5, baseY),
                        nearest((end.z + mob.getZ()) * .5, bz));
                if (path.shouldRecomputePath(pos)) paths.add(path);
                continue;
            }
            // A modded navigation predicate can depend on the precise changed position.
            for (int i = collisions.nextSetBit(0); i >= 0; i = collisions.nextSetBit(i + 1)) {
                pos.set(bx + ((i >> 4) & 15), baseY + (i & 15), bz + (i >> 8));
                if (path.shouldRecomputePath(pos)) {
                    paths.add(path);
                    break;
                }
            }
        }
        collisions.clear();
        for (var path : paths) path.recomputePath();
        paths.clear();
    }

    private static int nearest(double midpoint, int base) {
        return Math.clamp(net.minecraft.util.Mth.floor(midpoint), base, base + 15);
    }

    private boolean nearLightSource(LevelChunk chunk, int baseY) {
        long now = blocks.level.getGameTime();
        if (lightTick != now || lightRevision != view.levelWrites) {
            lightSources.clear();
            lightTick = now;
            lightRevision = view.levelWrites;
        }
        long key = SectionPos.asLong(chunk.getPos().x, baseY >> 4, chunk.getPos().z);
        byte cached = lightSources.get(key);
        if (cached == 0) {
            cached = (byte) (findLightSource(chunk, baseY) ? 2 : 1);
            lightSources.put(key, cached);
        }
        return cached == 2;
    }

    private boolean findLightSource(LevelChunk chunk, int baseY) {
        int cx = chunk.getPos().x, cz = chunk.getPos().z;
        int index = blocks.level.getSectionIndex(baseY);
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            var other = dx == 0 && dz == 0 ? chunk : blocks.level.getChunkSource().getChunkNow(cx + dx, cz + dz);
            if (other == null) return true;
            for (int i = Math.max(0, index - 1); i <= Math.min(index + 1, other.getSectionsCount() - 1); i++) {
                var section = other.getSection(i);
                if (!section.hasOnlyAir() && section.maybeHas(s -> !vanilla(s) || s.hasDynamicLightEmission()
                        || s.getLightEmission(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) > 0)) return true;
            }
        }
        return false;
    }

    private void updateColumn(Batch batch, int x, int z, int mask) {
        var chunk = batch.chunk;
        var replacement = batch.replacement;
        int baseY = batch.baseY;
        int top = baseY + 31 - Integer.numberOfLeadingZeros(mask);
        for (var entry : chunk.getHeightmaps()) {
            var map = entry.getValue();
            int previous = map.getHighestTaken(x, z);
            if ((previous & ~15) == baseY && (mask & 1 << (previous & 15)) != 0)
                map.update(x, previous, z, replacement);
            if (replacement != AIR && top > previous) map.update(x, top, z, replacement);
        }
        var sky = chunk.getSkyLightSources();
        if (sky == null) return;
        int edge = sky.getLowestSourceY(x, z);
        // Removing material can only lower the highest occluding edge. Falling water can add one.
        if (edge > baseY && edge <= baseY + 16 && (mask & 1 << (edge - baseY - 1)) != 0)
            sky.update(chunk, x, edge - 1, z);
        if (edge >= baseY && edge < baseY + 16 && (mask & 1 << (edge - baseY)) != 0)
            sky.update(chunk, x, edge, z);
        if (replacement != AIR) sky.update(chunk, x, top, z);
    }
}
