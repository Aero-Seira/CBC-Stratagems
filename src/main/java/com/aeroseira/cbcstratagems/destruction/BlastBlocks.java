package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/** All block reads start with an immediately available FULL chunk. */
@EventBusSubscriber(modid = CBCStratagems.MOD_ID)
public final class BlastBlocks {
    static final Direction[] FACES = Direction.values();
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    // Container onRemove and support-loss callbacks can spawn items outside Block.getDrops.
    // Scope this limit to the synchronous edit, including nested strikes and integrated servers.
    private static final ThreadLocal<BlastBlocks> EDITING = new ThreadLocal<>();
    private final Long2ByteOpenHashMap chunkPermissions = new Long2ByteOpenHashMap();
    final ServerLevel level;
    long terrainDeadline = Long.MAX_VALUE;
    int waterBudgetRemaining = Integer.MAX_VALUE;
    private final it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap<BlockState> coreShields =
            new it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap<>();
    final double powerMultiplier = ModConfigs.destructionPowerMultiplier();
    final double shieldThreshold = ModConfigs.SHIELD_RESISTANCE_THRESHOLD.get();
    final boolean entityShielding = ModConfigs.ENTITY_DAMAGE_SHIELDING.get();
    final Explosion context;
    final SplittableRandom random;
    private final double dropChance;
    private int remainingStacks;
    private boolean allowDrops;

    BlastBlocks(ServerLevel level, Explosion context, SplittableRandom random, double dropChance, int cap) {
        this.level = level;
        this.context = context;
        this.random = random;
        this.dropChance = dropChance;
        this.remainingStacks = cap;
    }

    @Nullable LevelChunk chunk(int x, int z) {
        return level.getChunkSource().getChunkNow(x >> 4, z >> 4);
    }

    // Direct callbacks (including redstone and paired blocks) may inspect adjacent cells.
    boolean hasLoadedNeighbors(int x, int z) {
        // The caller has already retrieved the column's full chunk.
        if ((x & 15) > 0 && (x & 15) < 15 && (z & 15) > 0 && (z & 15) < 15) return true;
        return chunk(x - 1, z - 1) != null && chunk(x + 1, z - 1) != null
                && chunk(x - 1, z + 1) != null && chunk(x + 1, z + 1) != null;
    }

    boolean startCanceled() {
        return EventHooks.onExplosionStart(level, context);
    }

    // Claims filter Explosion#getToBlow in Detonate. Probe once per touched chunk,
    // sharing the original explosion source and position across all delayed phases.
    boolean protectedChunk(int x, int z) {
        long key = ChunkPos.asLong(x >> 4, z >> 4);
        byte permission = chunkPermissions.get(key);
        if (permission == 0) {
            var sample = new BlockPos(x, net.minecraft.util.Mth.floor(context.center().y), z);
            var affected = context.getToBlow();
            affected.add(sample);
            try {
                EventHooks.onExplosionDetonate(level, context, new ArrayList<>(), 2 * context.radius());
                permission = (byte) (affected.contains(sample) ? 1 : 2);
                chunkPermissions.put(key, permission);
            } finally {
                affected.clear();
            }
        }
        return permission == 2;
    }

    boolean immune(BlockState state, BlockPos pos, float resistance) {
        return protectedChunk(pos.getX(), pos.getZ()) || resistance >= shieldThreshold || state.getDestroySpeed(level, pos) < 0;
    }

    boolean coreImmune(BlockState state, BlockPos pos) {
        if (state.getDestroySpeed(level, pos) < 0) return true;
        if (TerrainTransmission.fluidOnly(state)) return false;
        byte shield = coreShields.getByte(state);
        if (shield == 0) {
            // Static resistance is a block property. Only a contextual override needs the live position.
            shield = TerrainTransmission.fixedResistance(state)
                    ? (byte) (state.getBlock().getExplosionResistance() >= shieldThreshold ? 2 : 1) : 3;
            coreShields.put(state, shield);
        }
        return shield == 2 || shield == 3 && state.getExplosionResistance(level, pos, context) >= shieldThreshold;
    }

    boolean clear(BlockPos pos, BlockState state) {
        if (protectedChunk(pos.getX(), pos.getZ())) return false;
        allowDrops = remainingStacks > 0 && random.nextDouble() < dropChance;
        try {
            List<ItemStack> loot = allowDrops ? Block.getDrops(state, level, pos,
                    state.hasBlockEntity() ? level.getBlockEntity(pos) : null) : List.of();
            if (!level.setBlock(pos, AIR, FLAGS)) return false;
            for (var stack : loot) {
                if (remainingStacks == 0) break;
                Block.popResource(level, pos, stack);
            }
            return true;
        } finally {
            allowDrops = false;
        }
    }

    boolean replace(BlockPos pos, BlockState replacement) {
        return !protectedChunk(pos.getX(), pos.getZ()) && level.setBlock(pos, replacement, FLAGS);
    }

    void notifyFace(BlockPos cleared, Direction direction) {
        notifyFace(cleared, direction, true);
    }

    void notifyFace(BlockPos cleared, Direction direction, boolean wakeFluid) {
        notifyFace(cleared, direction, wakeFluid, AIR);
    }

    void notifyFace(BlockPos cleared, Direction direction, boolean wakeFluid, BlockState replacement) {
        BlockPos pos = cleared.relative(direction);
        if (level.isOutsideBuildHeight(pos)) return;
        var chunk = chunk(pos.getX(), pos.getZ());
        if (chunk == null || protectedChunk(pos.getX(), pos.getZ()) || !hasLoadedNeighbors(pos.getX(), pos.getZ())) return;
        BlockState state = chunk.getBlockState(pos);
        if (state.isAir()) return;
        level.neighborShapeChanged(direction.getOpposite(), replacement, pos, cleared, FLAGS | Block.UPDATE_SUPPRESS_DROPS, 0);
        level.neighborChanged(pos, replacement.getBlock(), cleared);
        var fluid = state.getFluidState();
        if (wakeFluid && !fluid.isEmpty())
            level.scheduleTick(pos, fluid.getType(), fluid.getType().getTickDelay(level));
    }

    interface DropScope extends AutoCloseable {
        @Override
        void close();
    }

    DropScope limitDrops() {
        var previous = EDITING.get();
        EDITING.set(this);
        return () -> {
            if (previous == null) EDITING.remove();
            else EDITING.set(previous);
        };
    }

    @SubscribeEvent
    public static void onItemSpawn(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof ItemEntity) || event.loadedFromDisk()) return;
        var edits = EDITING.get();
        if (edits == null || edits.level != event.getLevel()) return;
        if (!edits.allowDrops || edits.remainingStacks == 0) event.setCanceled(true);
        else edits.remainingStacks--;
    }
}
