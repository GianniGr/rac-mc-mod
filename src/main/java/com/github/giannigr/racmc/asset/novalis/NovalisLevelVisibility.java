package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelDecode.require;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.u16;

import com.github.giannigr.racmc.asset.AssetFormatException;
import java.nio.ByteBuffer;
import java.util.BitSet;

/** Level 01 precomputed camera visibility. ReRAC ae1e343, occlusion_rac1.md §1/3. */
public final class NovalisLevelVisibility {
    public static final int ALL_VISIBLE = -1;
    public static final int ALWAYS_VISIBLE = 1023;
    private static final int MASK_BYTES = 128;
    private static final int MAX_MASKS = 8192;
    private final ByteBuffer grid;
    private final int masksOffset;
    private final int masks;
    private final int cells;

    private NovalisLevelVisibility(ByteBuffer grid, int masksOffset, int masks, int cells) {
        this.grid = grid;
        this.masksOffset = masksOffset;
        this.masks = masks;
        this.cells = cells;
    }

    static NovalisLevelVisibility read(ByteBuffer input) throws AssetFormatException {
        require(fits(input, 0, 8), "Truncated Novalis visibility grid");
        int masksOffset = input.getInt(0);
        require(masksOffset >= 8 && masksOffset % 4 == 0 && masksOffset < input.limit(),
                "Invalid Novalis visibility mask offset");
        int maskCount = (input.limit() - masksOffset) / MASK_BYTES;
        require(maskCount > 0 && maskCount <= MAX_MASKS && (input.limit() - masksOffset) % MASK_BYTES <= 63,
                "Invalid Novalis visibility mask count");
        var known = new BitSet(maskCount);
        int cellCount = 0;
        int zCount = count(input, 4, masksOffset);
        for (int z = 0; z < zCount; z++) {
            int yNode = u16(input, 8 + z * 2) * 4;
            if (yNode == 0) continue;
            int yCount = count(input, yNode, masksOffset);
            for (int y = 0; y < yCount; y++) {
                int xNode = u16(input, yNode + 4 + y * 2) * 4;
                if (xNode == 0) continue;
                int xCount = count(input, xNode, masksOffset);
                for (int x = 0; x < xCount; x++) {
                    int mask = u16(input, xNode + 4 + x * 2);
                    if (mask == 0xffff) continue;
                    require(mask < maskCount && cellCount < 60_000, "Invalid Novalis camera cell");
                    known.set(mask);
                    cellCount++;
                }
            }
        }
        require(known.cardinality() == maskCount, "Unreferenced Novalis visibility masks");
        byte[] copy = new byte[masksOffset + maskCount * MASK_BYTES];
        input.get(0, copy);
        return new NovalisLevelVisibility(NovalisRoomMedia.view(copy), masksOffset, maskCount, cellCount);
    }

    private static int count(ByteBuffer input, int node, int limit) throws AssetFormatException {
        require(node >= 4 && node <= limit - 4, "Invalid Novalis visibility node");
        int count = u16(input, node + 2);
        require(count <= 256 && node + 4 + count * 2 <= limit, "Truncated Novalis visibility node");
        return count;
    }

    public int maskCount() { return masks; }

    public int cellCount() { return cells; }

    /** Missing cell, non-finite position or outside the native grid uses conservative visibility. */
    public int maskAt(double x, double y, double z) {
        if (!(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z))) return ALL_VISIBLE;
        int yNode = slot(4, (int) (z / 4));
        if (yNode == 0xffff || yNode == 0) return ALL_VISIBLE;
        int xNode = slot(yNode * 4, (int) (y / 4));
        if (xNode == 0xffff || xNode == 0) return ALL_VISIBLE;
        int mask = slot(xNode * 4, (int) (x / 4));
        return mask == 0xffff ? ALL_VISIBLE : mask;
    }

    private int slot(int node, int coordinate) {
        int index = coordinate - u16(grid, node);
        return index >= 0 && index < u16(grid, node + 2) ? u16(grid, node + 4 + index * 2) : 0xffff;
    }

    public boolean visible(int mask, int bit) {
        if (bit < 0 || bit > ALWAYS_VISIBLE) return false;
        return bit == ALWAYS_VISIBLE || mask == ALL_VISIBLE || mask >= 0 && mask < masks
                && (grid.get(masksOffset + mask * MASK_BYTES + bit / 8) & (1 << (bit % 8))) != 0;
    }
}
