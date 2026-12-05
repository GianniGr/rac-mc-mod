package com.github.giannigr.racmc.games.rac1.asset.devastator;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1StaticAsset;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Separate authored launcher, live missile, and world ammo pickup roles, all from Novalis. */
public record Rac1DevastatorModels(Rac1AnimatedAsset launcher, Rac1StaticAsset missile,
                                  Rac1StaticAsset pickup) {
    public static final int LAUNCHER = 157;
    public static final int MISSILE = 153;
    public static final int AMMO_PICKUP = 204;

    public static Rac1DevastatorModels read(Rac1LevelAssets level) throws Exception {
        requireClass(level, MISSILE, 25);
        requireClass(level, AMMO_PICKUP, 44);
        var missile = Rac1AssetExtractor.readJointlessMoby(level, MISSILE);
        var pickup = Rac1AssetExtractor.readJointlessMoby(level, AMMO_PICKUP);
        if (missile.mesh().triangleCount() != 52 || pickup.mesh().triangleCount() != 164)
            throw new AssetFormatException("Unexpected Devastator missile or pickup geometry");
        return new Rac1DevastatorModels(readLauncher(level), missile, pickup);
    }

    public static Rac1AnimatedAsset readLauncher(Rac1LevelAssets level) throws Exception {
        requireClass(level, LAUNCHER, 26);
        var launcher = Rac1AssetExtractor.readGadgetAsset(level, LAUNCHER);
        if (launcher.skeleton().jointCount() != 23 || launcher.mesh().triangleCount() != 1526
                || !Arrays.equals(launcher.attachmentChain(0), new int[]{0, 1, 21}))
            throw new AssetFormatException("Unexpected Devastator mesh or muzzle chain");
        byte[] source = level.gadgetClass(LAUNCHER);
        var data = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
        var reader = MobyClassReader.of(source);
        int[] keyCounts = {30, 1, 1, 15};
        for (int slot = 0; slot < keyCounts.length; slot++) {
            int header = reader.sequenceOffset(slot);
            int keys = Byte.toUnsignedInt(data.get(header + 0x10));
            int triggers = Byte.toUnsignedInt(data.get(header + 0x12));
            if (keys != keyCounts[slot] || data.get(header + 0x11) != (byte) 0xff
                    || triggers != (slot == 0 ? 2 : 0))
                throw new AssetFormatException("Unexpected Devastator clip header");
            if (slot == 0) {
                int words = header + 0x1c + keys * 4;
                if (data.getInt(words) != (8 << 16 | 2) || data.getInt(words + 4) != (136 << 16 | 3)
                        || data.getFloat(header + 0x18) != .5f)
                    throw new AssetFormatException("Unexpected Devastator take-out trigger timeline");
            }
        }
        return launcher;
    }

    public static Rac1Animation sequence(Rac1AnimatedAsset launcher, int slot) {
        return Arrays.stream(launcher.animations()).filter(clip -> clip.name().equals("sequence_" + slot))
                .findFirst().orElseThrow();
    }

    private static void requireClass(Rac1LevelAssets level, int id, int texture) throws AssetFormatException {
        var matches = level.coreIndex().mobyClasses().stream().filter(entry -> entry.classNumber() == id).toList();
        if (level.level() != 1 || matches.size() != 1)
            throw new AssetFormatException("Missing or duplicate Novalis Devastator class " + id);
        var entry = matches.getFirst();
        if ((id == LAUNCHER ? entry.offset() != 0 : entry.offset() <= 0)
                || entry.textureCount() != 1 || (entry.textureSlots()[0] & 255) != texture)
            throw new AssetFormatException("Unexpected Devastator source carrier or texture for " + id);
    }
}
