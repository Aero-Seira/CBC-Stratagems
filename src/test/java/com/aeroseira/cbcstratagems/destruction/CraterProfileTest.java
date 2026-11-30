// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class CraterProfileTest {
    @Test
    void naturalCoverFadesContinuouslyAcrossTheFissionProfile() {
        var p = new CraterProfile(false, 1, 120, 270, 880);
        assertEquals(1., p.surfaceBreakout);
        double[] cover = {0, 3, 4, 5, 6, 8, 15, 25, 30, p.containmentDepth};
        double[] expected = {1, .994789, .988192, .977975, .963690, .921905, .647160, .162710, .031577, 0};
        for (int i = 0; i < cover.length; i++)
            assertEquals(expected[i], p.breakoutAt(cover[i]), 1.e-6);

        double previous = p.breakoutAt(0);
        for (int i = 1; i <= 1024; i++) {
            double next = p.breakoutAt(p.containmentDepth * i / 1024);
            // The maximum slope of the normalized quintic is 15/8 at its midpoint.
            assertTrue(previous > next && previous - next <= 1.875 / 1024);
            previous = next;
        }
        assertEquals(0., p.breakoutAt(40));
        assertEquals(1., p.breakoutAt(-4));
    }

    @Test
    void containmentFollowsVerticalCraterScale() {
        for (boolean fusion : new boolean[]{false, true}) for (double scale : new double[]{.25, 1}) {
            var p = new CraterProfile(fusion, scale, (fusion ? 150 : 120) * scale, 270, 880);
            assertEquals((fusion ? 57 : 42) * scale, p.cavityRadius, 1.e-12);
            assertEquals((fusion ? 41.4 : 30.6) * scale, p.cavityHeight, 1.e-12);
            assertEquals((fusion ? 48.3 : 35.7) * scale, p.containmentDepth, 1.e-12);
            assertEquals(.5, p.breakoutAt(.5 * p.containmentDepth), 1.e-12);
            var contained = new CraterProfile(fusion, scale, (fusion ? 150 : 120) * scale, 270, 880, 1, p.containmentDepth);
            assertEquals(0., contained.surfaceBreakout);
            assertEquals(0., contained.transmissionAllowance(1));
            assertEquals(contained.core, contained.range);
        }
    }

    @Test
    void cavernWallsFollowSteepEllipticalArcsWithinTheNominalRadius() {
        var p = new CraterProfile(false, 1, 120, 270, 880, 1, 40);
        assertEquals(p.cavityHeight, p.cavityHalfSpan(0, 0));
        double minWall = p.cavityRadius, maxWall = 0;
        for (int i = 0; i < 24; i++) {
            double angle = i * Math.PI / 12, dx = Math.cos(angle), dz = Math.sin(angle);
            double r = .5 * p.cavityRadius;
            double half = p.cavityHalfSpan(r * dx, r * dz) / p.cavityHeight;
            double wall = r / Math.sqrt(1 - half * half);
            assertTrue(wall >= .95 * p.cavityRadius - 1.e-10 && wall <= p.cavityRadius + 1.e-10);
            minWall = Math.min(minWall, wall);
            maxWall = Math.max(maxWall, wall);
            for (double u : new double[]{.75, .95, .99, .999}) {
                assertEquals(p.cavityHeight * Math.sqrt(1 - u * u),
                        p.cavityHalfSpan(u * wall * dx, u * wall * dz), 1.e-10);
            }
            assertEquals(0., p.cavityHalfSpan(p.cavityRadius * dx, p.cavityRadius * dz));
        }
        assertTrue(maxWall - minWall > .02 * p.cavityRadius);
    }

    @Test
    void containedCoreRunsIncludeBothPolesAndEndAtTheCavernWall() {
        var rock = flatRock(300);
        var center = new Vec3(.5, 128.5, .5);
        for (double power : new double[]{1, 4}) {
            var p = new CraterProfile(false, 1, 120, 270, 880, power, 200);
            for (int x = 0; x <= p.core; x++) {
                var column = CraterPlanner.column(rock, 0, x, 0, 0, new double[20], center, p);
                double half = p.cavityHalfSpan(x, 0);
                if (half == 0) {
                    assertNull(column);
                    continue;
                }
                int extent = (int) Math.floor(half);
                int high = 128 + extent;
                for (var run : column.runs()) {
                    assertEquals(high, run.high());
                    assertTrue(run.core() && !run.soilOnly());
                    high = run.low() - 1;
                }
                assertEquals(128 - extent - 1, high);
            }
        }
    }

    @Test
    void airburstPreservesTheOriginalHalfBlockRounding() {
        var surface = new CraterProfile(false, 1, 120, 270, 880);
        // At this power the cut is one ulp deeper than 7.5. The original open-floor lerp rounds to 0.5.
        double power = Math.nextUp(7.5 / (surface.depth * surface.groundContact(-20)));
        var p = new CraterProfile(false, 1, 120, 270, 880, power, 0);
        var column = CraterPlanner.column(flatRock(8), 0, 0, 0, 0, new double[1], new Vec3(.5, 29, .5), p);
        assertEquals(1., p.surfaceBreakout);
        assertEquals(1, column.runs().length);
        assertEquals(2, column.runs()[0].low());
        assertEquals(8, column.runs()[0].high());
    }

    private static CraterSnapshot.Heights flatRock(int top) {
        var snapshot = mock(CraterSnapshot.class);
        when(snapshot.traits(anyInt(), anyInt(), anyInt())).thenReturn(CraterSnapshot.NATURAL | CraterSnapshot.ROCK);
        return new CraterSnapshot.Heights(snapshot, new int[]{top}, new int[]{top}, new int[]{0});
    }

    @Test
    void onlyAnAirGapBelowIgnitionAttenuatesTheBowl() {
        for (boolean fusion : new boolean[] {false, true}) {
            var p = new CraterProfile(fusion, 1, fusion ? 150 : 120, 270, 880);
            for (double r : new double[] {0, p.core - 6, p.core, p.core + 8, .85 * p.strongRange}) {
                double flat = p.depth(r, 0);
                assertTrue(flat > 0);
                assertEquals(flat, p.depth(r, 70));
                assertEquals(flat * .5, p.depth(r, -.5 * p.couplingRadius), 1.e-9);
                assertEquals(0., p.depth(r, -p.couplingRadius));
                assertEquals(0., p.depth(r, -70));
            }
        }
    }

    @Test
    void outerWindowNarrowsAboveAndBelowGround() {
        for (boolean fusion : new boolean[] {false, true}) {
            var p = new CraterProfile(fusion, 1, fusion ? 150 : 120, 120, 87);
            assertEquals(fusion ? 120 : 95, p.strongRange, 1.1);
            double previousRoof = p.structureHeight(p.core), previousDepth = p.depth(p.core, 0);
            for (double r = p.core + .5; r < p.sustainedRange; r += .5) {
                double roof = p.structureHeight(r), depth = p.depth(r, 0);
                assertTrue(roof < previousRoof);
                if (r < p.strongRange) assertTrue(depth < previousDepth);
                else assertEquals(0., depth);
                previousRoof = roof;
                previousDepth = depth;
            }
            assertEquals(0., p.structureHeight(p.range));
            assertEquals(0., p.depth(p.range, 0));
            assertEquals(0., p.depth(p.strongRange, 0));
            assertEquals(fusion ? 5.00996251 : 4.08640663, p.depth((p.core + p.strongRange) / 2, 0), 1e-8);
            double mid = (p.range + p.core) / 2;
            assertTrue(p.structureHeight(mid) < p.structureHeight(p.core) / 2);
            assertTrue(p.structureHeight(.97 * p.range) < 1);
            assertEquals(fusion ? 46 : 34, p.depth(0, 0), 1.e-9);
        }
    }

    @Test
    void softSoilBridgesTheRockShoulderAndFadesWithinTheWeakBand() {
        for (boolean fusion : new boolean[] {false, true}) {
            for (double power : new double[] {.5, 1, 4}) {
                var p = new CraterProfile(fusion, 1, fusion ? 150 : 120, 270, 880, power);
                assertEquals(fusion ? 143.1516 : 111.44928, p.soilRange, 1e-8);
                assertEquals(.32, (p.soilRange - p.strongRange) / (p.timberRange - p.strongRange), 1e-12);
                double peak = Math.min(3, (fusion ? 2.6 : 2.2) * power);
                for (double r : new double[] {0, p.core / 2, p.core})
                    assertEquals(p.depth(r, 0), p.soilDepth(r, 0, 1));
                for (double pitting : new double[] {-1, 0, 1}) {
                    assertEquals(peak, p.soilDepth(p.strongRange, 0, pitting), 1e-12);
                    for (double dr : new double[] {-.01, .01})
                        assertEquals(peak, p.soilDepth(p.strongRange + dr, 0, pitting), 1e-6);
                    for (int i = 1; i <= 100; i++) {
                        double r = p.strongRange + (p.soilRange - p.strongRange) * i / 100;
                        double cut = p.soilDepth(r, 0, pitting);
                        assertTrue(cut >= 0 && cut <= 3);
                        assertEquals(0., p.depth(r, 0));
                        assertEquals(cut * .5, p.soilDepth(r, -p.couplingRadius / 2, pitting), 1e-12);
                        assertEquals(0., p.soilDepth(r, -2 * p.couplingRadius, pitting));
                    }
                    assertEquals(0., p.soilDepth(p.soilRange, 0, pitting));
                    assertEquals(0., p.soilDepth(p.soilRange + 1, 0, pitting));
                }
            }
        }
    }

    @Test
    void scouredPocketsClusterAndThinTowardTheSoilLimit() {
        for (boolean fusion : new boolean[] {false, true}) {
            var p = new CraterProfile(fusion, 1, fusion ? 150 : 120, 270, 880);
            var inner = soilRing(p, .35);
            var fringe = soilRing(p, .65);
            var rim = soilRing(p, .94);
            assertTrue(inner.coverage() > .70 && inner.coverage() < 1 && inner.threeLayers > 0, inner::toString);
            assertTrue(fringe.coverage() > .20 && fringe.coverage() < .70, fringe::toString);
            assertTrue(fringe.deepPits > .02 * fringe.columns, fringe::toString);
            // With independent column flips, a pit's neighbor would be scoured at the overall coverage rate.
            assertTrue(fringe.pitNeighbors / (2.0 * fringe.pits) > fringe.coverage() + .12, fringe::toString);
            assertTrue(rim.pits > 0 && rim.coverage() < fringe.coverage() / 2, rim::toString);
        }
    }

    private record SoilRing(int columns, int pits, int deepPits, int threeLayers, int pitNeighbors) {
        double coverage() {
            return (double) pits / columns;
        }
    }

    private static SoilRing soilRing(CraterProfile p, double u) {
        double radius = p.strongRange + u * (p.soilRange - p.strongRange);
        int limit = (int) Math.ceil(radius + .5);
        int columns = 0, pits = 0, deepPits = 0, threeLayers = 0, pitNeighbors = 0;
        for (int z = -limit; z <= limit; z++) for (int x = -limit; x <= limit; x++) {
            double r = Math.hypot(x, z);
            if (Math.abs(r - radius) > .5) continue;
            columns++;
            double cut = soilCut(p, x, z, r);
            if (cut < .5) continue;
            pits++;
            if (cut >= 1.5) deepPits++;
            if (cut >= 2.5) threeLayers++;
            if (soilCut(p, x + 1, z, Math.hypot(x + 1, z)) >= .5) pitNeighbors++;
            if (soilCut(p, x, z + 1, Math.hypot(x, z + 1)) >= .5) pitNeighbors++;
        }
        return new SoilRing(columns, pits, deepPits, threeLayers, pitNeighbors);
    }

    private static double soilCut(CraterProfile p, int x, int z, double r) {
        return p.soilDepth(r, 0, p.soilPitting(x, z, x, z, p.timberPatch(x, z)));
    }

    @Test
    void structuralBandCrossesMasonryPlanksAndLogsBeforeTheBareTrunks() {
        for (boolean fusion : new boolean[] {false, true}) for (double scale : new double[] {.25, 1, 2}) {
            for (double multiplier : new double[] {.25, 1, 4}) {
                var p = new CraterProfile(fusion, scale, (fusion ? 150 : 120) * scale, 120, 87, multiplier);
                double width = p.timberRange - p.strongRange;
                assertEquals(.60 * ((fusion ? 245 : 180) * scale - p.strongRange), width, 1e-9);
                assertEquals((fusion ? 195 : 146) * scale, p.timberRange, .5 * scale);
                assertTrue(p.range >= p.timberRange);
                for (double patch : new double[] {-1, 0, 1}) {
                    double previous = Double.POSITIVE_INFINITY;
                    for (int i = -1; i <= 101; i++) {
                        double r = p.strongRange + width * i / 100;
                        double power = StrikeWaveMath.sustainedPower(r / p.sustainedRange);
                        double limit = p.structuralResistance(r, power, patch, 4);
                        assertTrue(limit <= previous + 1e-12);
                        if (i == 0) assertEquals(6 * multiplier, limit, 1e-12);
                        if (i == 20) assertTrue(limit < 6 * multiplier && limit > 3 * multiplier);
                        if (i == 60) assertTrue(limit < 3 * multiplier && limit > 2 * multiplier);
                        if (i >= 100) assertEquals(0, limit, 1e-12);
                        previous = limit;
                    }
                }
                double r = p.strongRange + .80 * width;
                assertTrue(p.structuralResistance(r, 0, 0, 1) < 2 * multiplier);
                assertTrue(p.structuralResistance(r, 0, 0, 9) > 2 * multiplier);
                assertTrue(p.structuralResistance(r, 0, -1, 6) < 2 * multiplier);
                assertTrue(p.structuralResistance(r, 0, 1, 6) > 2 * multiplier);
                assertEquals(p.timberPatch(8 - 1e-6, -16), p.timberPatch(8 + 1e-6, -16), 1e-5);
            }
        }
    }
}
