// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.Queue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Four-by-four work tiles, ordered by Euclidean radius. A tile consumes its final column runs exactly once. */
final class NuclearCrater {
    interface Contact {
        void hit(int x, int y, int z, double power, boolean excavation);
    }

    private final IgnitionTerrain view;
    private final BlastBlocks blocks;
    private final Vec3 center;
    private final CraterProfile profile;
    private final TerrainTransmission rays;
    private final CanopySweep canopy;
    private final RockColumns writer;
    private final ThermalFlash flash;
    private final Contact contact;
    private final BlastSurfaces surfaces;
    private final Queue<Tile> arrivals;
    private final boolean airburst;
    private final int[] columnsByArrival;
    private final CraterRings rings;
    private CraterPlanner planner;
    private final Long2ObjectLinkedOpenHashMap<BitSet> faces = new Long2ObjectLinkedOpenHashMap<>();
    private final ClearedBlocks removed;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos adjacent = new BlockPos.MutableBlockPos();
    private final int originX, originZ;
    private Tile active;
    private CraterPlanner.Column column;
    private int cursor, remainingColumns, pendingCore, runIndex, y;
    private boolean touched, waitingForPlan;
    private boolean crownContact, columnChanged, coreEdge;
    private final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet shoreline =
            new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();
    private final it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue deferredWater = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
    private double radiusSum;
    private int contacts;

    private record Tile(int x, int z, int due, int ringSquared, int columns) {}

    NuclearCrater(
            IgnitionTerrain view,
            Vec3 center,
            CraterProfile profile,
            ThermalFlash flash,
            Contact contact,
            BlastSurfaces surfaces) {
        this.view = view;
        this.blocks = view.blocks;
        this.center = center;
        this.profile = profile;
        this.flash = flash;
        this.contact = contact;
        this.surfaces = surfaces;
        this.rays = view.rays;
        canopy = new CanopySweep(view);
        writer = new RockColumns(view);
        removed = view.trackClears();
        flash.collectSurfaces(p -> mark(p.getX(), p.getZ(), p.getY(), p.getY()));
        var source = BlockPos.containing(center);
        originX = source.getX() - 2;
        originZ = source.getZ() - 2;
        var sourceChunk = view.chunk(source.getX(), source.getZ());
        airburst = sourceChunk == null || center.y > view.top(sourceChunk, source.getX(), source.getZ()) + 1;
        arrivals = airburst ? new PriorityQueue<>(Comparator.comparingInt(Tile::due).thenComparingInt(Tile::ringSquared))
                : new ArrayDeque<>();
        columnsByArrival = airburst ? new int[profile.arrival(profile.sustainedRange) + 1] : null;
        rings = new CraterRings((airburst ? profile.sustainedRange : profile.range * 1.054) + 4);
        planner = new CraterPlanner(view, center, profile, buriedAt(source));
    }

    private boolean buriedAt(BlockPos source) {
        if (!NuclearSurface.natural(view.getBlockState(source.above()))
                || !NuclearSurface.natural(view.getBlockState(source.above(2)))) return false;
        // A hit on the exposed side of a spire can resolve just inside the rock voxel.
        for (var side : Direction.Plane.HORIZONTAL) {
            var neighbor = source.relative(side);
            int x = neighbor.getX(), z = neighbor.getZ();
            var chunk = view.chunk(x, z);
            if (chunk != null && view.top(chunk, x, z) < source.getY()) return false;
        }
        return true;
    }

    private void discover() {
        int x = originX + 4 * rings.x(), z = originZ + 4 * rings.z();
        if (airburst) {
            discoverAirburst(x, z);
        } else {
            planner.request(x, z);
            if ((x & 15) > 12) planner.request(x + 3, z);
            if ((z & 15) > 12) {
                planner.request(x, z + 3);
                if ((x & 15) > 12) planner.request(x + 3, z + 3);
            }
            enqueue(x, z, profile.arrival(4 * Math.sqrt(rings.squared())), 0xffff);
        }
        rings.advance();
    }

    private void discoverAirburst(int x, int z) {
        // Split a tile only where its original column tops have different arrival ticks.
        int first = columnsByArrival.length, last = -1;
        for (int i = 0; i < 16; i++) {
            int cx = x + (i & 3), cz = z + (i >> 2);
            var chunk = view.chunk(cx, cz);
            if (chunk == null) continue;
            int top = view.top(chunk, cx, cz);
            if (top < view.getMinBuildHeight()) continue;
            double radius = Math.hypot(cx + .5 - center.x, cz + .5 - center.z);
            double drop = Math.max(0, center.y - (top + .5));
            double distance = Math.hypot(radius, drop);
            if (distance >= profile.sustainedRange) continue;
            int due = profile.arrival(distance);
            columnsByArrival[due] |= 1 << i;
            first = Math.min(first, due);
            last = Math.max(last, due);
            planner.request(cx, cz);
        }
        for (int due = first; due <= last; due++) {
            if (columnsByArrival[due] == 0) continue;
            enqueue(x, z, due, columnsByArrival[due]);
            columnsByArrival[due] = 0;
        }
    }

    private void enqueue(int x, int z, int due, int columns) {
        arrivals.add(new Tile(x, z, due, rings.squared(), columns));
        if (nearCore(rings.squared())) pendingCore++;
    }

    private boolean nearCore(int ringSquared) {
        return 16.0 * ringSquared <= (profile.core + 4) * (profile.core + 4);
    }

    private boolean canDiscover(int age) {
        if (!rings.hasNext() || !airburst && arrivals.size() >= 128) return false;
        double radius = 4 * Math.sqrt(rings.squared());
        // An airborne target in the nearest corner can precede both the tile center and earlier, lower tiles.
        return profile.arrival(airburst ? Math.max(0, radius - 4) : radius) <= age + 3;
    }

    boolean ready(int age) {
        if (carved()) return false;
        if (canopy.pending() || planner.hasWork() || canDiscover(age)) return true;
        if (waitingForPlan && blocks.terrainDeadline != Long.MAX_VALUE) return false;
        return active != null || !arrivals.isEmpty() && arrivals.element().due <= age;
    }

    boolean coreComplete() {
        // Any tile that intersects the core has its center within four blocks of the circle.
        return pendingCore == 0 && (!rings.hasNext() || !nearCore(rings.squared()));
    }

    boolean carved() {
        if (active != null || rings.hasNext() || !arrivals.isEmpty() || canopy.pending()) return false;
        planner = null;
        return true;
    }

    void emitFront(int age) {
        if (contacts > 0 && !blocks.level.players().isEmpty()) {
            double radius = radiusSum / contacts;
            BlastParticles.front(view, center, radius, airburst ? profile.sustainedRange : profile.range,
                    airburst ? profile.frontAt(age) : Double.POSITIVE_INFINITY,
                    (blocks.level.getGameTime() * .381966) % 1);
        }
        contacts = 0;
        radiusSum = 0;
    }

    StrikeDestructionTask.Work advance(int age, int editLimit, int probeLimit) {
        int edits = 0, probes = 0;
        if (carved()) return new StrikeDestructionTask.Work(0, 0);
        probes = wakeShoreline(Math.min(32, probeLimit));
        while (edits < editLimit && probes < probeLimit && System.nanoTime() < blocks.terrainDeadline) {
            probes++;
            if (canopy.pending()) {
                var work = canopy.advance(writer, removed, editLimit - edits, probeLimit - probes + 1);
                edits += work.edits();
                probes += work.probes() - 1;
                continue;
            }
            if (active == null || waitingForPlan) {
                if (canDiscover(age)) discover();
                if (planner.step()) waitingForPlan = false;
                if (active == null) {
                    if (arrivals.isEmpty() || arrivals.element().due > age) {
                        if (planner.hasWork() || canDiscover(age)) continue;
                        break;
                    }
                    active = arrivals.remove();
                    remainingColumns = active.columns;
                    cursor = Integer.numberOfTrailingZeros(remainingColumns);
                    touched = false;
                }
            }
            int x = active.x + (cursor & 3), z = active.z + (cursor >> 2);
            var chunk = view.chunk(x, z);
            if (chunk == null || !blocks.hasLoadedNeighbors(x, z)) {
                nextColumn();
                continue;
            }
            if (column == null) {
                var plan = planner.plan(x, z);
                if (plan == null) {
                    waitingForPlan = !planner.step();
                    if (waitingForPlan) break;
                    continue;
                }
                waitingForPlan = false;
                column = plan[(z & 15) * 16 + (x & 15)];
                if (column == null) {
                    nextColumn();
                    continue;
                }
                if (cursor == 5 && !blocks.entityShielding) {
                    writer.flush();
                    int surface = Mth.clamp(Mth.floor(center.y), column.h0(), Math.max(column.top(), column.h0()));
                    if (surface >= view.getMinBuildHeight()) contactAt(x, surface, z, false);
                }
                coreEdge = Math.hypot(x + .5 - center.x, z + .5 - center.z) > profile.core - 1;
                columnChanged = false;
                runIndex = 0;
                crownContact = false;
                y = Integer.MAX_VALUE;
            }
            var runs = column.runs();
            if (runIndex < runs.length && y < runs[runIndex].low()) {
                runIndex++;
                crownContact = false;
                y = Integer.MAX_VALUE;
            }
            if (runIndex == runs.length) {
                if (columnChanged && (cursor == 5 || cursor == 0) && surfaces != null) {
                    writer.flush();
                    surfaces.commit(x, z, column.top(), 255);
                }
                nextColumn();
                continue;
            }
            var run = runs[runIndex];
            int high = Math.min(y, run.high());
            y = high - 1;
            var state = chunk.getBlockState(pos.set(x, high, z));
            boolean core = run.core(), terrain = high <= column.h0() || column.cavity();
            if (writer.queued(chunk, x, high, z) || state.isAir()) continue;
            // A contextual callback can consult previous columns or edit another cell.
            if (!RockColumns.vanilla(state) || !writer.canWrite(state)) {
                writer.flush();
                state = chunk.getBlockState(pos);
            }
            var original = core ? null : view.palette(chunk, high >> 4);
            if (!core && (original == null || !view.matches(pos, state, original.get(x & 15, high & 15, z & 15)))) continue;
            boolean transmitted = run.transmitted() && view.topologyRevision == 0;
            if (!eligible(run, transmitted, state, terrain)) continue;
            boolean flood = !core && terrain && column.floodedBed() && run.rock() && NuclearSurface.inertRock(state)
                    && writer.waterOverhead(chunk, x, high, z);
            int low = high;
            boolean residentFluid = !core && !state.getFluidState().isEmpty();
            if (writer.canWrite(state) && (core || state.getFluidState().isEmpty())) {
                int n = Math.min(editLimit - edits, probeLimit - probes + 1);
                var section = chunk.getSection(blocks.level.getSectionIndex(high));
                boolean uniform = (core || terrain && transmitted) && TerrainTransmission.fixedResistance(state);
                while (low > run.low() && high - low + 1 < n) {
                    int h = low - 1;
                    var next = section.getBlockState(x & 15, h & 15, z & 15);
                    if (next.isAir() || !writer.canWrite(next) || writer.queued(chunk, x, h, z)
                            || !core && !next.getFluidState().isEmpty() || flood && !NuclearSurface.inertRock(next)) break;
                    pos.set(x, h, z);
                    if (!core && !view.matches(pos, next, original.get(x & 15, h & 15, z & 15))) break;
                    if (!(uniform && next == state) && !eligible(run, transmitted, next, terrain)) break;
                    low = h;
                }
                writer.excavate(chunk, x, z, low, high, flood, core && interiorSection(x, high, z));
                y = low - 1;
            } else {
                writer.flush();
                pos.set(x, high, z);
                if (!core && !state.getFluidState().isEmpty()) {
                    var replacement = state.getFluidState().createLegacyBlock();
                    if (!blocks.replace(pos, replacement)) continue;
                    writer.notifyReplacement(pos, replacement);
                } else if (!blocks.clear(pos, state)) continue;
            }
            edits += high - low + 1;
            probes += high - low;
            columnChanged = true;
            // Core runs already clear every eligible cell. Only their upper lip can lead into an unscanned crown.
            if (!terrain && run.crown() && !crownContact && (!core || runIndex == 0 && high == run.high())) {
                double power = core ? 1 : powerAt(high);
                canopy.above(pos.set(x, high, z), profile.transmissionAllowance(power));
                crownContact = true;
            }
            if (flood || residentFluid) {
                // Outside the core the intact column feeds falling water. Its exposed cells can feed caves or the bowl.
                mark(x, z, low, high);
            } else {
                removed.add(x, z, low, high);
                if (core && coreEdge) collectShoreline(x, z, low, high);
            }
            if (!touched) writer.flush();
            if (!touched && contactAt(x, high, z, true)) {
                radiusSum += Math.hypot(active.x + 2 - center.x, active.z + 2 - center.z);
                contacts++;
                touched = true;
            }
        }
        writer.flush();
        return new StrikeDestructionTask.Work(edits, probes);
    }

    private boolean interiorSection(int x, int y, int z) {
        double dx = Math.abs((x & ~15) + 8 - center.x) + 7.5;
        double dy = Math.abs((y & ~15) + 8 - center.y) + 7.5;
        double dz = Math.abs((z & ~15) + 8 - center.z) + 7.5;
        return dx * dx + dy * dy + dz * dz <= profile.core * profile.core;
    }

    private double distanceAt(int h) {
        double dy = h + .5 - center.y;
        return Math.sqrt(column.horizontalSq() + dy * dy);
    }

    private double powerAt(int h) {
        return StrikeWaveMath.sustainedPower(distanceAt(h) / profile.sustainedRange);
    }

    private boolean eligible(CraterPlanner.Run run, boolean transmitted, BlockState state, boolean terrain) {
        if (state.isAir() || run.soilOnly() && !NuclearSurface.softSoil(state)) return false;
        if (run.core()) return !blocks.coreImmune(state, pos);
        float resistance = state.getExplosionResistance(blocks.level, pos, blocks.context);
        if (blocks.immune(state, pos, resistance)) return false;
        if (terrain && transmitted) return true;
        double distance = distanceAt(pos.getY());
        double power = StrikeWaveMath.sustainedPower(distance / profile.sustainedRange);
        if (!terrain) {
            // A thin natural ledge over air can be above the planner's structural bed.
            if (distance >= profile.strongRange && NuclearSurface.natural(state)) return false;
            if (SurfaceWave.nuclearFragile(state)) {
                if (distance >= profile.range || !profile.fringeContact(distance, pos.getX(), pos.getZ())) return false;
            } else if (distance >= profile.timberRange || resistance > profile.structuralResistance(
                    distance, power, column.timberPatch(), pos.getY() - column.h0())) return false;
        }
        return transmitted || rays.reaches(pos, profile.transmissionAllowance(power));
    }

    private boolean contactAt(int x, int y, int z, boolean excavation) {
        double distance = center.distanceToSqr(x + .5, y + .5, z + .5);
        if (distance >= profile.sustainedRange * profile.sustainedRange) return false;
        contact.hit(x, y, z, StrikeWaveMath.sustainedPower(Math.sqrt(distance) / profile.sustainedRange), excavation);
        return true;
    }

    private void nextColumn() {
        column = null;
        remainingColumns &= remainingColumns - 1;
        if (remainingColumns != 0) cursor = Integer.numberOfTrailingZeros(remainingColumns);
        else {
            if (nearCore(active.ringSquared)) pendingCore--;
            active = null;
        }
    }

    private void collectShoreline(int x, int z, int low, int high) {
        for (var side : Direction.Plane.HORIZONTAL) {
            int nx = x + side.getStepX(), nz = z + side.getStepZ();
            if (Math.hypot(nx + .5 - center.x, nz + .5 - center.z) <= profile.core) continue;
            var chunk = view.chunk(nx, nz);
            if (chunk == null) continue;
            for (int h = low; h <= high; h++) {
                pos.set(nx, h, nz);
                if (!chunk.getFluidState(pos).isEmpty()) shoreline.add(pos.asLong());
            }
        }
    }

    // The full core is visible before the first wake. The outer columns continue with their own write budget.
    private int wakeShoreline(int limit) {
        int probes = 0;
        if (shoreline.isEmpty() || !coreComplete()) return probes;
        while (!shoreline.isEmpty() && blocks.waterBudgetRemaining > 0 && probes < limit
                && System.nanoTime() < blocks.terrainDeadline) {
            probes++;
            pos.set(shoreline.removeFirstLong());
            var chunk = view.chunk(pos.getX(), pos.getZ());
            if (chunk == null || !blocks.hasLoadedNeighbors(pos.getX(), pos.getZ())) continue;
            var fluid = chunk.getFluidState(pos);
            if (fluid.isEmpty() || blocks.level.getFluidTicks().hasScheduledTick(pos, fluid.getType())) continue;
            for (var side : Direction.Plane.HORIZONTAL) {
                var neighbor = pos.relative(side);
                if (cleared(neighbor) && blocks.level.isEmptyBlock(neighbor)) {
                    blocks.level.scheduleTick(pos.immutable(), fluid.getType(), fluid.getType().getTickDelay(blocks.level));
                    blocks.waterBudgetRemaining--;
                    break;
                }
            }
        }
        return probes;
    }

    private void markBoundary(int x, int base, int z, int mask, Direction side) {
        while (mask != 0) {
            int first = Integer.numberOfTrailingZeros(mask);
            int length = Integer.numberOfTrailingZeros(~(mask >>> first));
            int y = base + first + side.getStepY();
            mark(x + side.getStepX(), z + side.getStepZ(), y, y + length - 1);
            mask &= ~(((1 << length) - 1) << first);
        }
    }

    private void mark(int x, int z, int lo, int hi) {
        lo = Math.max(lo, view.getMinBuildHeight());
        hi = Math.min(hi, blocks.level.getMaxBuildHeight() - 1);
        while (lo <= hi) {
            long key = SectionPos.asLong(x >> 4, lo >> 4, z >> 4);
            var bits = faces.computeIfAbsent(key, k -> new BitSet(4096));
            int base = ((x & 15) * 16 + (z & 15)) * 16, end = Math.min(hi, lo | 15);
            int from = base + (lo & 15);
            bits.set(from, base + (end & 15) + 1);
            if (bit > from && faces.firstLongKey() == key) bit = from;
            lo = end + 1;
        }
    }

    private boolean cleared(BlockPos p) {
        return removed.contains(p);
    }

    private boolean isolatedFragment(BlockPos p) {
        if (!cleared(p.below())) return false;
        for (var face : BlastBlocks.FACES) {
            var other = p.relative(face);
            if (!cleared(other) && !view.getBlockState(other).isAir()) return false;
        }
        return true;
    }

    private int bit;

    boolean surfaceReady() {
        return carved() && (removed.pending() || !faces.isEmpty() || deferredWater.isEmpty() || blocks.waterBudgetRemaining > 0);
    }

    StrikeDestructionTask.Work finishSurface(int editLimit, int probeLimit) {
        int edits = 0, probes = 0;
        boolean alterMaterials = ModConfigs.ALTER_BLOCK_MATERIALS.get();
        while ((removed.pending() || !faces.isEmpty() || !deferredWater.isEmpty() && blocks.waterBudgetRemaining > 0)
                && edits < editLimit && probes < probeLimit) {
            if ((probes & 15) == 0 && System.nanoTime() >= blocks.terrainDeadline) break;
            if (removed.pending()) {
                removed.visitColumn(this::markBoundary);
                probes++;
                continue;
            }
            if (!deferredWater.isEmpty() && blocks.waterBudgetRemaining > 0) {
                pos.set(deferredWater.dequeueLong());
            } else {
                long key = faces.firstLongKey();
                var bits = faces.get(key);
                bit = bits.nextSetBit(bit);
                if (bit < 0) {
                    faces.removeFirst();
                    bit = 0;
                    continue;
                }
                pos.set(SectionPos.x(key) * 16 + (bit >> 8), SectionPos.y(key) * 16 + (bit & 15),
                        SectionPos.z(key) * 16 + ((bit >> 4) & 15));
                bits.clear(bit++);
            }
            probes++;
            var chunk = view.chunk(pos.getX(), pos.getZ());
            if (chunk == null || !blocks.hasLoadedNeighbors(pos.getX(), pos.getZ())) continue;
            var s = chunk.getBlockState(pos);
            if (s.isAir() || cleared(pos)) continue;
            var original = view.getBlockState(pos);
            var fluid = s.getFluidState();
            boolean fed = !fluid.isEmpty() && original != s && NuclearSurface.inertRock(original);
            boolean notify = !RockColumns.inertFace(blocks, s, pos);
            if (!notify && !alterMaterials && (!NuclearSurface.natural(original)
                    || !cleared(adjacent.setWithOffset(pos, Direction.DOWN))
                    || pos.distToCenterSqr(center) >= profile.strongRange * profile.strongRange)) continue;
            boolean newlyExposed = false, initiallyExposed = false;
            for (var face : BlastBlocks.FACES) {
                var neighbor = adjacent.setWithOffset(pos, face);
                if (!blocks.level.isEmptyBlock(neighbor)) continue;
                if (view.getBlockState(neighbor).isAir()) initiallyExposed = true;
                if (!cleared(neighbor) && !(fed && face != net.minecraft.core.Direction.UP)) continue;
                boolean wake = !newlyExposed && !fluid.isEmpty()
                        && !blocks.level.getFluidTicks().hasScheduledTick(pos, fluid.getType());
                if (wake && blocks.waterBudgetRemaining == 0) {
                    deferredWater.enqueue(pos.asLong());
                    break;
                }
                if (notify) blocks.notifyFace(neighbor.immutable(), face.getOpposite(), wake);
                if (wake) blocks.waterBudgetRemaining--;
                newlyExposed = true;
            }
            boolean fragment = newlyExposed && pos.distToCenterSqr(center) < profile.strongRange * profile.strongRange
                    && NuclearSurface.natural(original) && isolatedFragment(pos);
            if ((!alterMaterials && !fragment) || !(newlyExposed || initiallyExposed)
                    || chunk.getBlockState(pos) != s
                    || !view.matches(pos, s, original)
                    || !NuclearSurface.geology(original)
                    || blocks.immune(s, pos, s.getExplosionResistance(blocks.level, pos, blocks.context))
                    || !rays.reaches(pos, profile.depth)) continue;
            if (fragment) {
                if (NuclearSurface.vaporize(blocks, pos, s)) {
                    edits++;
                    if (surfaces != null) surfaces.commit(pos.getX(), pos.getZ(), pos.getY(), 255);
                }
                continue;
            }
            double d = Math.sqrt(pos.distToCenterSqr(center));
            double local = newlyExposed ? .88 * (1 - CraterProfile.smooth(d / profile.range)) : 0;
            double direct = initiallyExposed ? flash.dose(pos) : 0;
            var finish = NuclearSurface.finish(original, pos, local + direct);
            if (finish != s.getBlock() && view.color(pos, original, s, finish.defaultBlockState(), local + direct))
                edits++;
        }
        return new StrikeDestructionTask.Work(edits, probes);
    }

    boolean finished() {
        return carved() && !removed.pending() && faces.isEmpty() && deferredWater.isEmpty();
    }
}
