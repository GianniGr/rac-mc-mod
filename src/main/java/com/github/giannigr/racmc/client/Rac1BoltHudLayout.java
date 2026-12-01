package com.github.giannigr.racmc.client;

import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

/** HUD-specific animation/locale policy, not part of the indexed-image decoder. */
public final class Rac1BoltHudLayout {
    // The lower edge of the taller-placed retail row: (NTSC top 18 + cap height 32) / 2.
    private static final int LOWEST_IMPORTED_EDGE = 25;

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

    public static boolean fitsPair(Map<String, Integer> properties, long balance, int width, int height,
                                   int lineHeight) {
        return fits(properties, balance, width, height - lineHeight - 2);
    }

    record Row(float left, float top, float right, float bottom) {}
    record Text(float x, float y, float scale) {}
    record NativeWallet(Text text, Row row, Row bounds) {}

    static Row importedRow(int width, int panelTop, int slide) {
        // The mirrored cap extends to x+20 and the opposite cap begins at x-60-slide.
        // Both retail layouts keep the digit and separator quads (including shadows) within the cap height.
        return new Row(width - 46 - slide * .5F, panelTop * .5F, width - 6, (panelTop + 32) * .5F);
    }

    static Optional<String> goldDigits(OptionalLong count, String language) {
        if (count.isEmpty() || count.getAsLong() < 0) return Optional.empty();
        Locale locale = Locale.forLanguageTag(language.replace('_', '-'));
        return Optional.of(NumberFormat.getIntegerInstance(locale).format(count.getAsLong()));
    }

    static Text below(Row normal, Row bounds, boolean rightAligned, int textWidth, int lineHeight) {
        float anchor = rightAligned ? normal.right() : normal.left();
        float width = rightAligned ? anchor - bounds.left() : bounds.right() - anchor;
        if (anchor < bounds.left() || anchor > bounds.right() || normal.top() < bounds.top()) return null;
        float y = normal.bottom() + 1;
        return fit(anchor, y, width, bounds.bottom() - y, rightAligned, textWidth, lineHeight);
    }

    static Text fit(float anchor, float top, float width, float height, boolean rightAligned,
                    int textWidth, int lineHeight) {
        // Include the native font's one-pixel drop shadow.
        float scale = Math.min(1F, Math.min(width / (textWidth + 1), height / (lineHeight + 1)));
        if (scale <= 0) return null;
        return new Text(rightAligned ? anchor - (textWidth + 1) * scale : anchor, top, scale);
    }

    static NativeWallet nativeWallet(int width, int height, int margin, int textWidth, int lineHeight) {
        int right = width - margin;
        var text = fit(right, margin, width - 2 * margin, (height - margin - 1) * .5F,
                true, textWidth, lineHeight);
        if (text == null) return null;
        return new NativeWallet(text, new Row(text.x(), text.y(), right,
                text.y() + (lineHeight + 1) * text.scale()), new Row(margin, 0, right, height));
    }

    public static int commerceTop(int sceneAndWalletHeight, int lineHeight) {
        // Keep the footer fixed and leave at least half the available height for the scene.
        return Math.min(LOWEST_IMPORTED_EDGE + 2 + lineHeight, sceneAndWalletHeight / 2);
    }

    public record CommerceViewport(int x, int y, int width, int height, double scale) {
        public double sourceX(double mouseX) { return (mouseX - x) / scale; }
        public double sourceY(double mouseY) { return (mouseY - y) / scale; }
    }

    public static CommerceViewport commerceViewport(int width, int top, int bottom, int sourceHeight) {
        var existing = centerScene(width, 0, bottom, sourceHeight);
        return existing.y() >= top ? existing : centerScene(width, top, bottom, sourceHeight);
    }

    private static CommerceViewport centerScene(int width, int top, int bottom, int sourceHeight) {
        int available = bottom - top;
        double scale = Math.min(width / 512.0, Math.max(1, available) / (double) sourceHeight);
        int w = (int) (512 * scale), h = (int) (sourceHeight * scale);
        return new CommerceViewport((width - w) / 2, top + (available - h) / 2, w, h, scale);
    }

    public static boolean dot(String language) {
        // Retail InitOnce maps PS2 German(4)->game3 and Italian(5)->game5.
        return language.startsWith("de") || language.startsWith("it");
    }
}
