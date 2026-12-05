package com.github.giannigr.racmc.presentation.client.shipmap.media;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudFont;
import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapAssets;
import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapAssets.Destination;
import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapAssets.Region;
import com.github.giannigr.racmc.presentation.client.render.Rac1ClientTextures;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Panel coordinates are original-frame pixels; scale the whole composition as a unit. */
final class GalacticMapRenderer implements AutoCloseable {
    private static final AtomicLong NEXT_ID = new AtomicLong();
    private static final int LIGHT_BLUE = 0xff88a8ff;
    private static final int YELLOW = 0xffffff20;
    private static final int WHITE = 0xfff0f0f0;
    private static final int SHADOW = 0xff000000;
    private static final int MATTE = 0xff080810;
    private static final int ROW_PITCH = 32;
    private static final int FIRST_ROW = 8;

    private final long textureId = NEXT_ID.incrementAndGet();
    private final GalacticMapAssets assets;
    private final List<ResourceLocation> textures = new ArrayList<>();
    private final long started = System.nanoTime();
    private Sprite frame, backdrop, overlay, dot, ring, vignette, scanLines, glass;
    private Sprite portrait;
    private int portraitId = -1;
    private BitmapFont regular, small, large;
    private int listScroll;

    GalacticMapRenderer(GalacticMapAssets assets) {
        this.assets = assets;
    }

    boolean render(GuiGraphics graphics, int width, int height, int selectedId) {
        int selected = 0;
        List<Destination> rows = assets.destinations();
        while (selected < rows.size() && rows.get(selected).id() != selectedId) selected++;
        if (selected == rows.size()) return false;
        Destination destination = rows.get(selected);
        if (frame == null) upload();
        if (portraitId != selectedId) {
            releasePortrait();
            portrait = upload("portrait", destination.portrait(), false);
            portraitId = selectedId;
        }

        var viewport = Viewport.fit(width, height, frame.width, frame.height);
        long ticks = (System.nanoTime() - started) * (assets.pal() ? 50 : 60) / 1_000_000_000;
        graphics.flush();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(viewport.left, viewport.top, 0);
            graphics.pose().scale(viewport.scale, viewport.scale, 1);
            RenderSystem.defaultBlendFunc();
            frame.draw(graphics, 0, 0, frame.width, frame.height);
            var panels = assets.frame();
            drawTitle(graphics, panels.title());
            drawList(graphics, viewport, panels.list(), rows, selected);
            drawGalaxy(graphics, viewport, panels.galaxy(), rows, destination, ticks);
            Region picture = panels.portrait();
            matte(graphics, picture);
            portrait.region(graphics, picture.x(), picture.y(), picture.width(), picture.height(),
                    0, 0, assets.portraitWidth(), assets.portraitHeight());
            monitor(graphics, panels.title());
            monitor(graphics, panels.list());
            monitor(graphics, panels.galaxy());
            monitor(graphics, picture);
            graphics.flush();
        } finally {
            graphics.setColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
            graphics.pose().popPose();
        }
        return true;
    }

    private void drawTitle(GuiGraphics graphics, Region title) {
        matte(graphics, title);
        int x = title.x() + (title.width() - large.width(assets.title())) / 2;
        int y = title.y() + title.height() / 2 - 7;
        large.shadowed(graphics, assets.title(), x, y, LIGHT_BLUE, 2);
    }

    private void drawList(GuiGraphics graphics, Viewport viewport, Region list, List<Destination> rows,
                          int selected) {
        matte(graphics, list);
        listScroll = visibleScroll(listScroll, list.height(), rows.size(), selected);
        viewport.clip(graphics, list);
        try {
            for (int i = 0; i < rows.size(); i++) {
                int y = FIRST_ROW + i * ROW_PITCH - listScroll;
                if (y + 28 < 0 || y - 4 >= list.height()) continue;
                int color = i == selected ? YELLOW : LIGHT_BLUE;
                Destination row = rows.get(i);
                small.shadowedFit(graphics, row.location(), list.x() + 4, list.y() + y, color, list.width() - 8);
                small.shadowedFit(graphics, row.planet(), list.x() + 20, list.y() + y + 12, color,
                        list.width() - 24);
            }
        } finally {
            graphics.disableScissor();
        }
    }

    static int visibleScroll(int scroll, int height, int size, int selected) {
        if (selected == 0) return 0;
        int y = FIRST_ROW + selected * ROW_PITCH;
        int maxScroll = Math.max(0, FIRST_ROW + (size - 1) * ROW_PITCH + 30 - height);
        return Math.clamp(Math.clamp(scroll, y + 30 - height, y - 4), 0, maxScroll);
    }

    private void drawGalaxy(GuiGraphics graphics, Viewport viewport, Region map, List<Destination> rows,
                            Destination selected, long ticks) {
        viewport.clip(graphics, map);
        try {
            graphics.fill(map.x(), map.y(), map.x() + map.width(), map.y() + map.height(), SHADOW);
            backdrop.draw(graphics, map.x(), map.y(), map.width(), map.height());
            overlay.region(graphics, map.x(), map.y(), map.width(), map.height(),
                    (ticks & 0xfff) / 16f, 0, overlay.width, overlay.height);
            // Every plotted point is a reference entry; there are no retail save/visited flags.
            for (Destination row : rows) {
                dot.draw(graphics, map.x() + row.x() - 5, map.y() + row.y() - 5, 10, 10);
            }
            callout(graphics, map, selected);
        } finally {
            graphics.disableScissor();
        }
    }

    private void callout(GuiGraphics graphics, Region map, Destination selected) {
        int x = selected.x(), y = selected.y();
        int width = regular.width(selected.planet());
        int labelX = Math.clamp(x + selected.dx() - (selected.dx() < 0 ? width : 0),
                2, Math.max(2, map.width() - width - 2));
        int elbowX = labelX + (selected.dx() < 0 ? width : 0);
        int elbowY = Math.clamp(y + selected.dy(), 18, map.height() - 3);
        double length = Math.hypot(elbowX - x, elbowY - y);
        double inset = length > 8 ? 8 / length : 0;
        int fromX = x + (int) Math.round((elbowX - x) * inset);
        int fromY = y + (int) Math.round((elbowY - y) * inset);
        int toX = labelX + (selected.dx() < 0 ? 0 : width);
        calloutLines(graphics, map.x() + 1, map.y() + 1, fromX, fromY, elbowX, elbowY, toX, SHADOW);
        calloutLines(graphics, map.x(), map.y(), fromX, fromY, elbowX, elbowY, toX, WHITE);
        regular.shadowed(graphics, selected.planet(), map.x() + labelX, map.y() + elbowY - 17, WHITE, 1);
        ring.draw(graphics, map.x() + x - 10, map.y() + y - 10, 20, 20);
    }

    private static void calloutLines(GuiGraphics graphics, int x, int y, int fromX, int fromY,
                                     int elbowX, int elbowY, int toX, int color) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x + fromX, y + fromY, 0);
            graphics.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(elbowY - fromY, elbowX - fromX)));
            graphics.fill(0, 0, (int) Math.ceil(Math.hypot(elbowX - fromX, elbowY - fromY)), 1, color);
        } finally {
            graphics.pose().popPose();
        }
        graphics.hLine(x + Math.min(elbowX, toX), x + Math.max(elbowX, toX), y + elbowY, color);
    }

    private void monitor(GuiGraphics graphics, Region panel) {
        int x = panel.x(), y = panel.y(), w = panel.width(), h = panel.height();
        vignette.draw(graphics, x, y, w, h);
        graphics.setColor(0.75f, 0.75f, 0.75f, 0.625f);
        scanLines.region(graphics, x, y, w, h, 0, 0, w, h * 3 / 2);
        graphics.setColor(1, 1, 1, 1);
        glass.region(graphics, x + 1, y + 1, w - 2, h - 2, 1, 1, 62, 62);
    }

    private static void matte(GuiGraphics graphics, Region region) {
        graphics.fill(region.x(), region.y(), region.x() + region.width(), region.y() + region.height(), MATTE);
    }

    private void upload() {
        frame = upload("frame", assets.frame().texture(), false);
        backdrop = upload("galaxy", assets.backdrop(), false);
        overlay = upload("scroll", assets.overlay(), true);
        dot = upload("dot", assets.dot(), false);
        ring = upload("ring", assets.ring(), false);
        vignette = upload("vignette", assets.vignette(), false);
        scanLines = upload("scan_lines", assets.scanLines(), true);
        glass = upload("glass", assets.glass(), false);
        regular = font("regular", assets.regular());
        small = font("small", assets.small());
        large = font("large", assets.large());
    }

    private BitmapFont font(String name, Rac1HudFont font) {
        return new BitmapFont(font, upload(name, font.atlas(), false));
    }

    private Sprite upload(String name, Rac1Texture texture, boolean repeat) {
        String key = "galactic_map/" + textureId + "/" + name;
        ResourceLocation id = repeat ? Rac1ClientTextures.register(key, texture)
                : Rac1ClientTextures.registerClamped(key, texture);
        textures.add(id);
        return new Sprite(id, texture.width(), texture.height());
    }

    private void releasePortrait() {
        if (portrait != null) {
            Rac1ClientTextures.release(portrait.id);
            textures.remove(portrait.id);
            portrait = null;
        }
    }

    @Override
    public void close() {
        textures.forEach(Rac1ClientTextures::release);
        textures.clear();
    }

    record Viewport(int left, int top, float scale) {
        static Viewport fit(int width, int height, int sourceWidth, int sourceHeight) {
            float scale = Math.min((float) width / sourceWidth, (float) height / sourceHeight);
            return new Viewport(Math.round((width - sourceWidth * scale) / 2),
                    Math.round((height - sourceHeight * scale) / 2), scale);
        }

        void clip(GuiGraphics graphics, Region region) {
            graphics.enableScissor(left + Math.round(region.x() * scale), top + Math.round(region.y() * scale),
                    left + Math.round((region.x() + region.width()) * scale),
                    top + Math.round((region.y() + region.height()) * scale));
        }
    }

    private record Sprite(ResourceLocation id, int width, int height) {
        void draw(GuiGraphics graphics, int x, int y, int w, int h) {
            region(graphics, x, y, w, h, 0, 0, width, height);
        }

        void region(GuiGraphics graphics, int x, int y, int w, int h, float u, float v, int uw, int vh) {
            RenderSystem.enableBlend();
            graphics.blit(id, x, y, w, h, u, v, uw, vh, width, height);
        }
    }

    private record BitmapFont(Rac1HudFont font, Sprite atlas) {
        int width(String text) {
            return text.chars().map(c -> font.advance((char) c)).sum();
        }

        void shadowed(GuiGraphics graphics, String text, int x, int y, int color, int offset) {
            draw(graphics, text, x + offset, y + offset, SHADOW);
            draw(graphics, text, x, y, color);
        }

        void shadowedFit(GuiGraphics graphics, String text, int x, int y, int color, int available) {
            int measured = width(text) + 2;
            if (measured <= available) {
                shadowed(graphics, text, x, y, color, 2);
                return;
            }
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(x, y, 0);
                graphics.pose().scale((float) available / measured, 1, 1);
                shadowed(graphics, text, 0, 0, color, 2);
            } finally {
                graphics.pose().popPose();
            }
        }

        private void draw(GuiGraphics graphics, String text, int x, int y, int color) {
            graphics.setColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f,
                    (color & 255) / 255f, 1);
            for (char c : text.toCharArray()) {
                int advance = font.advance(c);
                if (advance == 0) continue;
                if (c >= 0x80 && c <= 0xa7) {
                    char accent = (char) (c + 0x40);
                    glyph(graphics, accent, x + font.advance(accent), y);
                }
                if (c != ' ') glyph(graphics, c, x, y);
                x += advance;
            }
            graphics.setColor(1, 1, 1, 1);
        }

        private void glyph(GuiGraphics graphics, char c, int x, int y) {
            atlas.region(graphics, x, y + font.top(c), 16, 16, font.u(c), font.v(c), 16, 16);
        }
    }
}
