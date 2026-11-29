// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import java.util.Comparator;
import java.util.PriorityQueue;

/** Merge sorted rows of the positive quadrant, rotating each lattice point through all four quadrants. */
final class CraterRings {
    private static final class Row {
        final int x;
        int z;
        Row(int x) { this.x = x; }
        int squared() { return x * x + z * z; }
    }
    private final PriorityQueue<Row> rows = new PriorityQueue<>(Comparator.comparingInt(Row::squared)
            .thenComparingInt(row -> row.x));
    private final double limit;
    private int rotation;
    private boolean origin = true;

    CraterRings(double range) {
        limit = Math.pow(range / 4, 2);
        for (int x = 1; x * x <= limit; x++) rows.add(new Row(x));
    }

    boolean hasNext() { return origin || !rows.isEmpty(); }
    int squared() { return origin ? 0 : rows.element().squared(); }
    int x() {
        if (origin) return 0;
        var p = rows.element();
        return switch (rotation) { case 0 -> p.x; case 1 -> -p.z; case 2 -> -p.x; default -> p.z; };
    }
    int z() {
        if (origin) return 0;
        var p = rows.element();
        return switch (rotation) { case 0 -> p.z; case 1 -> p.x; case 2 -> -p.z; default -> -p.x; };
    }
    void advance() {
        if (origin) { origin = false; return; }
        if (++rotation < 4) return;
        rotation = 0;
        var row = rows.remove();
        row.z++;
        if (row.squared() <= limit) rows.add(row);
    }
}
