package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

/** Level 05 ripple coverage and initial water-controller state, read only from verified media. */
public final class RilgarWaterMedia {
    private static final int WATER_CLASS = 831;
    private static final int TILE_COUNT = 48;
    private static final int PARAMETER_SIZE = 48;

    public record Patch(int id, int mask, float x, float y, float z, float scale, float low, float high,
                        boolean opened, boolean flood, int trigger) {
        /** The controller's initialization and idle visibility, before any gate or flood trigger. */
        public double initialSurface() {
            if (flood) return z > low && z < high ? z : Double.NaN;
            if (trigger >= 0) return low;
            return opened ? z + 4.5 : z;
        }
    }

    private RilgarWaterMedia() {}

    public static List<Patch> load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.RILGAR_RACE_COURSE);
        var overlay = source.overlay(lease);
        // L05's class 831 update uses an unsigned halfword load with index << 1.
        int address = lease.revision() == Rac1DiscRevision.NTSC_U_V1_00 ? 0x20b380 : 0x20b6c0;
        var masks = readMasks(overlay, address);
        var gameplay = source.gameplay();
        int parameters = gameplay.getInt(0x54);
        int data = gameplay.getInt(0x58);
        int end = gameplay.limit();
        for (int field = 0; field < 36 * Integer.BYTES; field += Integer.BYTES) {
            int section = gameplay.getInt(field);
            if (section > data) end = Math.min(end, section);
        }
        require(parameters > 0 && parameters < data && data < end && end <= gameplay.limit(),
                "Invalid Rilgar liquid parameter sections");
        var placements = Rac1LevelDecode.table(gameplay, 0x44, source.profile().mobys(), Rac1LevelMobys.STRIDE);
        var result = new Patch[TILE_COUNT];
        int controllers = 0;
        for (int at = 0; at < placements.limit(); at += Rac1LevelMobys.STRIDE) {
            if (placements.getInt(at + 0x18) != WATER_CLASS) continue;
            int parameter = placements.getInt(at + 0x58);
            long row = parameters + 8L * parameter;
            require(parameter >= 0 && row >= parameters && row + 8 <= data, "Invalid Rilgar liquid parameter index");
            int offset = gameplay.getInt((int) row);
            int size = gameplay.getInt((int) row + 4);
            require(offset >= 0 && size == PARAMETER_SIZE && (long) data + offset + size <= end,
                    "Invalid Rilgar liquid parameter extent");
            int base = data + offset;
            int id = gameplay.getInt(base + 0x14);
            int opened = gameplay.getInt(base + 8);
            int flood = gameplay.getInt(base + 0x0c);
            int trigger = gameplay.getInt(base + 0x10);
            float high = finite(gameplay.getFloat(base), 160);
            float low = finite(gameplay.getFloat(base + 4), 160);
            require(id >= 0 && id < TILE_COUNT && opened >= 0 && opened <= 1 && flood >= 0 && flood <= 1
                            && trigger >= -1 && trigger < source.profile().mobys() && high >= low,
                    "Invalid Rilgar liquid controller state");
            float scale = finite(placements.getFloat(at + 0x1c), 3);
            require(scale > 0, "Invalid Rilgar liquid tile scale");
            var patch = new Patch(id, masks[id], finite(placements.getFloat(at + 0x30), 512),
                    finite(placements.getFloat(at + 0x34), 512), finite(placements.getFloat(at + 0x38), 160),
                    scale, low, high, opened == 1, flood == 1, trigger);
            require(result[id] == null || patch.equals(result[id]), "Inconsistent duplicate Rilgar liquid tile");
            result[id] = patch;
            controllers++;
        }
        require(controllers == 52 && Arrays.stream(result).allMatch(patch -> patch != null),
                "Incomplete Rilgar liquid tile set");
        lease.checkValid();
        return List.of(result);
    }

    private static float finite(float value, float maximum) throws AssetFormatException {
        require(Float.isFinite(value) && value >= 0 && value <= maximum, "Invalid Rilgar liquid coordinate or height");
        return value;
    }

    private static int[] readMasks(ByteBuffer overlay, int address) throws AssetFormatException {
        require(fits(overlay, 0, 16), "Missing Rilgar overlay section");
        int entry = overlay.getInt(12);
        int at = 0;
        for (int count = 0; count < 32 && fits(overlay, at, 16) && overlay.getInt(at + 12) == entry; count++) {
            int start = overlay.getInt(at);
            int size = overlay.getInt(at + 4);
            int type = overlay.getInt(at + 8);
            require(start > 0 && size > 0 && (type == 1 || type == 8) && fits(overlay, at + 16, size),
                    "Invalid Rilgar overlay section");
            long offset = (long) address - start;
            if (offset >= 0 && offset + TILE_COUNT * 2 <= size) {
                var masks = new int[TILE_COUNT];
                for (int i = 0; i < masks.length; i++) masks[i] = Short.toUnsignedInt(overlay.getShort(at + 16 + (int) offset + i * 2));
                return masks;
            }
            at += 16 + size;
        }
        throw new AssetFormatException("Missing Rilgar ripple masks");
    }
}
