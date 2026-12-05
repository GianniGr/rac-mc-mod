package com.github.giannigr.racmc.games.rac1.asset;

import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** In-memory import of four specific classes, the cable texture and three proven one-shots. */
public record SwingshotMedia(Rac1AnimatedAsset item, Rac1AnimatedAsset hook, Rac1AnimatedAsset pullTarget,
                             Rac1StaticAsset swingTarget, Rac1Texture cable, List<Rac1AudioCatalog.Clip> cues,
                             List<String> unavailable) {
    public static final int ITEM = 0xd0, HOOK = 0xd1, PULL_TARGET = 758, SWING_TARGET = 803;
    public static final int PULL_TARGET_TRIANGLES = 264, SWING_TARGET_TRIANGLES = 528;
    public static final int PULL_TARGET_KEYS = 9, PULL_TARGET_LOOP_FRAMES = 36;
    private static final int GADGET_LEVEL = 1, TARGET_LEVEL = 2, CABLE_FX = 0x0f;
    private static final String[] ADPCM = {
            "d4f253336d1867a2a549248f6ec9d39defe39b375e6f74b7ac2962f57f8c2901",
            "9bfd1ccf8d424e16d715098d198a6b49b3542e9faaae0d14a6d77b190db5a85d",
            "c1c77528089463697667244f3a35e7e0221035c7ef8a4247ee78ce6cbf511311"
    };
    private static final int[] SAMPLES = {19488, 7924, 14056};
    private static final String NTSC_BANK = "50e2f3ad91d16288ed2d4bd1da432e2824705c8b35d589e7a65ccf8da685f366";
    private static final String PAL_BANK = "2330fb88665d0ba255cf7359f7208be0cd433a86926a90320b90b98c671bc8dd";

    public SwingshotMedia {
        cues = List.copyOf(cues);
        unavailable = List.copyOf(unavailable);
    }

    public static SwingshotMedia read(Rac1MediaLease image) throws IOException {
        image.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == image.revision()).findFirst().orElseThrow();
        boolean pal = profile.revision() == Rac1DiscRevision.PAL_V2_00;
        var unavailable = new ArrayList<String>();
        var local = new ScopedRead(unavailable);
        var gadget = local.read("Novalis", () -> Rac1LevelAssets.load(image, GADGET_LEVEL));
        Rac1AnimatedAsset item = null;
        Rac1AnimatedAsset hook = null;
        Rac1Texture cable = null;
        List<Rac1AudioCatalog.Clip> cues = List.of();
        if (gadget != null) {
            item = local.read("item", () -> readItem(gadget, pal));
            hook = local.read("hook", () -> readHook(gadget, pal));
            cable = local.read("cable", () -> {
                var art = Rac1EffectBankImporter.read(gadget, profile.imageSha1()).fx().decode(CABLE_FX);
                if (art.width() != 64 || art.height() != 64) throw new AssetFormatException("Unexpected cable dimensions");
                return art;
            });
            var importedCues = local.read("cues", () -> readCues(image, gadget, pal ? PAL_BANK : NTSC_BANK));
            if (importedCues != null) cues = importedCues;
        }
        image.checkValid();
        var targets = local.read("Aridia", () -> Rac1LevelAssets.load(image, TARGET_LEVEL));
        Rac1AnimatedAsset pull = null;
        Rac1StaticAsset swing = null;
        if (targets != null) {
            pull = local.read("pull target", () -> {
                checkMoby(targets, PULL_TARGET, pal ? 0xda2240 : 0xda0e40, 5696);
                return validate(Rac1AssetExtractor.readAnimatedAsset(targets, PULL_TARGET),
                        1, PULL_TARGET_TRIANGLES, PULL_TARGET_KEYS);
            });
            swing = local.read("swing target", () -> {
                checkMoby(targets, SWING_TARGET, pal ? 0xe80b80 : 0xe7f780, 10176);
                var art = Rac1AssetExtractor.readJointlessMoby(targets, SWING_TARGET);
                if (art.mesh().triangleCount() != SWING_TARGET_TRIANGLES || art.textures().length != 1) {
                    throw new AssetFormatException("Swing target shape: " + art.mesh().triangleCount()
                            + " triangles, " + art.textures().length + " textures");
                }
                return art;
            });
        }
        image.checkValid();
        return new SwingshotMedia(item, hook, pull, swing, cable, cues, unavailable);
    }

    private static Rac1AnimatedAsset readItem(Rac1LevelAssets level, boolean pal) throws AssetFormatException {
        var entry = level.coreIndex().gadget(ITEM);
        if (entry == null || entry.offset() != (pal ? 0x16a7040 : 0x16a5380)
                || entry.compressedSize() != 15690) {
            throw new AssetFormatException("Unexpected original Swingshot gadget extent");
        }
        var art = validate(Rac1AssetExtractor.readGadgetAsset(level, ITEM), 20, 964, 10, 1, 1, 15, 1);
        if (!Arrays.equals(art.attachmentChain(0), new int[] {0, 3, 8, 9, 10, 11, 12, 15, 16, 17, 18})) {
            throw new AssetFormatException("Unexpected Swingshot joint-list 0");
        }
        return art;
    }

    private static Rac1AnimatedAsset readHook(Rac1LevelAssets level, boolean pal) throws AssetFormatException {
        checkMoby(level, HOOK, pal ? 0xc11dc0 : 0xc109c0, 12672);
        var art = validate(Rac1AssetExtractor.readAnimatedAsset(level, HOOK), 9, 470, 4, 1, 1, 6, 1, 1, 1, 1);
        var mesh = art.mesh();
        int[] materials = mesh.materials().clone();
        // Class d1 has six untextured triangles. Use a neutral material for those
        // faces so the mesh renderer doesn't treat them as a missing texture.
        for (int i = 0; i < materials.length; i++) {
            if (materials[i] == -1) materials[i] = 1;
            else if (materials[i] != 0) throw new AssetFormatException("Unexpected original Swingshot hook material");
        }
        var neutral = new Rac1Texture(1, 1, new byte[] {-1, -1, -1, -1});
        var converted = new Rac1SkinnedMesh(mesh.positions(), mesh.normals(), mesh.uvs(), mesh.indices(),
                materials, mesh.joints(), mesh.weights());
        int[][] attachments = new int[art.attachmentChainCount()][];
        Arrays.setAll(attachments, art::attachmentChain);
        return new Rac1AnimatedAsset(art.classNumber(), art.name(), converted, art.skeleton(), art.animations(),
                new Rac1Texture[] {art.textures()[0], neutral}, attachments);
    }

    private static void checkMoby(Rac1LevelAssets level, int id, int offset, int span) throws AssetFormatException {
        var entry = level.coreIndex().mobyClass(id);
        if (entry == null || entry.offset() != offset || level.coreIndex().blockSize(offset) != span) {
            throw new AssetFormatException("Unexpected Swingshot moby extent for class " + id);
        }
    }

    private static Rac1AnimatedAsset validate(Rac1AnimatedAsset art, int joints, int triangles, int... keys)
            throws AssetFormatException {
        if (art.skeleton().jointCount() != joints || art.mesh().triangleCount() != triangles
                || art.textures().length != 1) {
            throw new AssetFormatException("Class " + art.classNumber() + " shape: "
                    + art.skeleton().jointCount() + " joints, " + art.mesh().triangleCount() + " triangles, "
                    + art.textures().length + " textures");
        }
        for (int i = 0; i < keys.length; i++) {
            if (sequence(art, i).sourceTiming().headerTimes16().length != keys[i]) {
                throw new AssetFormatException("Unexpected original Swingshot sequence " + i);
            }
        }
        return art;
    }

    public static Rac1Animation sequence(Rac1AnimatedAsset art, int id) throws AssetFormatException {
        String name = "sequence_" + id;
        for (var clip : art.animations()) {
            if (clip.name().equals(name)) return clip;
        }
        throw new AssetFormatException("Missing original Swingshot " + name);
    }

    private static List<Rac1AudioCatalog.Clip> readCues(Rac1MediaLease image, Rac1LevelAssets level, String expectedBank)
            throws Exception {
        var header = Rac1LevelHeader.read(image, Rac1DiscTables.read(image).levelSector(GADGET_LEVEL));
        var bank = new Rac1SoundBank(Rac1LevelData.read(image, header).soundBank(image));
        var result = new ArrayList<Rac1AudioCatalog.Clip>(ADPCM.length);
        byte[] blob = level.gadgetClass(ITEM);
        if (blob.length != 35712) throw new IOException("Unexpected decoded Swingshot gadget extent");
        String bankHash = bank.digest();
        if (!expectedBank.equals(bankHash)) throw new IOException("Unexpected Novalis Swingshot sound bank");
        for (int slot = 0; slot < ADPCM.length; slot++) {
            var definition = Rac1SoundMap.resolve(level.coreIndex().bytes(), blob, ITEM, slot);
            if (definition.cue() != 144 + slot) throw new IOException("Unexpected Swingshot cue remap");
            var tone = bank.tone(definition.cue());
            var wave = tone.decoded();
            if (tone.grain() != 418 + slot || tone.centerNote() != 72 || tone.fine() != 0
                    || !ADPCM[slot].equals(tone.adpcmHash()) || wave.repeat() || wave.loopStart() != -1
                    || wave.loopEnd() != SAMPLES[slot]) throw new IOException("Unexpected Swingshot tone");
            result.add(new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                    tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(), tone.cue(),
                    wave.loopStart(), wave.loopEnd(), false));
        }
        return result;
    }

    @FunctionalInterface
    private interface Import<T> {
        T read() throws Exception;
    }

    private record ScopedRead(List<String> unavailable) {
        <T> T read(String role, Import<T> importer) {
            try {
                return importer.read();
            } catch (Exception problem) {
                // Log the role/type once when the generation publishes; no disc path or bytes.
                unavailable.add(role + ": " + (problem instanceof AssetFormatException
                        ? problem.getMessage() : problem.getClass().getSimpleName()));
                return null;
            }
        }
    }
}
