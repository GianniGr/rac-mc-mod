package com.github.giannigr.racmc.games.rac1.asset.ryno;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1StaticAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectTextureBank;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.word;

/** Original Novalis roles. Decoding consumes only an admitted local image and retains no disk cache. */
public final class RynoArt {
    public static final int ITEM_ID = 23, ICON = 60023;
    public static final int LAUNCHER_CLASS = 454, MISSILE_CLASS = 457, AMMO_CLASS = 1438, FLASH_CLASS = 112;
    public static final int AMMO_OFFER_FRAME = 2, ACTIVE_FRAME = 3;
    public static final int TRAIL = 0, STREAK = 7, MARKER = 0x23;
    private static final byte[] PUFFS = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};

    public record Media(String discSha1, Rac1AnimatedAsset launcher, Rac1StaticAsset ammo,
                        Rac1StaticAsset missile, Rac1StaticAsset flash, List<Rac1Texture> icons,
                        Map<EffectAssetRef, Rac1Texture> effects, RynoAudio audio) {
        public Media {
            icons = List.copyOf(icons);
            effects = Map.copyOf(effects);
        }
    }

    private RynoArt() {}

    public static Media read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == lease.revision()).findFirst().orElseThrow();
        var result = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return result;
    }

    static Media readVerified(Rac1DiscImage image, String imageSha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(1));
        var container = Rac1LevelData.read(image, header);
        var level = Rac1LevelAssets.load(image, 1);
        var launcher = Rac1AssetExtractor.readGadgetAsset(level, LAUNCHER_CLASS);
        if (launcher.skeleton().jointCount() != 11 || launcher.mesh().triangleCount() != 1676
                || launcher.animations().length != 3 || launcher.animations()[0].sourceTiming().headerTimes16().length != 10
                || launcher.animations()[1].keyCount() != 1 || launcher.textures().length != 1) {
            throw new AssetFormatException("Unexpected original R.Y.N.O. launcher");
        }
        for (int barrel = 0; barrel < 9; barrel++) {
            if (!Arrays.equals(launcher.attachmentChain(barrel), new int[]{0, 1, 2 + barrel})) {
                throw new AssetFormatException("Unexpected original R.Y.N.O. barrel chain");
            }
        }
        var flash = Rac1AssetExtractor.readJointlessMoby(level, FLASH_CLASS);
        return new Media(imageSha1, launcher, ammo(level), posedMoby(level, MISSILE_CLASS, 2, 184, 1), flash,
                icons(image, tables.bytes()), effects(level, imageSha1), RynoAudio.read(level, container.soundBank(image)));
    }

    /** The asset is posed from its single authored key before inventory or kiosk static submission. */
    public static Rac1StaticAsset ammo(Rac1LevelAssets level) throws AssetFormatException {
        return posedMoby(level, AMMO_CLASS, 1, 190, 2);
    }

    private static Rac1StaticAsset posedMoby(Rac1LevelAssets level, int id, int joints, int triangles, int textures)
            throws AssetFormatException {
        var asset = Rac1AssetExtractor.readAnimatedAsset(level, id);
        var source = asset.mesh();
        if (level.level() != 1 || asset.skeleton().jointCount() != joints || source.triangleCount() != triangles
                || asset.textures().length != textures || asset.animations().length != 1
                || asset.animations()[0].keyCount() != 1) {
            throw new AssetFormatException("Unexpected original R.Y.N.O. prop class " + id);
        }
        var pose = Rac1AnimationEvaluator.evaluate(asset.skeleton(), asset.animations()[0], 0, 1);
        var vertices = new float[source.positions().length];
        var normals = new float[vertices.length];
        Rac1AnimationEvaluator.pose(source, pose, vertices, normals);
        return new Rac1StaticAsset(id, asset.name(),
                new Rac1Mesh(vertices, normals, source.uvs(), source.indices(), source.materials()), asset.textures());
    }

    public static List<Rac1Texture> icons(Rac1DiscImage image, byte[] toc)
            throws IOException, AssetFormatException, WadFormatException {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int bank = 0; bank < banks.length; bank++) {
            int expected = word(header, 0x54 + bank * 4);
            if (expected < 0 || expected > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
            banks[bank] = WadDecoder.decode(sectors(image, toc, 0x1500 + bank * 8, 4 * 1024 * 1024), expected);
        }
        var frames = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (frames.size() != 4 || frames.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32)) {
            throw new AssetFormatException("Unexpected original R.Y.N.O. HUD icon (" + frames.size()
                    + " frames, expected four 32×32 frames)");
        }
        return frames;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int offset, int max)
            throws AssetFormatException, IOException {
        int first = word(toc, offset), count = word(toc, offset + 4);
        if (first <= 0 || count <= 0 || count > max / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(first, count);
    }

    private static Map<EffectAssetRef, Rac1Texture> effects(Rac1LevelAssets level, String sha1)
            throws AssetFormatException {
        var banks = Rac1EffectBankImporter.read(level, sha1);
        var definitions = banks.definitions();
        if (definitions.storedSpan(4)[0] != TRAIL || definitions.storedSpan(15)[0] != STREAK
                || !Arrays.equals(definitions.storedSpan(8), PUFFS)) {
            throw new AssetFormatException("Unexpected original R.Y.N.O. FX definition");
        }
        var textures = new LinkedHashMap<EffectAssetRef, Rac1Texture>();
        add(textures, banks.particles(), TRAIL);
        for (int puff : PUFFS) add(textures, banks.particles(), puff);
        add(textures, banks.fx(), MARKER);
        return textures;
    }

    public static int puffFrame(double fraction) {
        return PUFFS[(int) (Math.clamp(fraction, 0, 1) * (PUFFS.length - 1))];
    }

    private static void add(Map<EffectAssetRef, Rac1Texture> textures, EffectTextureBank bank, int index)
            throws AssetFormatException {
        var source = bank.source();
        textures.put(new EffectAssetRef(source.discSha1(), source.sourceLevel(), source.bank(), index), bank.decode(index));
    }
}
