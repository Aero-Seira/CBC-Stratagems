package com.aeroseira.cbcstratagems.destruction;

import static org.junit.jupiter.api.Assertions.*;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class ClearedBlocksTest {
    record Face(BlockPos source, Direction outward) {}

    @Test
    void columnMasksMatchIndividualFacesAcrossChunkAndSectionSeams() {
        var cleared = new ClearedBlocks();
        var cells = new HashSet<BlockPos>();
        for (int x = -2; x <= 2; x++) for (int z = 14; z <= 17; z++) {
            for (int y = -18; y <= 1; y++) {
                if (x == 0 && y == -16 && z == 15) continue; // Surviving block inside the core.
                cleared.add(x, z, y, y);
                cells.add(new BlockPos(x, y, z));
            }
        }
        cleared.add(1, 15, -16, -1); // Overlapping whole run must leave one face per direction.
        var refilled = new BlockPos(-1, -1, 16);
        cleared.filled(refilled.getX(), refilled.getY(), refilled.getZ());
        cells.remove(refilled);
        assertFalse(cleared.contains(refilled));
        var expected = new HashSet<Face>();
        for (var p : cells) for (var side : Direction.values())
            if (!cells.contains(p.relative(side))) expected.add(new Face(p, side));

        var actual = new HashSet<Face>();
        while (cleared.pending()) cleared.visitColumn((x, base, z, mask, side) -> {
            for (int i = 0; i < 16; i++)
                if ((mask & 1 << i) != 0) assertTrue(actual.add(new Face(new BlockPos(x, base + i, z), side)));
        });
        assertEquals(expected, actual);
    }
}
