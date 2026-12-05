package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectMeshAsset;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectMeshImporter;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1NanotechImporter;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

/** Source texture selectors are scoped to the Novalis particle bank. */
record DevastatorFxAssets(String sha1, List<EffectGpuCatalog.CpuTexture> textures, EffectMeshAsset flash,
                          List<Integer> blastStart, List<Integer> blastEnd) {
    static final int TRAIL_DARK = 0, RING = 0, SPARK = 7, STREAK = 7, SMOKE = 36;
    static final int FIRST_BLAST_PUFF = 1, BLAST_PUFF_FRAMES = 10;

    static DevastatorFxAssets read(Rac1MediaLease lease, Rac1LevelAssets level, String sha1) throws Exception {
        var banks = Rac1EffectBankImporter.read(level, sha1);
        var definitions = banks.definitions();
        if (level.level() != 1
                || Byte.toUnsignedInt(definitions.storedSpan(44)[0]) != SMOKE
                || Byte.toUnsignedInt(definitions.storedSpan(23)[0]) != TRAIL_DARK
                || Byte.toUnsignedInt(definitions.storedSpan(21)[0]) != SPARK
                || Byte.toUnsignedInt(definitions.storedSpan(15)[0]) != STREAK
                || Byte.toUnsignedInt(definitions.storedSpan(11)[0]) != RING
                || !Arrays.equals(definitions.storedSpan(8), new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10}))
            throw new AssetFormatException("Unexpected Novalis Devastator particle definitions");
        var ids = new TreeSet<>(List.of(SMOKE, TRAIL_DARK, SPARK, STREAK, RING));
        for (int id = FIRST_BLAST_PUFF; id < FIRST_BLAST_PUFF + BLAST_PUFF_FRAMES; id++) ids.add(id);
        var textures = new ArrayList<EffectGpuCatalog.CpuTexture>();
        for (int id : ids) textures.add(new EffectGpuCatalog.CpuTexture(particle(sha1, id), banks.particles().decode(id)));
        // The NTSC Devastator rows match the shared effect color pair byte-for-byte.
        // Select the identical, independently verified shared pair on PAL.
        int palette = lease.revision() == Rac1DiscRevision.PAL_V2_00 ? 0x20bb10 : 0x20aa50;
        var colors = Rac1NanotechImporter.readVerifiedTables(lease, new int[]{palette, palette + 24},
                new int[]{24, 24}, new String[]{
                        "e019c6a0bb2d2d7e0bc2021f13e1035bcdba1383d48a89e3da9518a52721ede4",
                        "92071b73ac6c6d5be115568043cb2c5f5d4ca394584c3bdc2359cbcb6e85f103"});
        return new DevastatorFxAssets(sha1, List.copyOf(textures), Rac1EffectMeshImporter.read(level, sha1, 112),
                rgbaWords(colors[0]), rgbaWords(colors[1]));
    }

    private static List<Integer> rgbaWords(byte[] bytes) {
        var data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        var words = new ArrayList<Integer>(6);
        while (data.hasRemaining()) words.add(data.getInt());
        return List.copyOf(words);
    }

    static EffectAssetRef particle(String sha1, int texture) {
        return new EffectAssetRef(sha1, 1, EffectAssetRef.Bank.PARTICLE, texture);
    }
}
