package com.aeroseira.cbcstratagems.destruction;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.util.BitSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;

/** Six exposed faces of the union of cleared runs. Each 16-bit operation compares two whole columns. */
final class ClearedBlocks {
    interface Boundary {
        void accept(int x, int baseY, int z, int mask, Direction outward);
    }

    private static final Direction[] SIDES = Direction.values();

    private static final class Section {
        final short[] removed = new short[256];
        final BitSet dirty = new BitSet(256);
    }

    private final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();
    private final LongArrayFIFOQueue pending = new LongArrayFIFOQueue();

    void add(int x, int z, int lo, int hi) {
        long key = SectionPos.asLong(x >> 4, lo >> 4, z >> 4);
        var section = sections.computeIfAbsent(key, ignored -> new Section());
        int c = (z & 15) * 16 + (x & 15);
        if (section.dirty.isEmpty()) pending.enqueue(key);
        section.dirty.set(c);
        section.removed[c] |= (short) ((0xffff << (lo & 15)) & (0xffff >>> (15 - (hi & 15))));
    }

    // A fluid tick, a player or a mod can refill a hole between the carve and boundary passes.
    void filled(int x, int y, int z) {
        if ((mask(x, y, z) & 1 << (y & 15)) == 0) return;
        long key = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
        sections.get(key).removed[(z & 15) * 16 + (x & 15)] &= (short) ~(1 << (y & 15));
        for (var side : SIDES) {
            int nx = x + side.getStepX(), ny = y + side.getStepY(), nz = z + side.getStepZ();
            if ((mask(nx, ny, nz) & 1 << (ny & 15)) == 0) continue;
            long neighbor = SectionPos.asLong(nx >> 4, ny >> 4, nz >> 4);
            var s = sections.get(neighbor);
            if (s.dirty.isEmpty()) pending.enqueue(neighbor);
            s.dirty.set((nz & 15) * 16 + (nx & 15));
        }
    }

    boolean contains(BlockPos p) {
        return (mask(p.getX(), p.getY(), p.getZ()) & 1 << (p.getY() & 15)) != 0;
    }

    private int mask(int x, int y, int z) {
        var s = sections.get(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
        return s == null ? 0 : Short.toUnsignedInt(s.removed[(z & 15) * 16 + (x & 15)]);
    }

    boolean pending() { return !pending.isEmpty(); }

    void visitColumn(Boundary boundary) {
        long key = pending.firstLong();
        var section = sections.get(key);
        int c = section.dirty.nextSetBit(0);
        section.dirty.clear(c);
        if (section.dirty.isEmpty()) pending.dequeueLong();
        int x = SectionPos.x(key) * 16 + (c & 15), y = SectionPos.y(key) * 16, z = SectionPos.z(key) * 16 + (c >> 4);
        int cells = Short.toUnsignedInt(section.removed[c]);
        for (var side : SIDES) {
            int covered = switch (side) {
                case UP -> (cells >>> 1) | (mask(x, y + 16, z) << 15);
                case DOWN -> (cells << 1) | (mask(x, y - 16, z) >>> 15);
                default -> mask(x + side.getStepX(), y, z + side.getStepZ());
            };
            int exposed = cells & ~covered;
            if (exposed != 0) boundary.accept(x, y, z, exposed, side);
        }
    }

    void clear() {
        sections.clear();
        pending.clear();
    }
}
