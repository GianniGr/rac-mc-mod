package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.games.rac1.asset.shop.Rac1ShopEnvironmentMaps;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopMetalGeometry;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1LayeredBurst;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import java.util.EnumMap;
import java.util.Map;

/** Client-only, in-memory supplement to the normal imported weapon assets. */
record Rac1GoldWeaponArt(Rac1Texture environment, Map<Rac1GoldWeapon, Metal> overlays,
                         Map<Rac1GoldWeapon, Rac1Texture> icons, Rac1AnimatedAsset decoy,
                         Map<Rac1GoldWeapon, Rac1AudioCatalog.OneShot> sounds) {
    static final int GOLD_ICON_FRAME = 4;
    static final int GOLD_DECOY_CLASS = 1900;

    record Source(int gadgetClass, int itemId) {}

    /** The patched material is a specific AD-GIF write, not a texture selector on every draw. */
    record Metal(int gadgetClass, Rac1ShopMetalGeometry geometry, int packet, int block) {
        boolean usesGold(Rac1ShopMetalGeometry.Triangle triangle) {
            return triangle.materialPacket() == packet && triangle.materialBlock() == block;
        }
    }

    Rac1GoldWeaponArt {
        overlays = Map.copyOf(overlays);
        icons = Map.copyOf(icons);
        sounds = Map.copyOf(sounds);
    }

    static Rac1GoldWeaponArt read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var result = readVerified(lease);
        lease.checkValid();
        return result;
    }

    static Rac1GoldWeaponArt readVerified(Rac1DiscImage image) throws Exception {
        var level = Rac1LevelAssets.load(image, 1);
        var tables = Rac1DiscTables.read(image);
        var environment = Rac1ShopEnvironmentMaps.readGold(level);
        var decoder = Rac1HudImporter.readBanks(image, tables.bytes());
        var overlays = new EnumMap<Rac1GoldWeapon, Metal>(Rac1GoldWeapon.class);
        var icons = new EnumMap<Rac1GoldWeapon, Rac1Texture>(Rac1GoldWeapon.class);
        for (var weapon : Rac1GoldWeapon.values()) {
            var source = source(weapon);
            var frames = decoder.decode(60000 + source.itemId());
            if (frames.size() != GOLD_ICON_FRAME + 1)
                throw new AssetFormatException("Unexpected original weapon icon frame count");
            var icon = frames.get(GOLD_ICON_FRAME);
            if (icon.width() != 32 || icon.height() != 32)
                throw new AssetFormatException("Unexpected original Gold weapon icon size");
            icons.put(weapon, icon);
            var overlay = readOverlay(level, source.gadgetClass(), weapon == Rac1GoldWeapon.DECOY_GLOVE);
            if (overlay != null) overlays.put(weapon, overlay);
        }
        var decoy = Rac1AssetExtractor.readAnimatedAsset(level, GOLD_DECOY_CLASS);
        if (decoy.skeleton().jointCount() != 62 || decoy.animations().length < 3)
            throw new AssetFormatException("Unexpected original Gold Decoy rig");
        var sounds = new EnumMap<Rac1GoldWeapon, Rac1AudioCatalog.OneShot>(Rac1GoldWeapon.class);
        try {
            var data = Rac1LevelData.read(image, Rac1LevelHeader.read(image, tables.levelSector(1)));
            byte[] audio = data.soundBank(image);
            var bank = new Rac1SoundBank(audio);
            sound(sounds, level, bank, audio, Rac1GoldWeapon.BLASTER, 168, 4, 104);
            sound(sounds, level, bank, audio, Rac1GoldWeapon.BOMB_GLOVE, 121, 1, 90);
            sound(sounds, level, bank, audio, Rac1GoldWeapon.MINE_GLOVE, 74, 3, 88);
            sound(sounds, level, bank, audio, Rac1GoldWeapon.GLOVE_OF_DOOM, 186, 4, 88);
            sound(sounds, level, bank, audio, Rac1GoldWeapon.MORPH_O_RAY, 270, 1, 154);
        } catch (Exception unavailable) {
            // Optional audio cannot prevent weapon or icon presentation.
        }
        return new Rac1GoldWeaponArt(environment, overlays, icons, decoy, sounds);
    }

    private static void sound(Map<Rac1GoldWeapon, Rac1AudioCatalog.OneShot> sounds, Rac1LevelAssets level,
                              Rac1SoundBank bank, byte[] audio, Rac1GoldWeapon weapon, int classId, int slot,
                              int expectedCue) {
        try {
            var blob = weapon == Rac1GoldWeapon.BLASTER ? level.gadgetClass(classId)
                    : level.classBlob(level.coreIndex().mobyClass(classId).offset());
            var definition = Rac1SoundMap.resolve(level.coreIndex().bytes(), blob, classId, slot);
            if (definition.cue() != expectedCue) return;
            if (expectedCue == 88 || expectedCue == 90) {
                sounds.put(weapon, Rac1LayeredBurst.oneShot(audio, definition));
                return;
            }
            var tone = bank.tone(definition.cue());
            var wave = tone.decoded();
            if (!wave.repeat()) {
                var clip = new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                        tone.rawCue(), tone.rawGrain(), bank.digest(), tone.adpcmHash(),
                        tone.cue(), wave.loopStart(), wave.loopEnd(), false);
                sounds.put(weapon, new Rac1AudioCatalog.OneShot(clip, 0));
            }
        } catch (Exception unavailable) {
            // Existing per-weapon audio paths can still use their ordinary cue.
        }
    }

    private static Metal readOverlay(Rac1LevelAssets level, int classNumber, boolean bareGlove) throws Exception {
        var reader = MobyClassReader.of(level.gadgetClass(classNumber));
        var packets = reader.readMetalPackets();
        if (bareGlove && packets.isEmpty()) return null;
        if (bareGlove || packets.isEmpty())
            throw new AssetFormatException("Unexpected original Gold handheld metal list");

        int first = packets.getFirst().packetIndex();
        var materials = reader.readMaterialMetadata().packets().stream()
                .filter(row -> row.metal() && row.packetIndex() == first)
                .findFirst().orElseThrow().materials();
        int last = materials.size() - 1;
        if (last < 0 || materials.get(last).textureSelector() != -2)
            throw new AssetFormatException("Missing original handheld reflection material");
        var geometry = Rac1ShopMetalGeometry.fromGadget(classNumber, reader, packets);
        return new Metal(classNumber, geometry, first, last);
    }

    static Source source(Rac1GoldWeapon weapon) {
        return switch (weapon) {
            case BOMB_GLOVE -> new Source(192, 10);
            case PYROCITOR -> new Source(176, 16);
            case BLASTER -> new Source(168, 15);
            case GLOVE_OF_DOOM -> new Source(229, 20);
            case MINE_GLOVE -> new Source(190, 17);
            case DEVASTATOR -> new Source(157, 11);
            case DECOY_GLOVE -> new Source(562, 25);
            case TESLA_CLAW -> new Source(177, 19);
            case SUCK_CANNON -> new Source(849, 9);
            case MORPH_O_RAY -> new Source(185, 21);
        };
    }
}
