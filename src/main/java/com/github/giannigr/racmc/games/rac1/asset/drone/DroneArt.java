package com.github.giannigr.racmc.games.rac1.asset.drone;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1StaticAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.word;

/** In-memory original class, HUD, particle and sound bindings from verified Novalis media. */
public final class DroneArt {
    public static final int ITEM_ID = 24;
    public static final int HELD_CLASS = 483;
    public static final int DRONE_CLASS = 479;
    public static final int AMMO_CLASS = 1447;
    public static final int ICON = 60024;
    public static final int ICON_FRAMES = 4;
    public static final int TRAIL_TYPE = 55;
    public static final int SPARK_TYPE = 11;
    public static final int PUFF_TYPE = 8;

    public record Particle(int id, Rac1Texture texture) {}
    public record Media(String sha1, Rac1AnimatedAsset held, Rac1AnimatedAsset drone, Rac1StaticAsset ammo,
                        List<Rac1Texture> icons, Particle trail, Particle spark, Particle puff,
                        List<Rac1AudioCatalog.Clip> sounds) {
        public Media {
            icons = List.copyOf(icons);
            sounds = List.copyOf(sounds);
        }

        public Rac1Texture activeIcon() { return icons.get(3); }
    }

    private DroneArt() {}

    public static Rac1AnimatedAsset readDrone(Rac1LevelAssets level) throws AssetFormatException {
        var drone = Rac1AssetExtractor.readAnimatedAsset(level, DRONE_CLASS);
        if (drone.skeleton().jointCount() != 10 || drone.mesh().triangleCount() != 472
                || !Arrays.equals(drone.attachmentChain(0), new int[]{0, 4, 5})
                || !Arrays.equals(drone.attachmentChain(1), new int[]{0, 6, 7})) {
            throw new AssetFormatException("Unexpected original class-479 drone");
        }
        return drone;
    }

    public static Rac1AnimatedAsset readAmmo(Rac1LevelAssets level) throws AssetFormatException {
        var ammo = Rac1AssetExtractor.readAnimatedAsset(level, AMMO_CLASS);
        if (ammo.mesh().triangleCount() != 208 || ammo.animations().length == 0)
            throw new AssetFormatException("Unexpected original class-1447 drone ammo");
        return ammo;
    }

    private static Rac1StaticAsset frozenAmmo(Rac1LevelAssets level) throws AssetFormatException {
        var source = readAmmo(level);
        var mesh = source.mesh();
        var positions = new float[mesh.positions().length];
        var normals = new float[positions.length];
        var skin = Rac1AnimationEvaluator.evaluate(source.skeleton(), source.animations()[0], 0, 1);
        Rac1AnimationEvaluator.pose(mesh, skin, positions, normals);
        return new Rac1StaticAsset(AMMO_CLASS, "drone_device_ammo",
                new Rac1Mesh(positions, normals, mesh.uvs(), mesh.indices(), mesh.materials()), source.textures());
    }

    public static Media read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == lease.revision()).findFirst().orElseThrow();
        var media = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return media;
    }

    /** Caller holds a valid image; also used by the both-region fixture. */
    static Media readVerified(Rac1DiscImage image, String sha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(1));
        var level = Rac1LevelAssets.load(image, 1);
        var held = Rac1AssetExtractor.readGadgetAsset(level, HELD_CLASS);
        if (held.skeleton().jointCount() != 2 || held.mesh().triangleCount() != 770
                || held.animations().length != 3 || held.animations()[1].keyCount() != 1) {
            throw new AssetFormatException("Unexpected original class-483 device");
        }
        var drone = readDrone(level);
        var ammo = frozenAmmo(level);
        var bank = new Rac1SoundBank(Rac1LevelData.read(image, header).soundBank(image));
        var effect = Rac1EffectBankImporter.read(level, sha1);
        return new Media(sha1, held, drone, ammo, icons(image, tables.bytes()),
                particle(effect, TRAIL_TYPE), particle(effect, SPARK_TYPE), particle(effect, PUFF_TYPE),
                sounds(level, bank));
    }

    private static Particle particle(com.github.giannigr.racmc.games.rac1.asset.effect.EffectBanks effect, int type)
            throws AssetFormatException {
        int id = Byte.toUnsignedInt(effect.definitions().storedSpan(type)[0]);
        return new Particle(id, effect.particles().decode(id));
    }

    private static List<Rac1Texture> icons(Rac1DiscImage image, byte[] toc) throws Exception {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int i = 0; i < banks.length; i++) {
            int expected = word(header, 0x54 + i * 4);
            if (expected < 0 || expected > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
            banks[i] = WadDecoder.decode(sectors(image, toc, 0x1500 + i * 8, 4 * 1024 * 1024), expected);
        }
        var icons = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (icons.size() != ICON_FRAMES || icons.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32)) {
            throw new AssetFormatException("Unexpected original Drone Device icon frames");
        }
        return icons;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int at, int limit)
            throws IOException, AssetFormatException {
        int sector = word(toc, at), count = word(toc, at + 4);
        if (sector <= 0 || count <= 0 || count > limit / 2048) throw new AssetFormatException("Invalid HUD sector range");
        return image.readSectors(sector, count);
    }

    private static List<Rac1AudioCatalog.Clip> sounds(Rac1LevelAssets level, Rac1SoundBank bank) throws Exception {
        var clips = new ArrayList<Rac1AudioCatalog.Clip>(4);
        var row = level.coreIndex().mobyClass(DRONE_CLASS);
        var blob = level.classBlob(row.offset());
        var index = level.coreIndex().bytes();
        String bankHash = bank.digest();
        for (int slot = 0; slot < 4; slot++) {
            var definition = Rac1SoundMap.resolve(index, blob, DRONE_CLASS, slot);
            var tone = bank.tone(definition.cue());
            var wave = tone.decoded();
            if (definition.cue() != 169 + slot || wave.repeat() || wave.pcm().length == 0)
                throw new AssetFormatException("Unexpected original drone cue " + slot);
            clips.add(new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                    tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(), tone.cue(),
                    wave.loopStart(), wave.loopEnd(), false));
        }
        return clips;
    }
}
