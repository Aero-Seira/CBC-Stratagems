// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class ReliefEnvelopeTest {
    private static final double CORE = 76;

    @Test
    void cliffAndCanyonMatchEuclideanReference() {
        var patches = new CraterSnapshot.Heights[9];
        var heights = new int[48 * 48];
        for (int patch = 0; patch < 9; patch++) {
            int[] ground = new int[256];
            for (int i = 0; i < 256; i++) {
                int x = patch % 3 * 16 + (i & 15), z = patch / 3 * 16 + (i >> 4);
                int y = (int) Math.round(12 * Math.sin(x * .18) * Math.sin(z * .07) + 18 * Math.sin(z * .10))
                        + (x >= 20 && x < 29 ? 16 : 0);
                ground[i] = heights[z * 48 + x] = y;
            }
            patches[patch] = new CraterSnapshot.Heights(null, ground, null, null);
        }
        var expected = reference(heights);
        assertArrayEquals(expected, ReliefEnvelope.compute(patches, CORE), 1.e-12);
        patches[0] = null;
        for (int z = 0; z < 16; z++) java.util.Arrays.fill(heights, z * 48, z * 48 + 16, Integer.MAX_VALUE);
        assertArrayEquals(reference(heights), ReliefEnvelope.compute(patches, CORE), 1.e-12);
    }

    private static double[] reference(int[] heights) {
        double[] result = new double[256];
        for (int i = 0; i < 256; i++) {
            int x = 16 + (i & 15), z = 16 + (i >> 4), h = heights[z * 48 + x];
            double best = h, distance = 0;
            for (int dz = -16; dz <= 16; dz++) for (int dx = -16; dx <= 16; dx++) {
                int sq = dx * dx + dz * dz;
                if (sq > 256) continue;
                double d = Math.sqrt(sq), candidate = heights[(z + dz) * 48 + x + dx] + .85 * d;
                if (candidate < best) {
                    best = candidate;
                    distance = d;
                }
            }
            result[i] = (1 - CraterProfile.smooth((distance - 9) / 7)) * Math.min(CORE * .85, h - best);
        }
        return result;
    }
}
