package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

/** Conventional surface-column scan for a spherical shell, including its upper and lower caps. */
@EventBusSubscriber(modid = CBCStratagems.MOD_ID)
public final class SurfaceWave {
    private enum Fragility { NONE, FRAGILE, NUCLEAR_ONLY }

    private static volatile ConcurrentHashMap<BlockState, Fragility> fragilityCache = new ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        // A worker finishing an older lookup can only populate the retired map.
        if (event.shouldUpdateStaticData()) fragilityCache = new ConcurrentHashMap<>();
    }

    private final BlastBlocks blocks;
    private final Vec3 center;
    private final double radius, waveOuter, inner, outer;
    private final int lastZ;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int z, x, lastX, y, bottom;
    private final IgnitionTerrain ignition;
    private final CanopySweep canopy;
    private final long seed;
    private boolean scanning, done;
    private double horizontalSqr;

    SurfaceWave(CanopySweep canopy, Vec3 center, double radius, double waveOuter, double inner, double outer, long seed) {
        this.ignition = canopy.terrain;
        this.canopy = canopy;
        this.seed = seed;
        this.blocks = ignition.blocks;
        this.center = center;
        this.radius = radius;
        this.waveOuter = waveOuter;
        this.inner = inner;
        this.outer = outer;
        this.z = Mth.ceil(center.z - .5 - outer);
        this.lastZ = Mth.floor(center.z - .5 + outer);
        startRow();
    }

    private void startRow() {
        double dz = z + .5 - center.z;
        double span = Math.sqrt(Math.max(0, outer * outer - dz * dz));
        x = Mth.ceil(center.x - .5 - span);
        lastX = Mth.floor(center.x - .5 + span);
    }

    StrikeDestructionTask.Work advance(int editLimit, int probeLimit) {
        int probes = 0;
        int edits = 0;
        while (!done && probes < probeLimit && edits < editLimit) {
            if ((probes & 31) == 0 && System.nanoTime() >= blocks.terrainDeadline) break;
            probes++;
            if (canopy.pending()) {
                if (canopy.advance()) edits++;
                continue;
            }
            if (scanning) {
                if (inspect()) edits++;
                if (--y < bottom) {
                    scanning = false;
                    x++;
                }
                continue;
            }
            if (x > lastX) {
                if (++z > lastZ) done = true;
                else startRow();
                continue;
            }
            startColumn();
            if (!scanning) x++;
        }
        return new StrikeDestructionTask.Work(edits, probes);
    }

    private void startColumn() {
        var chunk = ignition.chunk(x, z);
        if (chunk == null || !blocks.hasLoadedNeighbors(x, z)) return;
        double dx = x + .5 - center.x, dz = z + .5 - center.z;
        horizontalSqr = dx * dx + dz * dz;
        double extent = Math.sqrt(Math.max(0, outer * outer - horizontalSqr));
        int surface = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int top = ignition.top(chunk, x, z);
        y = Math.min(top, Mth.floor(center.y - .5 + extent));
        bottom = Math.max(blocks.level.getMinBuildHeight(), Mth.ceil(center.y - .5 - extent));
        if (y < bottom) return;
        // Only natural ground can stop the lower hemisphere. A roof may raise both heightmaps.
        if (naturalTerrain(ignition.getBlockState(pos.set(x, surface, z)))) {
            bottom = Math.max(bottom, surface - 2);
        } else if (surface > y) {
            // Look for ground beneath a roof above the shell before visiting any buried cells.
            y = surface;
        }

        // Drop the inner vertical interval when there is no lower cap to visit. Otherwise scan
        // through it for natural terrain so that the lower cap cannot reopen a buried cave.
        if (inner != radius && horizontalSqr <= inner * inner) {
            double gap = Math.sqrt(inner * inner - horizontalSqr);
            if (bottom + .5 >= center.y - gap) bottom = Math.max(bottom, Mth.floor(center.y - .5 + gap) + 1);
        }
        scanning = y >= bottom;
    }

    private boolean inspect() {
        pos.set(x, y, z);
        // A column can resume in a later tick after its chunk has unloaded.
        var chunk = ignition.chunk(x, z);
        if (chunk == null || !blocks.hasLoadedNeighbors(x, z)) {
            bottom = y;
            return false;
        }
        if (chunk.getSection(blocks.level.getSectionIndex(y)).hasOnlyAir()) {
            y &= ~15; // advance() moves to the previous section on its next probe
            return false;
        }
        BlockState state = chunk.getBlockState(pos);
        if (state.isAir()) return false;
        if (naturalTerrain(state)) {
            // A CBC-weathered roof can now be stone. Only original ground bounds the lower cap.
            if (naturalTerrain(ignition.getBlockState(pos))) bottom = Math.max(bottom, y - 2);
            return false;
        }
        double dy = y + .5 - center.y;
        double distance = Math.sqrt(horizontalSqr + dy * dy);
        boolean foliage = CanopySweep.foliage(state);
        // The first conventional shell also strips exposed foliage left between core rays.
        if (distance > outer || distance <= inner && !(foliage && inner == radius)) return false;
        if (!ignition.matches(pos, state, ignition.getBlockState(pos))) return false;
        float resistance = state.getExplosionResistance(blocks.level, pos, blocks.context);
        if (blocks.immune(state, pos, resistance)) return false;
        if (!conventionalContact(state, distance, resistance, foliage)) return false;
        double allowance = radius * blocks.powerMultiplier;
        if (foliage) {
            if (!ignition.rays.reaches(pos, allowance)) return false;
            if (!NuclearSurface.vaporize(blocks, pos, state)) return false;
            canopy.above(pos, allowance);
            return true;
        }
        if (!blocks.clear(pos, state)) return false;
        for (var face : BlastBlocks.FACES) blocks.notifyFace(pos, face);
        return true;
    }

    private boolean conventionalContact(BlockState state, double distance, float resistance, boolean foliage) {
        double dist = foliage ? Math.sqrt(horizontalSqr) : distance;
        double span = Math.max(1e-6, waveOuter - radius);
        double band = (dist - radius) / span;
        double chance;
        if (fragile(state)) {
            double t = Mth.clamp((band - .65) / .35, 0, 1);
            chance = 1 - t * t * (3 - 2 * t);
        } else if (band < .65 && weakStructure(state, resistance)) {
            chance = .9 * (1 - band / .65);
        } else return false;
        if (!foliage) return blocks.random.nextDouble() < chance;
        long hash = Mth.getSeed(x >> 2, 0, z >> 2) ^ seed;
        hash = (hash ^ (hash >>> 30)) * 0xbf58476d1ce4e5b9L;
        return (hash >>> 11) * 0x1.0p-53 < chance;
    }

    static boolean naturalTerrain(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL);
    }

    static boolean fragile(BlockState state) {
        return fragility(state) == Fragility.FRAGILE;
    }

    static boolean nuclearFragile(BlockState state) {
        return fragility(state) != Fragility.NONE;
    }

    private static Fragility fragility(BlockState state) {
        var cache = fragilityCache;
        var known = cache.get(state);
        return known != null ? known : cache.computeIfAbsent(state, SurfaceWave::classifyFragility);
    }

    private static Fragility classifyFragility(BlockState state) {
        if (state.isAir() || NuclearSurface.geology(state) || NuclearSurface.softSoil(state)) return Fragility.NONE;
        if (fragileByTagOrType(state)) return Fragility.FRAGILE;
        if (state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW)) return Fragility.NUCLEAR_ONLY;

        Block block = state.getBlock();
        // Vanilla cactus and carpets retain the occlusion flag despite their partial shapes in 1.21.1.
        if (state.canOcclude() && block != Blocks.CACTUS
                && !(block instanceof CarpetBlock && RockColumns.vanilla(state))) return Fragility.NONE;
        float hardness = block.defaultDestroyTime();
        float resistance = block.getExplosionResistance();
        if (hardness >= 0f && hardness < 0.5f && resistance >= 0f && resistance < 0.5f
                && state.getFluidState().isEmpty() && !state.hasBlockEntity()
                && !state.is(BlockTags.SAPLINGS) && !state.is(BlockTags.LOGS) && !state.is(BlockTags.PLANKS)
                && !state.is(BlockTags.BEDS) && PoiTypes.forState(state).isEmpty()) return Fragility.FRAGILE;
        return Fragility.NONE;
    }

    static boolean fragileByTagOrType(BlockState state) {
        Block block = state.getBlock();
        return state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES) || state.is(BlockTags.ICE)
                || CanopySweep.foliage(state) || state.is(BlockTags.FLOWERS) || state.is(BlockTags.CROPS)
                || state.is(Blocks.SNOW)
                || (block instanceof BushBlock && !state.is(BlockTags.SAPLINGS))
                || block instanceof LanternBlock || block instanceof BaseTorchBlock;
    }

    private boolean weakStructure(BlockState state, float resistance) {
        return state.is(BlockTags.SAPLINGS) || state.is(BlockTags.FENCES) || state.is(Tags.Blocks.FENCE_GATES) || state.is(BlockTags.WOODEN_DOORS)
                || state.is(BlockTags.WOODEN_TRAPDOORS) || state.is(BlockTags.BANNERS) || state.is(BlockTags.WOOL_CARPETS)
                || state.is(Blocks.HAY_BLOCK) || (resistance < 1 && state.getFluidState().isEmpty()
                && !state.isCollisionShapeFullBlock(blocks.level, pos));
    }

    boolean finished() { return done; }
}
