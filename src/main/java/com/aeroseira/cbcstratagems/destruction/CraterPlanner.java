// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import static com.aeroseira.cbcstratagems.destruction.CraterSnapshot.*;

import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Server-owned capture queue. Worker entry points receive only frozen inputs and return complete chunk plans. */
final class CraterPlanner {
    record Run(int low, int high, boolean core, boolean soilOnly, boolean rock, boolean crown, boolean transmitted) {}
    record Column(int top, int h0, double horizontalSq, double timberPatch,
                  boolean floodedBed, Run[] runs) {}
    private record Result(long key, Column[] columns, Throwable failure) {}
    private static final Column[] EMPTY = new Column[256];
    private static final int RUN_TRAITS = AIR | FLUID | ROCK | CROWN | FRAGILE;

    private static final class Request {
        final int x, z;
        final CompletableFuture<Heights>[] heights;
        int cursor;
        @SuppressWarnings("unchecked")
        Request(int x, int z) {
            this.x = x;
            this.z = z;
            heights = (CompletableFuture<Heights>[]) new CompletableFuture<?>[9];
        }
    }

    private final IgnitionTerrain view;
    private final Vec3 center;
    private final CraterProfile profile;
    private final Executor workers;
    private final Reference2IntOpenHashMap<BlockState> traits = new Reference2IntOpenHashMap<>();
    private final Long2ObjectOpenHashMap<CompletableFuture<Heights>> heights = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Column[]> plans = new Long2ObjectOpenHashMap<>();
    private CraterSnapshot.Capture capture;
    private final ArrayDeque<Request> requests = new ArrayDeque<>();
    private final ConcurrentLinkedQueue<Result> completed = new ConcurrentLinkedQueue<>();

    CraterPlanner(IgnitionTerrain view, Vec3 center, CraterProfile profile) {
        this.view = view;
        this.center = center;
        this.profile = profile;
        workers = CraterWorkers.forServer(view.blocks.level.getServer());
    }

    void request(int x, int z) {
        long key = ChunkPos.asLong(x >> 4, z >> 4);
        if (plans.containsKey(key)) return;
        plans.put(key, null);
        if (view.chunk(x, z) == null) plans.put(key, EMPTY);
        else requests.addLast(new Request(x >> 4, z >> 4));
    }

    Column[] plan(int x, int z) {
        return plans.get(ChunkPos.asLong(x >> 4, z >> 4));
    }

    boolean hasWork() {
        return !requests.isEmpty() || !completed.isEmpty();
    }

    /** Advance one capture slice or submit one completed neighborhood. */
    boolean step() {
        var result = completed.poll();
        if (result != null) {
            if (result.failure != null) throw new IllegalStateException("Crater planning failed", result.failure);
            plans.put(result.key, result.columns);
            return true;
        }
        var req = requests.peekFirst();
        if (req == null) return false;
        while (req.cursor < 9) {
            int i = req.cursor, cx = req.x + i % 3 - 1, cz = req.z + i / 3 - 1;
            long key = ChunkPos.asLong(cx, cz);
            var patch = heights.get(key);
            if (patch == null) {
                var chunk = view.chunk(cx << 4, cz << 4);
                if (chunk == null) patch = CompletableFuture.completedFuture(null);
                else {
                    if (capture == null) capture = new CraterSnapshot.Capture(view, chunk);
                    if (!capture.step(view, chunk, traits)) return true;
                    var snapshot = capture.snapshot;
                    double centerY = center.y;
                    patch = CompletableFuture.supplyAsync(() -> snapshot.heights(centerY), workers);
                }
                capture = null;
                heights.put(key, patch);
                req.heights[req.cursor++] = patch;
                return true;
            }
            req.cursor++;
            req.heights[i] = patch;
        }
        requests.removeFirst();
        double[] bounds = new double[view.blocks.level.getSectionsCount()];
        double farX = Math.abs(req.x * 16 + 8 - center.x) + 8;
        double farZ = Math.abs(req.z * 16 + 8 - center.z) + 8;
        if (Math.hypot(farX, farZ) > profile.core) {
            for (int i = 0; i < bounds.length; i++)
                bounds[i] = view.rays.corridor(req.x, i + view.blocks.level.getMinSection(), req.z);
        } else {
            // A run beneath the core sphere still needs a ray check on commit.
            java.util.Arrays.fill(bounds, Double.POSITIVE_INFINITY);
        }
        submit(req, bounds, center, profile, workers, completed);
        return true;
    }

    private static void submit(Request req, double[] bounds, Vec3 center, CraterProfile profile,
                               Executor workers, ConcurrentLinkedQueue<Result> completed) {
        long key = ChunkPos.asLong(req.x, req.z);
        CompletableFuture.allOf(req.heights).thenApplyAsync(ignored -> {
            var neighbors = new Heights[9];
            for (int i = 0; i < 9; i++) neighbors[i] = req.heights[i].join();
            if (neighbors[4] == null) return EMPTY;
            double[] relief = ReliefEnvelope.compute(neighbors, profile.core);
            var columns = new Column[256];
            for (int i = 0; i < 256; i++) {
                int x = req.x * 16 + (i & 15), z = req.z * 16 + (i >> 4);
                columns[i] = column(neighbors[4], i, x, z, relief[i], bounds, center, profile);
            }
            return columns;
        }, workers).whenComplete((columns, error) -> completed.add(new Result(key, columns, error)));
    }

    static Column column(Heights patch, int index, int x, int z, double relief, double[] bounds,
                         Vec3 center, CraterProfile profile) {
        int h = patch.ground()[index], top = patch.top()[index];
        var snapshot = patch.snapshot();
        double dx = x + .5 - center.x, dz = z + .5 - center.z, r = profile.radius(dx, dz);
        double horizontalSq = dx * dx + dz * dz;
        double rangeSq = profile.range * profile.range;
        double breakout = profile.surfaceBreakout;
        double cavityHalf = breakout == 1 ? 0 : profile.cavityHalfSpan(dx, dz);
        if (breakout == 0 && cavityHalf == 0) return null;
        double coreSq = profile.core * profile.core - horizontalSq;
        double coreExtent = Math.sqrt(Math.max(0, coreSq));
        // At high power the cavern can extend vertically beyond all three surface spheres.
        double cavityReach = Mth.lerp(breakout, cavityHalf, Math.min(cavityHalf, coreExtent));
        double gap = center.y - (top + .5);
        if (r > profile.range || gap > cavityReach && horizontalSq + gap * gap >= rangeSq) return null;
        // Below an airburst a roof can be the fallback bed. In the structural band, its
        // walls and floors must be tested as structures all the way down to natural ground.
        double bedY = h + .5 - center.y;
        if (horizontalSq + bedY * bedY >= profile.strongRange * profile.strongRange) {
            while (h >= snapshot.bottom && (snapshot.traits(x, h, z) & NATURAL) == 0) h--;
        }
        double vertical = h + 1 - center.y;
        double coupled = vertical + .5 * Math.clamp(-vertical, 0, patch.water()[index]);
        boolean coreFootprint = coreSq >= 0;
        int coreBottom = coreFootprint
                ? (int) Math.ceil(center.y - .5 - Math.max(coreExtent, cavityReach))
                : Integer.MAX_VALUE;
        double shoulder = coreFootprint ? 1 : profile.shoulderWeight(r);
        double crest = Math.max(0, vertical) * shoulder;
        double weight = shoulder * (1 - CraterProfile.smooth(r / profile.sustainedRange)) * profile.groundContact(coupled);
        double cut = profile.depth(r, coupled) + crest + 1.3 * weight * Math.max(0, relief - crest) * profile.powerMultiplier;
        double closedBed = Mth.lerp(shoulder, h, center.y - .5);
        int closedRoof = (int) Math.floor(closedBed + cavityHalf);
        double floorStart;
        if (breakout == 1) {
            // Preserve the open crater's interpolation order at floating-point half-block ties.
            floorStart = closedBed - profile.depth * (1 - CraterProfile.smooth(Math.sqrt(horizontalSq) / profile.core));
        } else {
            // Runs visit (floor, roof]. Include both ellipsoid endpoints and leave a zero span empty.
            floorStart = cavityHalf == 0 ? closedRoof : Math.ceil(closedBed - cavityHalf) - 1;
        }
        var runs = new ArrayList<Run>();
        double ceiling = profile.structureHeight(r);
        double ground = h >= snapshot.bottom ? h + 1. : center.y;
        double reference = center.y + (1 - shoulder) * (ground - center.y);
        // Always start at least at the intact terrain crest, even above the structure window.
        int surfaceRoof = Math.max(h, (int) Math.floor(reference + ceiling));
        double strongSq = profile.strongRange * profile.strongRange - horizontalSq;
        double extent = Math.max(cavityReach, Math.sqrt(Math.max(0, strongSq)));
        int strongBottom = (int) Math.ceil(center.y - .5 - extent);
        int strongTop = strongSq <= 0 ? snapshot.bottom - 1 : (int) Math.floor(center.y - .5 + extent);
        if (coreFootprint && vertical > 0 && surfaceRoof < top) {
            for (int y = h + 1; y <= Math.min(top, strongTop) && (snapshot.traits(x, y, z) & AIR) == 0; y++)
                surfaceRoof = Math.max(surfaceRoof, y);
        }
        double blendedFloor = Mth.lerp(breakout, floorStart, h - cut);
        int rockFloor = (int) Math.round(blendedFloor);
        int rockBottom = Math.max(rockFloor + 1, strongBottom);
        boolean fragileCrest = rockFloor == h && (snapshot.traits(x, h, z) & FRAGILE) != 0;
        double bedOffset = h + .5 - center.y;
        double soilRadius = Math.max(r, Math.sqrt(horizontalSq + bedOffset * bedOffset));
        boolean scour = soilRadius > profile.core && soilRadius < profile.soilRange;
        double timberPatch = scour || top > h ? profile.timberPatch(dx, dz) : 0;
        int soilBottom = h + 1;
        if (scour) {
            double soilExtent = Math.sqrt(profile.soilRange * profile.soilRange - horizontalSq);
            double pitting = soilRadius > profile.strongRange ? profile.soilPitting(x, z, dx, dz, timberPatch) : 0;
            soilBottom = Math.max((int) Math.round(h - breakout * profile.soilDepth(soilRadius, coupled, pitting)) + 1,
                    (int) Math.ceil(center.y - .5 - soilExtent));
        }
        int floor = rockFloor;
        if (fragileCrest) floor = breakout == 1 ? h - 1 : (int) Math.round(blendedFloor - breakout);
        if (soilBottom <= h) floor = Math.min(floor, soilBottom - 1);
        // Below ignition the sustained sphere has an open boundary. Above it retain the crest window.
        double waveExtent = Math.sqrt(Math.max(0, rangeSq - horizontalSq));
        int firstInRange = horizontalSq < rangeSq
                ? (int) Math.floor(center.y - .5 - waveExtent) + 1
                : (int) Math.ceil(center.y - .5);
        if (cavityReach > 0) firstInRange = Math.min(firstInRange, (int) Math.ceil(center.y - .5 - cavityReach));
        floor = Math.max(floor, firstInRange - 1);
        int waveTop = (int) Math.floor(center.y - .5 + waveExtent);
        // Blend the potential ceiling before clipping to occupied blocks. A shallow cap
        // below the breakout ceiling clears all the way to its original surface.
        int windowTop = Math.min(top, (int) Math.round(Mth.lerp(breakout, closedRoof, surfaceRoof)));
        int high = coreFootprint ? windowTop : Math.max(windowTop,
                Math.min(top, (int) Math.round(Mth.lerp(breakout, closedRoof, waveTop))));
        for (int y = high; y > floor && y >= snapshot.bottom; ) {
            int end = y, section = (y - snapshot.bottom) >> 4;
            int bottom = Math.max(floor + 1, y & ~15);
            if (y >= coreBottom) bottom = Math.max(bottom, coreBottom);
            if (y > h) bottom = Math.max(bottom, h + 1);
            boolean fragileSurface = y == h && fragileCrest;
            if (fragileSurface) bottom = h;
            boolean terrain = y <= h && !fragileSurface;
            boolean soilOnly = terrain && (y < rockBottom || y > strongTop);
            if (terrain && y > strongTop) bottom = Math.max(bottom, strongTop + 1);
            else if (terrain && y >= rockBottom) bottom = Math.max(bottom, rockBottom);
            boolean core = !soilOnly && y >= coreBottom;
            int mask = soilOnly ? RUN_TRAITS | SOFT_SOIL : RUN_TRAITS;
            int flags = snapshot.traits(x, y, z) & mask;
            while (y > bottom && flags == (snapshot.traits(x, y - 1, z) & mask)) y--;
            int low = y;
            if (soilOnly) {
                // A hard lens ends surface stripping even if another pocket of dirt lies underneath it.
                if ((flags & SOFT_SOIL) == 0) soilBottom = h + 1;
                end = Math.min(end, h);
                low = Math.max(low, soilBottom);
                if (end < strongBottom || end > strongTop) low = Math.max(low, h - 2);
            } else if ((flags & FRAGILE) != 0) {
                end = Math.min(end, Math.min(windowTop, Math.max(strongTop, waveTop)));
            } else if (core || terrain) {
                low = Math.max(low, strongBottom);
                end = Math.min(end, strongTop);
            } else end = Math.min(end, waveTop);
            if (low <= end && (flags & AIR) == 0 && (core || (flags & FLUID) == 0)) {
                boolean transmitted = false;
                if (!core) {
                    double dy = Math.max(Math.abs(end + .5 - center.y), Math.abs(low + .5 - center.y));
                    double distance = Math.sqrt(horizontalSq + dy * dy);
                    double power = StrikeWaveMath.sustainedPower(distance / profile.sustainedRange);
                    // Allow for the displaced ray origin in this whole-run upper bound.
                    transmitted = (distance + profile.ventLift) * bounds[section] <= profile.transmissionAllowance(power);
                }
                runs.add(new Run(low, end, core, soilOnly, (flags & ROCK) != 0, (flags & CROWN) != 0, transmitted));
            }
            y--;
        }
        return new Column(top, h, horizontalSq, timberPatch, patch.water()[index] > 0, runs.toArray(Run[]::new));
    }
}
