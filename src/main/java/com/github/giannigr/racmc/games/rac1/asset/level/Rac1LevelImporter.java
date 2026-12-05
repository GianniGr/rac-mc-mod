package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelDecode.coreBlock;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.NovalisCrankAudio;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Optional;

/** Verified-media entry point. Call once per active client media generation on an asset worker. */
public final class Rac1LevelImporter {
    private Rac1LevelImporter() {}

    /**
     * Reads the current verified disc lease. The caller retains lease ownership and rechecks the
     * active level and lease generation before publishing the result. No disk cache, render calls
     * or world access.
     */
    public static Rac1LevelArt load(Rac1MediaLease lease, Rac1ArtLevel level)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return load(lease, level, Rac1LevelMedia.read(lease, level));
    }

    public record NovalisVisit(Rac1LevelArt level, NovalisCrankArt cranks, NovalisCrankAudio cues) {}

    /** Reads crank components alongside the ordinary visit, without a second core or gameplay read. */
    public static NovalisVisit loadNovalisVisit(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.NOVALIS);
        var art = load(lease, Rac1ArtLevel.NOVALIS, source);
        NovalisCrankArt cranks = null;
        NovalisCrankAudio cues = null;
        try {
            cranks = NovalisCrankArt.read(source, lease);
        } catch (AssetFormatException | IOException unavailable) {
            lease.checkValid();
            LogUtils.getLogger().debug("Original Novalis crank meshes or rig are unavailable", unavailable);
        }
        try {
            var index = source.index();
            var bytes = new byte[index.limit()];
            index.get(0, bytes);
            cues = NovalisCrankAudio.readFromLevel(lease, source.data(), bytes, source.assets());
        } catch (DiscFormatException | IOException unavailable) {
            lease.checkValid();
            LogUtils.getLogger().debug("Original Novalis crank cues are unavailable", unavailable);
        }
        lease.checkValid();
        return new NovalisVisit(art, cranks, cues);
    }

    private static Rac1LevelArt load(Rac1MediaLease lease, Rac1ArtLevel level, Rac1LevelMedia source)
            throws AssetFormatException, IOException {
        var visibility = Rac1LevelVisibility.read(coreBlock(source, 12, 16), source.profile().visibilityMasks());
        var mapping = mapping(source);
        var lights = new Rac1LevelLights(source);
        var textures = new Rac1LevelTextures(source);
        var terrain = Rac1LevelTerrain.read(source, lease, mapping, lights, textures);
        var scenery = new Rac1LevelScenery(source, textures, lights);
        scenery.read(lease, mapping);
        var placements = Rac1LevelMobys.read(source, lease, mapping, scenery);
        if (level == Rac1ArtLevel.NOVALIS) NovalisLevelExtras.read(source, scenery, placements);
        var water = Rac1LevelWater.read(source, lease, placements, textures);
        var bounds = terrain.getFirst().mesh().bounds();
        for (var fragment : terrain) bounds = bounds.union(fragment.mesh().bounds());
        for (var instance : scenery.instances()) bounds = bounds.union(instance.bounds());
        for (var strip : water) bounds = bounds.union(strip.bounds());
        var rilgarSea = readRilgarSea(level, source, lease, placements, textures);
        var aridiaLiquid = readAridiaLiquid(level, source, lease, placements);
        var art = new Rac1LevelArt(level, lease.generation(), lease.revision(), bounds, terrain,
                scenery.meshes(), scenery.instances(), textures.textures(), visibility,
                Rac1LevelFog.read(source.gameplay()), water, rilgarSea,
                aridiaLiquid.map(AridiaLiquidMedia.Intake::controller), aridiaLiquid.flatMap(AridiaLiquidMedia.Intake::mud),
                readSky(level, source, lease));
        lease.checkValid();
        return art;
    }

    private static Optional<Rac1LevelSky> readSky(Rac1ArtLevel level, Rac1LevelMedia source, Rac1MediaLease lease)
            throws IOException {
        var intake = Rac1SkyDecoder.read(level, source.coreIndex(), source.coreBytes(), source.gameplay());
        if (intake.malformed()) {
            lease.checkValid();
            LogUtils.getLogger().warn("Original {} level sky is malformed; using native sky", level);
        }
        return intake.sky();
    }

    private static Optional<AridiaLiquidMedia.Intake> readAridiaLiquid(Rac1ArtLevel level,
            Rac1LevelMedia source, Rac1MediaLease lease, ByteBuffer placements) throws IOException {
        if (level != Rac1ArtLevel.ARIDIA) {
            return Optional.empty();
        }
        try {
            return Optional.of(AridiaLiquidMedia.read(source, lease, placements));
        } catch (AssetFormatException | IOException unavailable) {
            lease.checkValid();
            LogUtils.getLogger().debug("Original Aridia liquid controller metadata is unavailable", unavailable);
            return Optional.empty();
        }
    }

    private static Optional<RilgarSeaMedia.Presentation> readRilgarSea(Rac1ArtLevel level, Rac1LevelMedia source,
            Rac1MediaLease lease, ByteBuffer placements, Rac1LevelTextures textures) throws IOException {
        if (level != Rac1ArtLevel.RILGAR_RACE_COURSE || !RilgarSeaMedia.supports(lease.revision())) {
            return Optional.empty();
        }
        try {
            return Optional.of(RilgarSeaMedia.readPresentation(source, lease, placements, textures));
        } catch (AssetFormatException | IOException unavailable) {
            lease.checkValid();
            LogUtils.getLogger().debug("Original Rilgar sea inputs are unavailable", unavailable);
            return Optional.empty();
        }
    }

    static ByteBuffer mapping(Rac1LevelMedia source) throws AssetFormatException {
        var profile = source.profile();
        int terrain = profile.terrain();
        int ties = profile.ties();
        int mobys = profile.mappedMobys();
        int entries = terrain + ties + mobys;
        int length = 16 + entries * 8;
        ByteBuffer gameplay = source.gameplay();
        require(fits(gameplay, 0x8c, 4), "missing visibility mapping pointer");
        int at = gameplay.getInt(0x8c);
        require(at > 0 && fits(gameplay, at, length) && fits(source.mapping(), 0, length),
                "missing visibility mappings");
        ByteBuffer data = slice(gameplay, at, length);
        require(data.getInt(0) == terrain && data.getInt(4) == ties && data.getInt(8) == mobys
                && data.equals(slice(source.mapping(), 0, length)), "incompatible level visibility mappings");
        var records = slice(data, 16, entries * 8);
        for (int i = 0; i < entries; i++) {
            int bit = records.getInt(i * 8);
            require(bit >= 0 && bit < Rac1LevelVisibility.ALWAYS_VISIBLE, "invalid visibility mapping bit");
        }
        return records;
    }
}
