// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

/** Exact radius-16 Euclidean lower envelope. For each row, discard every height dominated by
 * an equally close or closer sample. All 16 output rows reuse these horizontal candidates. */
final class ReliefEnvelope {
    private static final double[] DISTANCE = new double[257], TAPER = new double[257];
    static {
        for (int i = 0; i <= 256; i++) {
            DISTANCE[i] = .85 * Math.sqrt(i);
            TAPER[i] = 1 - CraterProfile.smooth((Math.sqrt(i) - 9) / 7);
        }
    }

    static double[] compute(CraterSnapshot.Heights[] patches, double core) {
        int[] grid = new int[48 * 48];
        int minimum = Integer.MAX_VALUE;
        for (int i = 0; i < 9; i++) {
            var patch = patches[i];
            int start = (i / 3) * 16 * 48 + (i % 3) * 16;
            for (int z = 0; z < 16; z++) {
                int row = start + z * 48;
                if (patch == null) java.util.Arrays.fill(grid, row, row + 16, Integer.MAX_VALUE);
                else System.arraycopy(patch.ground(), z * 16, grid, row, 16);
            }
        }
        for (int h : grid) minimum = Math.min(minimum, h);
        var result = new double[256];
        int[] rows = new int[48 * 17], squares = new int[48 * 17], ends = new int[48], minimumRow = new int[48];
        for (int x = 16; x < 32; x++) {
            boolean flat = true;
            for (int z = 16; z < 32; z++) flat &= grid[z * 48 + x] == minimum;
            if (flat) continue;
            for (int row = 0; row < 48; row++) {
                int best = Integer.MAX_VALUE, n = 0, middle = row * 48 + x;
                for (int dx = 0; dx <= 16; dx++) {
                    int h = Math.min(grid[middle - dx], grid[middle + dx]);
                    if (h >= best) continue;
                    rows[row * 17 + n] = best = h;
                    squares[row * 17 + n++] = dx * dx;
                    if (h == minimum) break;
                }
                ends[row] = row * 17 + n;
                minimumRow[row] = best;
            }
            // The preceding output often has the same lowest neighbor on a cliff face.
            int winnerRow = -1, winnerHeight = 0, winnerDx2 = 0;
            for (int z = 16; z < 32; z++) {
                int h = grid[z * 48 + x], nearest = 0;
                if (h == minimum) continue;
                double best = h;
                int priorSq = (z - winnerRow) * (z - winnerRow) + winnerDx2;
                if (priorSq <= 256 && winnerHeight + DISTANCE[priorSq] < best) {
                    best = winnerHeight + DISTANCE[priorSq];
                    nearest = priorSq;
                }
                for (int dz = -16; dz <= 16; dz++) {
                    int row = z + dz, base = row * 17, dy2 = dz * dz;
                    if (minimumRow[row] + DISTANCE[dy2] >= best) continue;
                    for (int k = base; k < ends[row]; k++) {
                        int sq = dy2 + squares[k];
                        if (sq > 256) break;
                        double candidate = rows[k] + DISTANCE[sq];
                        if (candidate < best) {
                            best = candidate;
                            nearest = sq;
                            winnerRow = row;
                            winnerHeight = rows[k];
                            winnerDx2 = squares[k];
                        }
                    }
                }
                result[(z - 16) * 16 + x - 16] = TAPER[nearest] * Math.min(core * .85, h - best);
            }
        }
        return result;
    }
}
