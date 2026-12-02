package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelDecode.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.slice;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Verified-media entry point. Call once per active client media generation on an asset worker. */
public final class NovalisLevelImporter {
    private static final int MAPPED_MOBYS = 398;

    private NovalisLevelImporter() {}

    /**
     * Reads the current verified disc lease. The caller retains lease ownership and rechecks the
     * generation before publishing the result. No disk cache, render calls or world access.
     */
    public static NovalisLevelArt load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        lease.checkValid();
        var source = NovalisRoomMedia.read(lease);
        var visibility = NovalisLevelVisibility.read(coreBlock(source, 12, 16));
        var mapping = mapping(source);
        var lights = new NovalisLevelLights(source);
        var textures = new NovalisLevelTextures(source);
        var terrain = NovalisLevelTerrain.read(source, lease, mapping, lights, textures);
        var scenery = new NovalisLevelScenery(source, textures, lights);
        scenery.read(lease, mapping);
        var water = NovalisLevelWater.read(source, lease, textures);
        var bounds = terrain.getFirst().mesh().bounds();
        for (var fragment : terrain) bounds = bounds.union(fragment.mesh().bounds());
        for (var instance : scenery.instances()) bounds = bounds.union(instance.bounds());
        for (var strip : water) bounds = bounds.union(strip.bounds());
        var art = new NovalisLevelArt(lease.generation(), lease.revision(), bounds, terrain,
                scenery.meshes(), scenery.instances(), textures.textures(), visibility,
                NovalisRoomFog.read(source.gameplay()), water);
        lease.checkValid();
        return art;
    }

    private static ByteBuffer mapping(NovalisRoomMedia source) throws AssetFormatException {
        int terrain = NovalisLevelTerrain.FRAGMENTS;
        int ties = NovalisLevelScenery.TIES;
        int entries = terrain + ties + MAPPED_MOBYS;
        int length = 16 + entries * 8;
        ByteBuffer gameplay = source.gameplay();
        require(fits(gameplay, 0x8c, 4), "missing visibility mapping pointer");
        int at = gameplay.getInt(0x8c);
        require(at > 0 && fits(gameplay, at, length) && fits(source.mapping(), 0, length),
                "missing visibility mappings");
        ByteBuffer data = slice(gameplay, at, length);
        require(data.getInt(0) == terrain && data.getInt(4) == ties && data.getInt(8) == MAPPED_MOBYS
                && data.equals(slice(source.mapping(), 0, length)), "incompatible level visibility mappings");
        var records = slice(data, 16, entries * 8);
        for (int i = 0; i < entries; i++) {
            int bit = records.getInt(i * 8);
            require(bit >= 0 && bit < NovalisLevelVisibility.ALWAYS_VISIBLE, "invalid visibility mapping bit");
        }
        return records;
    }
}
