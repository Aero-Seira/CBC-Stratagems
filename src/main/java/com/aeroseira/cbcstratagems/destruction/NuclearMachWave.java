// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.Comparator;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/** A single radial traversal of the ignition surface, driven by the live Mach radius. */
final class NuclearMachWave {
    private sealed interface Target {}
    private record Tile(int x, int z, int[] tops) implements Target {}
    private record Column(int x, int top, int z) implements Target {}
    private record Contact(BlockPos pos) implements Target {}
    private record Crown(BlockPos next) implements Target {}
    private record Arrival(double squared, long sequence, Target target) {}

    private final IgnitionTerrain terrain;
    private final CanopySweep canopy;
    private final RockColumns writer;
    private final ClearedBlocks cleared;
    private final Long2ByteOpenHashMap searchable = new Long2ByteOpenHashMap();
    private final Long2ByteOpenHashMap fragileChunks = new Long2ByteOpenHashMap();
    private final Vec3 center;
    private final double range, rangeSq, allowance;
    private final long seed;
    private final int originX, originZ;
    private final CraterRings rings;
    private final PriorityQueue<Arrival> waiting = new PriorityQueue<>(Comparator
            .comparingDouble(Arrival::squared).thenComparingLong(Arrival::sequence));
    private long sequence;
    private Tile survey, active;
    private int sample, column;
    private double firstContact;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int x, z, y, bottom, lastCrownY;
    private double horizontalSq, patchSample;
    private boolean scanning;

    NuclearMachWave(IgnitionTerrain terrain, Vec3 center, double range, long seed) {
        this.terrain = terrain;
        this.canopy = new CanopySweep(terrain);
        this.writer = new RockColumns(terrain);
        this.cleared = terrain.trackClears();
        this.center = center;
        this.range = range;
        this.rangeSq = range * range;
        this.allowance = range * terrain.blocks.powerMultiplier;
        this.seed = seed;
        originX = Mth.floor(center.x) - 2;
        originZ = Mth.floor(center.z) - 2;
        var chunk = terrain.chunk(originX + 2, originZ + 2);
        boolean aboveRange = chunk != null && center.y - (terrain.top(chunk, originX + 2, originZ + 2) + 1) >= range;
        rings = range == 0 || aboveRange ? null : new CraterRings(range + 4);
    }

    private boolean canSurvey(double front) {
        // Every block center is within four horizontal blocks of its tile's lattice point.
        return front > 0 && rings != null && rings.hasNext() && 16. * rings.squared() <= (front + 4) * (front + 4);
    }

    boolean ready(double front) {
        return cleared.pending() || canopy.pending() || scanning || active != null || survey != null || canSurvey(front)
                || !waiting.isEmpty() && waiting.element().squared <= front * front;
    }

    boolean finished() {
        return (rings == null || !rings.hasNext()) && waiting.isEmpty()
                && survey == null && active == null && !scanning && !canopy.pending() && !cleared.pending();
    }

    StrikeDestructionTask.Work advance(double front, int editLimit, int probeLimit) {
        int edits = 0, probes = 0;
        double frontSq = front * front;
        while (probes < probeLimit && edits < editLimit && System.nanoTime() < terrain.blocks.terrainDeadline) {
            if (canopy.pending()) {
                var next = canopy.next();
                double due = Math.min(rangeSq, next.distToCenterSqr(center));
                if (due > frontSq) {
                    defer(due, new Crown(next.immutable()));
                    canopy.pause();
                } else {
                    // Past the terminal front a connected crown still strips to its original top.
                    int n = probeLimit - probes;
                    if (frontSq < rangeSq) {
                        double dx = next.getX() + .5 - center.x, dz = next.getZ() + .5 - center.z;
                        int top = Mth.floor(center.y - .5 + Math.sqrt(Math.max(0, frontSq - dx * dx - dz * dz)));
                        n = Math.min(n, Math.max(1, top - next.getY() + 1));
                    }
                    var work = canopy.advance(writer, cleared, editLimit - edits, n);
                    edits += work.edits();
                    probes += work.probes() - 1;
                }
            } else if (scanning) {
                var work = inspect(frontSq, editLimit - edits, probeLimit - probes);
                edits += work.edits();
                probes += work.probes() - 1;
                scanning = y >= bottom;
            } else if (active != null) {
                int i = column++;
                if (active.tops[i] >= terrain.getMinBuildHeight()) {
                    int cx = active.x + (i & 3), cz = active.z + (i >> 2), top = active.tops[i];
                    double due = columnDistanceSq(cx, top, cz);
                    if (due <= frontSq) startColumn(cx, top, cz);
                    else defer(due, new Column(cx, top, cz));
                }
                if (column == 16) active = null;
            } else if (!waiting.isEmpty() && waiting.element().squared <= frontSq) {
                switch (waiting.remove().target) {
                    case Tile tile -> activate(tile);
                    case Column c -> startColumn(c.x, c.top, c.z);
                    case Contact c -> {
                        var p = c.pos;
                        var chunk = terrain.chunk(p.getX(), p.getZ());
                        if (chunk != null && terrain.blocks.hasLoadedNeighbors(p.getX(), p.getZ())) {
                            var live = hit(chunk, p, terrain.getBlockState(p));
                            if (live != null) {
                                edits++;
                                if (CanopySweep.foliage(live)) canopy.above(p, allowance);
                            }
                        }
                    }
                    case Crown c -> canopy.above(c.next.below(), allowance);
                }
            } else if (survey != null || canSurvey(front)) {
                surveyColumn(frontSq);
            } else if (cleared.pending()) {
                writer.flush();
                cleared.visitColumn(writer::notifyAirBoundary);
                if (!cleared.pending()) cleared.clear();
            } else break;
            probes++;
        }
        writer.flush();
        return new StrikeDestructionTask.Work(edits, probes);
    }

    private void surveyColumn(double frontSq) {
        if (survey == null) {
            int x = originX + 4 * rings.x(), z = originZ + 4 * rings.z();
            rings.advance();
            if (!hasTargets(x, z) && ((x & 15) <= 12 || !hasTargets(x + 3, z))
                    && ((z & 15) <= 12 || !hasTargets(x, z + 3))
                    && ((x & 15) <= 12 || (z & 15) <= 12 || !hasTargets(x + 3, z + 3))) return;
            survey = new Tile(x, z, new int[16]);
            sample = 0;
            firstContact = Double.POSITIVE_INFINITY;
        }
        int cx = survey.x + (sample & 3), cz = survey.z + (sample >> 2);
        var chunk = terrain.chunk(cx, cz);
        int top = chunk == null ? Integer.MIN_VALUE : terrain.top(chunk, cx, cz);
        double due = top < terrain.getMinBuildHeight() ? Double.POSITIVE_INFINITY : columnDistanceSq(cx, top, cz);
        survey.tops[sample++] = due <= rangeSq ? top : Integer.MIN_VALUE;
        firstContact = Math.min(firstContact, due);
        if (sample < 16) return;
        if (firstContact <= frontSq) activate(survey);
        else if (firstContact <= rangeSq) defer(firstContact, survey);
        survey = null;
    }

    private boolean hasTargets(int x, int z) {
        long key = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
        byte cached = fragileChunks.get(key);
        if (cached != 0) return cached == 2;
        var chunk = terrain.chunk(x, z);
        if (chunk == null) return false;
        int top = Math.min(terrain.blocks.level.getMaxSection() - 1, Mth.floor(center.y + range) >> 4);
        int bottom = Math.max(terrain.blocks.level.getMinSection(), Mth.floor(center.y - range) >> 4);
        for (int sy = top; sy >= bottom; sy--) {
            if (sectionKind(chunk, sy) == 3) {
                fragileChunks.put(key, (byte) 2);
                return true;
            }
        }
        fragileChunks.put(key, (byte) 1);
        return false;
    }

    // IgnitionTerrain preserves the original palette on every write and retires unloaded chunks.
    private byte sectionKind(LevelChunk chunk, int sy) {
        long key = SectionPos.asLong(chunk.getPos().x, sy, chunk.getPos().z);
        byte kind = searchable.get(key);
        if (kind == 0) {
            var palette = terrain.palette(chunk, sy);
            kind = 1;
            if (palette != null) {
                if (palette.maybeHas(SurfaceWave::nuclearFragile)) kind = 3;
                else if (palette.maybeHas(SurfaceWave::naturalTerrain)) kind = 2;
            }
            searchable.put(key, kind);
        }
        return kind;
    }

    private double columnDistanceSq(int cx, int top, int cz) {
        int nearestY = Math.clamp(Mth.floor(center.y), terrain.getMinBuildHeight(), top);
        return center.distanceToSqr(cx + .5, nearestY + .5, cz + .5);
    }

    private void activate(Tile tile) {
        active = tile;
        column = 0;
    }

    private void defer(double due, Target target) {
        waiting.add(new Arrival(due, sequence++, target));
    }

    private void startColumn(int cx, int top, int cz) {
        x = cx;
        z = cz;
        double dx = x + .5 - center.x, dz = z + .5 - center.z;
        horizontalSq = dx * dx + dz * dz;
        long patch = Mth.getSeed(x >> 2, 0, z >> 2) ^ seed;
        patch = (patch ^ (patch >>> 30)) * 0xbf58476d1ce4e5b9L;
        patchSample = (patch >>> 11) * 0x1.0p-53;
        double extent = Math.sqrt(Math.max(0, rangeSq - horizontalSq));
        bottom = Math.max(terrain.getMinBuildHeight(), Mth.ceil(center.y - .5 - extent));
        // Start at the original roof even above the sphere. Natural ground stops a scan into buried caves.
        lastCrownY = Integer.MAX_VALUE;
        y = top;
        scanning = y >= bottom;
    }

    private StrikeDestructionTask.Work inspect(double frontSq, int editsLeft, int probesLeft) {
        var chunk = terrain.chunk(x, z);
        if (chunk == null || !terrain.blocks.hasLoadedNeighbors(x, z)) {
            y = bottom - 1;
            return new StrikeDestructionTask.Work(0, 1);
        }
        int sy = y >> 4;
        byte kind = sectionKind(chunk, sy);
        if (kind == 1) {
            y = (sy << 4) - 1;
            return new StrikeDestructionTask.Work(0, 1);
        }
        var palette = terrain.palette(chunk, sy);
        int edits = 0, probes = 0;
        while (y >= Math.max(bottom, sy << 4) && edits < editsLeft && probes < probesLeft) {
            int h = y--;
            probes++;
            var original = palette.get(x & 15, h & 15, z & 15);
            if (original.isAir()) continue;
            if (SurfaceWave.naturalTerrain(original)) {
                bottom = Math.max(bottom, h - 2);
                continue;
            }
            if (kind != 3 || !SurfaceWave.nuclearFragile(original)) continue;
            double dy = h + .5 - center.y, squared = horizontalSq + dy * dy;
            if (squared == 0 || squared > rangeSq || !fringeContact(squared)) continue;
            pos.set(x, h, z);
            if (squared > frontSq) {
                defer(squared, new Contact(pos.immutable()));
                continue;
            }
            var live = hit(chunk, pos, original);
            if (live == null) continue;
            edits++;
            if (CanopySweep.foliage(live)) {
                if (lastCrownY != h + 1) {
                    // Follow this connected crown before starting another disconnected interval.
                    canopy.above(pos, allowance);
                    lastCrownY = h;
                    break;
                }
                lastCrownY = h;
            }
        }
        return new StrikeDestructionTask.Work(edits, probes);
    }

    private boolean fringeContact(double squared) {
        if (squared <= .64 * rangeSq) return true;
        double u = Math.sqrt(squared) / range;
        return patchSample < 1 - CraterProfile.smooth((u - .80) / .20);
    }

    private BlockState hit(LevelChunk chunk, BlockPos p, BlockState original) {
        if (writer.queued(chunk, p.getX(), p.getY(), p.getZ())) return null;
        var live = chunk.getBlockState(p);
        if (!SurfaceWave.nuclearFragile(live)) return null;
        if (!RockColumns.vanilla(live) || !writer.canWrite(live)) {
            writer.flush();
            live = chunk.getBlockState(p);
        }
        var blocks = terrain.blocks;
        if (!terrain.matches(p, live, original)
                || blocks.immune(live, p, live.getExplosionResistance(blocks.level, p, blocks.context))
                || !terrain.rays.reaches(p, allowance) || !writer.removeFragile(chunk, p, live, cleared)) return null;
        return live;
    }
}
