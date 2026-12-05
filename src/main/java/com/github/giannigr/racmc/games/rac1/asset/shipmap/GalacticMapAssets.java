package com.github.giannigr.racmc.games.rac1.asset.shipmap;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudFont;
import java.text.Normalizer;
import java.util.List;

/** CPU-side browse resources from one verified retail image. */
public record GalacticMapAssets(
        boolean pal, String title, List<Destination> destinations,
        Rac1Texture backdrop, Rac1Texture overlay, Rac1Texture dot, Rac1Texture ring,
        Rac1Texture vignette, Rac1Texture scanLines, Rac1Texture glass,
        Rac1HudFont regular, Rac1HudFont small, Rac1HudFont large, Frame frame,
        int portraitWidth, int portraitHeight) {

    public GalacticMapAssets {
        destinations = List.copyOf(destinations);
    }

    /** Text fields hold original unsigned glyph codes in Java chars. */
    public record Destination(int id, String location, String planet, int x, int y, int dx, int dy,
                              Rac1Texture portrait) {
        /** Plain Unicode display name for the Minecraft Screen; the original font uses {@code planet}. */
        public String displayName() {
            StringBuilder name = new StringBuilder(planet.length());
            for (char glyph : planet.toCharArray()) {
                if (glyph >= 0x80 && glyph <= 0xa7) {
                    int accent = glyph - 0x80;
                    name.append("AaEeIiOoUu".charAt(accent / 4));
                    name.append("\u0301\u0300\u0302\u0308".charAt(accent % 4));
                } else {
                    name.append(glyph);
                }
            }
            return Normalizer.normalize(name, Normalizer.Form.NFC);
        }
    }

    public record Region(int x, int y, int width, int height) {}

    public record Frame(Rac1Texture texture, Region title, Region list, Region galaxy, Region portrait) {}
}
