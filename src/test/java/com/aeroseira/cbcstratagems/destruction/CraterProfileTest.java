// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import static org.junit.jupiter.api.Assertions.*;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import org.junit.jupiter.api.Test;

class CraterProfileTest {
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
