package com.github.giannigr.racmc.client;

import java.util.Map;

/** HUD-specific animation/locale policy, not part of the indexed-image decoder. */
public final class Rac1BoltHudLayout {
    private Rac1BoltHudLayout() {}
    public static int frame(long nowNanos, int uiHz) {
        return (int) (Math.floorMod(nowNanos / (1_000_000_000L / uiHz), 60L) / 2);
    }
    public static boolean fits(Map<String, Integer> properties, long balance, int width, int height) {
        int digitsWidth = properties.get("digitWidth") * Long.toString(balance).length();
        int top = properties.get("top");
        // At half scale the left strip starts at (2*width - 92 - digitsWidth) / 2.
        return width * 2 >= 92 + digitsWidth && top >= 0 && top + 32 <= height * 2;
    }
    public static boolean dot(String language) {
        // Retail InitOnce maps PS2 German(4)->game3 and Italian(5)->game5.
        return language.startsWith("de") || language.startsWith("it");
    }
}
