package com.github.giannigr.racmc.games.rac1.asset.level;

/** Builds a one-pixel public sky value without a disc or the production decoder. */
public final class SyntheticSkyTexture {
    private SyntheticSkyTexture() {}

    public static Rac1LevelSky.Texture pixel(int gsArgb) {
        return new Rac1LevelSky.Texture(1, 1, new byte[]{0}, new int[]{gsArgb});
    }
}
