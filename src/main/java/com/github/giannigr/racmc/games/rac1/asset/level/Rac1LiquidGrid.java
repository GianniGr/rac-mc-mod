package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Source geometry for one original liquid grid, in authored block and strip order. */
public record Rac1LiquidGrid(float initialHeight, float cullDistanceSquared, List<Block> blocks) {
    static final int BLOCK_CELLS = 7;
    private static final int BLOCK_POINTS = BLOCK_CELLS + 1;
    private static final int STRIP_VERTICES = 124;
    private static final int POINT_BYTES = 2 * Float.BYTES;
    static final int ORDER_BYTES = STRIP_VERTICES * Short.BYTES;
    static final int ST_BYTES = STRIP_VERTICES * POINT_BYTES;
    private static final int COLORS_OFFSET = 0x10;
    static final int COLOR_BLOCK_BYTES = 0x200;

    public record Vertex(float x, float y, float s, float t, int gsRgba) {}

    public record Block(int id, float centerX, float centerY, List<Vertex> strip) {
        public Block { strip = List.copyOf(strip); }
    }

    private record StripPoint(int column, int row, float s, float t) {}

    public Rac1LiquidGrid { blocks = List.copyOf(blocks); }

    /**
     * Applies the strict 3D block-center range test in source units, using the current source
     * height. The class still owns its camera gate and any other native visibility checks.
     */
    public List<Block> blocksInRange(float eyeX, float eyeY, float eyeZ, float height) {
        float dz = height - eyeZ;
        return blocks.stream().filter(block -> {
            float dx = block.centerX - eyeX;
            float dy = block.centerY - eyeY;
            return dx * dx + dy * dy + dz * dz < cullDistanceSquared;
        }).toList();
    }

    /**
     * Assembles one grid from bounded input spans. The edition reader resolves their addresses
     * and supplies the ST values as consumed (including any initializer scale).
     */
    static Rac1LiquidGrid decode(float x, float y, float z, float dx, float dy, int width, int height,
                                 float distanceSquared, ByteBuffer flags, ByteBuffer colors,
                                 ByteBuffer order, ByteBuffer st) throws AssetFormatException {
        float farX = x + width * dx;
        float farY = y + height * dy;
        require(width > 0 && height > 0 && width % BLOCK_CELLS == 0 && height % BLOCK_CELLS == 0
                        && farX > x && farY > y && Float.isFinite(farX) && Float.isFinite(farY)
                        && Float.isFinite(z) && distanceSquared > 0 && Float.isFinite(distanceSquared),
                "Invalid liquid grid extent");
        int columns = width / BLOCK_CELLS;
        long count = (long) columns * (height / BLOCK_CELLS);
        require(fits(flags, 0, count) && fits(colors, 0, count * COLOR_BLOCK_BYTES)
                        && fits(order, 0, ORDER_BYTES) && fits(st, 0, ST_BYTES),
                "Invalid liquid grid input spans");

        var points = new ArrayList<StripPoint>(STRIP_VERTICES);
        for (int i = 0; i < STRIP_VERTICES; i++) {
            int offset = order.getShort(i * Short.BYTES);
            require(offset >= 0 && offset % POINT_BYTES == 0 && offset / POINT_BYTES < BLOCK_POINTS * BLOCK_POINTS,
                    "Invalid liquid grid strip point");
            int point = offset / POINT_BYTES;
            float s = st.getFloat(i * POINT_BYTES);
            float t = st.getFloat(i * POINT_BYTES + Float.BYTES);
            require(Float.isFinite(s) && Float.isFinite(t), "Non-finite liquid grid ST");
            points.add(new StripPoint(point % BLOCK_POINTS, point / BLOCK_POINTS, s, t));
        }

        var blocks = new ArrayList<Block>();
        for (int id = 0; id < count; id++) {
            if (flags.get(id) == 0) continue;
            int col = (id % columns) * BLOCK_CELLS;
            int row = (id / columns) * BLOCK_CELLS;
            var strip = new ArrayList<Vertex>(STRIP_VERTICES);
            for (int i = 0; i < points.size(); i++) {
                var point = points.get(i);
                int rgba = colors.getInt(id * COLOR_BLOCK_BYTES + COLORS_OFFSET + i * Integer.BYTES);
                strip.add(new Vertex(x + (col + point.column) * dx, y + (row + point.row) * dy, point.s, point.t, rgba));
            }
            blocks.add(new Block(id, x + (col + BLOCK_CELLS * .5f) * dx, y + (row + BLOCK_CELLS * .5f) * dy, strip));
        }
        return new Rac1LiquidGrid(z, distanceSquared, blocks);
    }
}
