package com.github.giannigr.racmc.games.rac1.asset.pyrocitor;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectMeshAsset;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectMeshImporter;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Memory-only Novalis product decoded from a locally verified media handle. */
public record PyrocitorMedia(Rac1AnimatedAsset weapon, EffectMeshAsset ammo, EffectMeshAsset pilot,
                            List<Sprite> flame, List<Sprite> goldFlame, Sprite glow, Sprite spark,
                            List<Rac1AudioCatalog.Clip> clips) {
    public static final int LEVEL = 1;
    public static final int ITEM_ID = 16;
    public static final int WEAPON_CLASS = 176;
    public static final int AMMO_CLASS = 214;
    public static final int ICON = 60016;
    private static final int PILOT_CLASS = 179;
    private static final int FLAME_TYPE = 12;
    private static final int GLOW_TYPE = 24;
    private static final int SPARK_TYPE = 25;
    private static final int[] SAMPLE_COUNTS = {8708, 25928, 8708, 9268};

    public record Sprite(int id, Rac1Texture texture) {}

    public PyrocitorMedia {
        flame = List.copyOf(flame);
        goldFlame = List.copyOf(goldFlame);
        clips = List.copyOf(clips);
    }

    public static PyrocitorMedia load(Rac1DiscImage image, String sha1) throws Exception {
        var assets = Rac1LevelAssets.load(image, LEVEL);
        var header = Rac1LevelHeader.read(image, Rac1DiscTables.read(image).levelSector(LEVEL));
        var level = Rac1LevelData.read(image, header);
        var banks = Rac1EffectBankImporter.read(assets, sha1);
        // Type 12 uses the first eight records for the base flame; the gold variant has its own eight.
        byte[] flameIds = banks.definitions().storedSpan(FLAME_TYPE);
        byte[] glowIds = banks.definitions().storedSpan(GLOW_TYPE);
        if (flameIds.length < 16 || glowIds.length < 1) {
            throw new AssetFormatException("Missing Pyrocitor particle definitions");
        }
        var flame = new ArrayList<Sprite>(8);
        var goldFlame = new ArrayList<Sprite>(8);
        for (int i = 0; i < 8; i++) {
            int id = Byte.toUnsignedInt(flameIds[i]);
            flame.add(new Sprite(id, banks.particles().decode(id)));
        }
        Sprite spark = null;
        try {
            for (int i = 8; i < 16; i++) {
                int id = Byte.toUnsignedInt(flameIds[i]);
                goldFlame.add(new Sprite(id, banks.particles().decode(id)));
            }
            byte[] sparkIds = banks.definitions().storedSpan(SPARK_TYPE);
            if (sparkIds.length > 0) {
                int id = Byte.toUnsignedInt(sparkIds[0]);
                spark = new Sprite(id, banks.particles().decode(id));
            }
        } catch (AssetFormatException unavailable) {
            goldFlame.clear();
        }
        int glow = Byte.toUnsignedInt(glowIds[0]);
        return new PyrocitorMedia(readWeapon(assets), readAmmo(assets, sha1),
                readStatic(assets, sha1, PILOT_CLASS, 7104, 254, 216, 32, 2),
                flame, goldFlame, new Sprite(glow, banks.particles().decode(glow)), spark,
                readClips(assets, new Rac1SoundBank(level.soundBank(image))));
    }

    public static Rac1AnimatedAsset readWeapon(Rac1LevelAssets assets) throws Exception {
        var entry = assets.coreIndex().mobyClass(WEAPON_CLASS);
        if (assets.level() != LEVEL || entry == null || entry.offset() != 0
                || assets.gadgetClass(WEAPON_CLASS).length != 90928) {
            throw new AssetFormatException("Missing Novalis class 176 gadget");
        }
        var weapon = Rac1AssetExtractor.readGadgetAsset(assets, WEAPON_CLASS);
        if (weapon.skeleton().jointCount() != 22 || weapon.animations().length != 6
                || !Arrays.equals(weapon.attachmentChain(0), new int[]{0, 17})
                || weapon.mesh().positions().length != 1317 * 3 || weapon.mesh().indices().length != 1472 * 3
                || weapon.textures().length != 1 || !square(weapon.textures()[0], 128)) {
            throw new AssetFormatException("Unexpected Novalis class 176 art");
        }
        return weapon;
    }

    public static EffectMeshAsset readAmmo(Rac1LevelAssets assets, String sha1) throws AssetFormatException {
        return readStatic(assets, sha1, AMMO_CLASS, 8320, 234, 300, 64, 1);
    }

    private static EffectMeshAsset readStatic(Rac1LevelAssets assets, String sha1, int id,
            int size, int vertices, int triangles, int textureSize, int textureCount) throws AssetFormatException {
        var row = assets.coreIndex().mobyClass(id);
        if (assets.level() != LEVEL || row == null || row.offset() <= 0
                || assets.coreIndex().blockSize(row.offset()) != size) {
            throw new AssetFormatException("Missing Novalis Pyrocitor static class " + id);
        }
        var result = Rac1EffectMeshImporter.read(assets, sha1, id);
        if (result.mesh().positions().length != vertices * 3 || result.mesh().indices().length != triangles * 3
                || result.textures().size() != textureCount
                || result.textures().stream().anyMatch(texture -> !square(texture, textureSize))) {
            throw new AssetFormatException("Unexpected Novalis Pyrocitor static art " + id);
        }
        return result;
    }

    private static boolean square(Rac1Texture texture, int size) {
        return texture.width() == size && texture.height() == size;
    }

    private static List<Rac1AudioCatalog.Clip> readClips(Rac1LevelAssets assets, Rac1SoundBank bank) throws Exception {
        byte[] definition = assets.gadgetClass(WEAPON_CLASS);
        byte[] coreIndex = assets.coreIndex().bytes();
        String bankHash = bank.digest();
        var clips = new ArrayList<Rac1AudioCatalog.Clip>(4);
        for (int slot = 0; slot < SAMPLE_COUNTS.length; slot++) {
            var mapped = Rac1SoundMap.resolve(coreIndex, definition, WEAPON_CLASS, slot);
            var tone = bank.tone(mapped.cue());
            var decoded = tone.decoded();
            boolean loop = slot == 1;
            if (tone.cue() != 116 + slot || tone.grain() != 371 + slot
                    || mapped.metadata()[0x18] != (loop ? 1 : 0)
                    || decoded.repeat() != loop || decoded.loopStart() != (loop ? 6692 : -1)
                    || decoded.loopEnd() != SAMPLE_COUNTS[slot]) {
                throw new IOException("Unexpected Novalis Pyrocitor class cue " + slot);
            }
            clips.add(new Rac1AudioCatalog.Clip(decoded.pcm(), tone.sampleRate(), mapped.metadata(),
                    tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(), tone.cue(),
                    decoded.loopStart(), decoded.loopEnd(), decoded.repeat()));
        }
        return List.copyOf(clips);
    }
}
