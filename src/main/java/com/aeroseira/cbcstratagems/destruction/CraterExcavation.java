package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.compat.cbc.CbcImpactWeathering;
import java.util.BitSet;
import java.util.SplittableRandom;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Trace against the intact terrain, then clear bottom-up and notify each exposed face once. */
final class CraterExcavation {
    private static final double STEP = .5;
    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));
    private static final float AIR_DECAY = .58f;
    private static final BlockState MISSING = Blocks.BEDROCK.defaultBlockState();

    private final BlastBlocks blocks;
    private final Vec3 center;
    private final double radius;
    private final double[] lobeAxisX = new double[3], lobeAxisY = new double[3], lobeAxisZ = new double[3];
    private final double[] lobePhase = new double[3];
    private final int x0, y0, z0, width, plane, origin;
    private final int[] offsets = new int[BlastBlocks.FACES.length];
    private final LevelChunk[] columns;
    private final int[] tops;
    // Each quadrant includes a face-neighbor halo for the targeted gap rays.
    private final double[] skyLimit = new double[4];
    private final BlockState[] states;
    // Zero means unvisited, AIR_DECAY is open air, +infinity is opaque to the core.
    private final float[] decay;
    private final BitSet stopped = new BitSet();
    @Nullable private final UnaryOperator<BlockState> weathering = CbcImpactWeathering.atIgnition();
    private final BitSet carved = new BitSet();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    CraterExcavation(BlastBlocks blocks, Vec3 center, double radius, long seed) {
        this.blocks = blocks;
        this.center = center;
        this.radius = radius;
        var shapeRng = new SplittableRandom(seed ^ 0x9e3779b97f4a7c15L);
        for (int k = 0; k < 3; k++) {
            double z = shapeRng.nextDouble(-1, 1);
            double phi = shapeRng.nextDouble(2 * Math.PI);
            double h = Math.sqrt(Math.max(0, 1 - z * z));
            lobeAxisX[k] = h * Math.cos(phi);
            lobeAxisY[k] = z;
            lobeAxisZ[k] = h * Math.sin(phi);
            lobePhase[k] = shapeRng.nextDouble(2 * Math.PI);
        }
        int reach = Mth.ceil(radius) + 2; // includes a halo for face and surface queries
        x0 = Mth.floor(center.x) - reach;
        y0 = Mth.floor(center.y) - reach;
        z0 = Mth.floor(center.z) - reach;
        width = 2 * reach + 1;
        plane = width * width;
        origin = (plane + width + 1) * reach;
        for (Direction face : BlastBlocks.FACES) {
            offsets[face.ordinal()] = face.getStepZ() * plane + face.getStepX() * width + face.getStepY();
        }
        columns = new LevelChunk[plane];
        tops = new int[plane];
        for (int z = 0; z < width; z++) {
            LevelChunk chunk = null;
            for (int x = 0; x < width; x++) {
                if (x == 0 || ((x0 + x) & 15) == 0) chunk = blocks.chunk(x0 + x, z0 + z);
                if (chunk == null || !blocks.hasLoadedNeighbors(x0 + x, z0 + z)) continue;
                int column = z * width + x;
                columns[column] = chunk;
                int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x0 + x, z0 + z);
                tops[column] = Mth.clamp(top - y0, -1, width - 1);
                double height = top + 2.0 - center.y;
                for (int q = 0; q < 4; q++) {
                    if (((q & 1) == 0 ? x <= reach + 1 : x >= reach - 1)
                            && ((q & 2) == 0 ? z <= reach + 1 : z >= reach - 1)) {
                        skyLimit[q] = Math.max(skyLimit[q], height);
                    }
                }
            }
        }
        states = new BlockState[plane * width];
        decay = new float[states.length];
    }

    int carve(@Nullable CanopySweep canopy) {
        double rotation = blocks.random.nextDouble(2 * Math.PI);
        boolean airburst = state(origin - 1).isAir();
        boolean groundContact = !airburst && (state(origin).isAir() || state(origin + 1).isAir());
        double spacing = groundContact ? .85 : 1.0;
        int count = Mth.ceil(4 * Math.PI * radius * radius / (spacing * spacing));
        double jitter = groundContact ? Math.min(.075, .9 / radius) : .16;
        // Keep a chip a few blocks deep even for a scaled 500kg crater.
        double rimCut = Math.min(.26 * radius, 3.5);
        double rimLoss = Math.min(.46, 6.0 / radius);
        double strongest = 0;
        for (int i = 0; i < count; i++) {
            double dy = 1 - 2 * (i + .5) / count;
            double horizontal = Math.sqrt(1 - dy * dy);
            double angle = rotation + i * GOLDEN_ANGLE;
            double dx = horizontal * Math.cos(angle);
            double dz = horizontal * Math.sin(angle);
            double lobe = directionalLobe(dx, dy, dz);
            double power = samplePower(lobe, jitter);
            strongest = Math.max(strongest, power);
            double limit = radius;
            // Narrow bites cluster along neighboring grazing rays, leaving attached teeth in soft rims.
            if (groundContact && Math.abs(dy) < .70) {
                double ripple = Math.sin(15 * dx + 8 * dz + lobePhase[0])
                        * Math.sin(6 * dx - 18 * dz + lobePhase[1]);
                double slope = Math.abs(dy) / .70;
                double bite = Math.max(0, .30 + .70 * ripple) * (1 - slope * slope);
                limit -= rimCut * bite;
                power *= (1 - rimLoss * bite) * (1 + .14 * lobe * (1 - slope * slope));
            }
            if (dy > 0) {
                int quadrant = (dx > 0 ? 1 : 0) | (dz > 0 ? 2 : 0);
                limit = Math.min(limit, skyLimit[quadrant] / dy);
            }
            trace(dx, dy, dz, power, limit, -1);
        }
        double maxSqr = radius * radius;
        // A ray may touch a voxel corner just inside Rc while its center lies outside.
        for (int i = carved.nextSetBit(0); i >= 0; i = carved.nextSetBit(i + 1)) {
            unpack(i);
            if (pos.distToCenterSqr(center) > maxSqr) carved.clear(i);
        }
        resolveSamplingGaps(strongest, airburst);
        if (groundContact) retainSoilSupports();
        for (int i = carved.nextSetBit(0); i >= 0; i = carved.nextSetBit(i + 1)) {
            unpack(i);
            // onRemove callbacks can replace a later planned block. Only clear the original state.
            var live = columns[i / width].getBlockState(pos);
            if (!IgnitionTerrain.sameState(live, states[i])
                    || !blocks.clear(pos, live)) carved.clear(i);
        }
        int changed = weatherSurvivors(maxSqr);
        for (int i = carved.nextSetBit(0); i >= 0; i = carved.nextSetBit(i + 1)) {
            unpack(i);
            if (canopy != null && !carved.get(i + 1) && (states[i].is(BlockTags.LOGS) || CanopySweep.foliage(states[i]))) {
                canopy.queueCoreContact(pos, radius * blocks.powerMultiplier);
            }
            for (Direction face : BlastBlocks.FACES) {
                if (!carved.get(i + offsets[face.ordinal()])) blocks.notifyFace(pos, face);
            }
        }
        return carved.cardinality() + changed;
    }

    private int weatherSurvivors(double maxSqr) {
        if (weathering == null) return 0;
        stopped.andNot(carved);
        int changed = 0;
        for (int i = stopped.nextSetBit(0); i >= 0; i = stopped.nextSetBit(i + 1)) {
            if (!besideCarved(i)) continue;
            unpack(i);
            BlockState original = states[i];
            if (pos.distToCenterSqr(center) > maxSqr || columns[i / width].getBlockState(pos) != original
                    || blocks.coreImmune(original, pos)) continue;
            BlockState result = weathering.apply(original);
            if (result != original && blocks.replace(pos, result)) {
                changed++;
                if (result.getBlock() instanceof FallingBlock falling) blocks.level.scheduleTick(pos, falling, 2);
            }
        }
        return changed;
    }

    private boolean besideCarved(int i) {
        for (int offset : offsets) if (carved.get(i + offset)) return true;
        return false;
    }

    /** Smooth low-frequency 3D directional lobe in [-1, 1] to break spherical symmetry organically. */
    private double directionalLobe(double dx, double dy, double dz) {
        double sum = 0;
        for (int k = 0; k < 3; k++) {
            double dot = dx * lobeAxisX[k] + dy * lobeAxisY[k] + dz * lobeAxisZ[k];
            sum += Math.sin((2.2 + k * 0.9) * dot + lobePhase[k]);
        }
        return sum / 3.0;
    }

    private double samplePower(double lobe, double jitterRange) {
        double shape = 1.0 + 0.16 * lobe;
        double jitter = 1 + jitterRange * (2 * blocks.random.nextDouble() - 1);
        return radius * 0.94 * shape * jitter * blocks.powerMultiplier;
    }

    private void resolveSamplingGaps(double strongest, boolean airburst) {
        if (airburst) repairThinShell();
        // Include original air when deciding whether all six faces are open. Enumerate
        // just the face neighbors of each contiguous vertical run in the excavation mask.
        var rim = new BitSet();
        for (int first = carved.nextSetBit(0); first >= 0;) {
            int end = carved.nextClearBit(first);
            rim.set(first - 1);
            rim.set(end);
            rim.set(first - width, end - width);
            rim.set(first + width, end + width);
            rim.set(first - plane, end - plane);
            rim.set(first + plane, end + plane);
            first = carved.nextSetBit(end);
        }
        rim.andNot(carved);
        for (int i = rim.nextSetBit(0); i >= 0; i = rim.nextSetBit(i + 1)) {
            if (!state(i).isAir() && state(i) != MISSING && isolated(i)) repair(i, strongest);
        }
    }

    // Shallow shots can pass beneath a surviving tooth from either side. Keep the original
    // dirt under a dirt roof: this preserves the ragged surface footprint and its attachment.
    private void retainSoilSupports() {
        for (int first = carved.nextSetBit(0); first >= 0;) {
            int end = carved.nextClearBit(first);
            if (state(end).is(BlockTags.DIRT)) {
                int y = end;
                while (y > first && states[y - 1].is(BlockTags.DIRT)) y--;
                carved.clear(y, end);
            }
            first = carved.nextSetBit(end);
        }
    }

    private void repairThinShell() {
        double maxSqr = radius * radius;
        for (int column = 0; column < columns.length; column++) {
            if (columns[column] == null) continue;
            double dx = x0 + column % width + .5 - center.x;
            double dz = z0 + column / width + .5 - center.z;
            double verticalSqr = maxSqr - dx * dx - dz * dz;
            if (verticalSqr < 0) continue;
            double span = Math.sqrt(verticalSqr);
            int base = column * width;
            int first = Mth.ceil(center.y - .5 - span) - y0;
            int last = Math.min(tops[column], Mth.floor(center.y - .5 + span) - y0);
            for (int i = base + first; i <= base + last; i++) {
                if (decay[i] == 0 && besideOpenRay(i) && !state(i).isAir() && thinShell(i)) repair(i, 0);
            }
        }
    }

    private void repair(int i, double power) {
        unpack(i);
        double dx = pos.getX() + .5 - center.x, dy = pos.getY() + .5 - center.y, dz = pos.getZ() + .5 - center.z;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance == 0 || distance > radius) return;
        double ux = dx / distance, uy = dy / distance, uz = dz / distance;
        trace(ux, uy, uz, power > 0 ? power : samplePower(directionalLobe(ux, uy, uz), .16), distance, i);
    }

    private boolean isolated(int i) {
        for (int offset : offsets) {
            if (!carved.get(i + offset) && !state(i + offset).isAir()) return false;
        }
        return true;
    }

    private boolean thinShell(int i) {
        return (state(i - 1).isAir() && state(i + 1).isAir())
                || (state(i - width).isAir() && state(i + width).isAir())
                || (state(i - plane).isAir() && state(i + plane).isAir());
    }

    private boolean besideOpenRay(int i) {
        for (int offset : offsets) {
            if (decay[i + offset] == AIR_DECAY) return true;
        }
        return false;
    }

    private void trace(double dx, double dy, double dz, double power, double limit, int gap) {
        double deltaX = Math.abs(1 / dx), deltaY = Math.abs(1 / dy), deltaZ = Math.abs(1 / dz);
        double nextX = firstFace(center.x, dx), nextY = firstFace(center.y, dy), nextZ = firstFace(center.z, dz);
        int strideX = dx < 0 ? -width : width, strideY = dy < 0 ? -1 : 1, strideZ = dz < 0 ? -plane : plane;
        int i = origin;
        for (double t = 0; t < limit;) {
            double end = Math.min(limit, Math.min(nextX, Math.min(nextY, nextZ)));
            if (end > t) {
                float cost = decay[i];
                if (cost == 0) cost = sampleDecay(i);
                // Clipping a voxel corner cannot fracture armor on an arbitrarily short chord.
                if (power <= cost * (STEP / 2)) {
                    if (cost != AIR_DECAY && Float.isFinite(cost) && (gap < 0 || gap == i)) stopped.set(i);
                    break;
                }
                double spent = cost * (end - t);
                if (power <= spent) {
                    // Attenuation is constant within a voxel. At exhaustion, preserve the
                    // historical first half-block sample that decides whether this voxel breaks.
                    double first = Math.min(end, (Math.floor(t / STEP) + 1) * STEP);
                    if (cost != AIR_DECAY && (gap < 0 || gap == i)) {
                        if (power > cost * (first - t)) carved.set(i);
                        else stopped.set(i);
                    }
                    break;
                }
                power -= spent;
                if (cost != AIR_DECAY && (gap < 0 || gap == i)) carved.set(i);
            }
            // Simultaneous crossings advance every affected axis.
            if (end == nextX) { i += strideX; nextX += deltaX; }
            if (end == nextY) { i += strideY; nextY += deltaY; }
            if (end == nextZ) { i += strideZ; nextZ += deltaZ; }
            t = end;
        }
    }

    private static double firstFace(double coordinate, double direction) {
        if (direction == 0) return Double.POSITIVE_INFINITY;
        double fraction = coordinate - Mth.floor(coordinate);
        return direction < 0 ? -fraction / direction : (1 - fraction) / direction;
    }

    private float sampleDecay(int i) {
        BlockState state = state(i);
        if (state == MISSING) return decay[i] = Float.POSITIVE_INFINITY;
        if (state.isAir() && state.getFluidState().isEmpty()) return decay[i] = AIR_DECAY;
        unpack(i);
        if (TerrainTransmission.fluidOnly(state)) {
            if (blocks.immune(state, pos, 0)) return decay[i] = Float.POSITIVE_INFINITY;
            return decay[i] = state.getFluidState().is(FluidTags.LAVA) ? 1.20f : 1.0f;
        }
        float resistance = state.getExplosionResistance(blocks.level, pos, blocks.context);
        if (blocks.immune(state, pos, resistance)) return decay[i] = Float.POSITIVE_INFINITY;

        // Material-sensitive attenuation closer to vanilla/CBC explosions: soft soils excavate deep
        // while stone, metal and fortified masonry resist heavily and form jagged ledges.
        float material = Math.max(0, resistance) + .3f;
        float solidCost = .39f + .28f * material;
        for (int offset : offsets) {
            if (state(i + offset).isAir()) {
                solidCost = .17f + .21f * material;
                break;
            }
        }
        return decay[i] = AIR_DECAY + solidCost;
    }

    private BlockState state(int i) {
        if (states[i] == null) {
            unpack(i);
            var chunk = columns[i / width];
            states[i] = chunk == null || blocks.level.isOutsideBuildHeight(pos) ? MISSING : chunk.getBlockState(pos);
        }
        return states[i];
    }

    private void unpack(int i) {
        int column = i / width;
        pos.set(x0 + column % width, y0 + i % width, z0 + column / width);
    }
}
