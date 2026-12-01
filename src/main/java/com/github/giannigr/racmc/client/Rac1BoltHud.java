package com.github.giannigr.racmc.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.hud.Rac1BoltHudDefinition;
import com.github.giannigr.racmc.cache.Rac1CacheContent;
import com.github.giannigr.racmc.client.pda.Rac1PdaOriginalScreen;
import com.github.giannigr.racmc.client.pda.Rac1PdaScreen;
import com.github.giannigr.racmc.client.render.Rac1HudDrawing;
import com.github.giannigr.racmc.client.render.Rac1HudTextures;
import com.github.giannigr.racmc.client.shop.Rac1ShopPreviewScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

/** Imported original panel, icon frames and ordinary glyph atlas. Owner-specific four-second timeout. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.MOD)
public final class Rac1BoltHud {
    private static final Rac1BoltHudAnimation ANIMATION = new Rac1BoltHudAnimation();
    private static final Rac1BoltHudAnimation.Phase PINNED = new Rac1BoltHudAnimation.Phase(1, 1);
    private static final Rac1BoltHudVisibility VISIBILITY = new Rac1BoltHudVisibility();
    private static Object playerIdentity;
    private Rac1BoltHud() {}
    public static void reset() {
        ANIMATION.reset();
        VISIBILITY.reset();
        playerIdentity = null;
    }

    public static void focusLost() { VISIBILITY.focusLost(); }

    public static void observeScreen(Minecraft mc) { refresh(mc, System.nanoTime()); }

    public static void observeTab(Minecraft mc, int action) {
        long now = System.nanoTime();
        refresh(mc, now);
        VISIBILITY.tab(action, mc.isWindowActive(), now);
    }

    private static boolean commerce(Screen screen) {
        return screen instanceof Rac1ShopPreviewScreen || screen instanceof Rac1PdaOriginalScreen
                || screen instanceof Rac1PdaScreen;
    }

    private static void refresh(Minecraft mc, long now) {
        VISIBILITY.update(mc.level, mc.player, commerce(mc.screen), mc.isWindowActive(), now);
        if (playerIdentity != mc.player) {
            ANIMATION.reset();
            playerIdentity = mc.player;
        }
    }

    @SubscribeEvent public static void register(RegisterGuiLayersEvent event) {
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "bolts"),
                (graphics, delta) -> {
                    var mc = Minecraft.getInstance();
                    long now = System.nanoTime();
                    refresh(mc, now);
                    if (mc.player == null || mc.level == null || mc.options.hideGui) return;
                    boolean pinned = VISIBILITY.visible(now);
                    renderPickup(graphics, mc, now, !pinned);
                    if (pinned && mc.screen == null) drawPinned(graphics, mc, now);
                });
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
    public static final class ScreenLayer {
        @SubscribeEvent public static void render(ScreenEvent.Render.Post event) {
            var mc = Minecraft.getInstance();
            var screen = event.getScreen();
            if (screen != mc.screen || mc.player == null || mc.level == null) return;
            if (!commerce(screen) && mc.options.hideGui) return;
            var graphics = event.getGuiGraphics();
            if (screen instanceof Rac1PdaScreen
                    || screen instanceof Rac1PdaOriginalScreen pda && pda.ownsPinnedBolts(graphics)) return;

            long now = System.nanoTime();
            refresh(mc, now);
            if (!VISIBILITY.visible(now)) return;
            if (screen instanceof Rac1PdaOriginalScreen) {
                drawPinnedText(graphics, mc, mc.player.getPersistentData().getLong("racmcBolts"));
            } else {
                drawPinned(graphics, mc, now);
            }
        }
    }

    private static Rac1CacheContent boltArt() {
        var content = RacMcClient.assets().content().orElse(null);
        return content != null && Rac1BoltHudDefinition.complete(content.hud()) ? content : null;
    }

    private static void drawPinned(GuiGraphics graphics, Minecraft mc, long now) {
        long balance = mc.player.getPersistentData().getLong("racmcBolts");
        var content = boltArt();
        if (content != null && Rac1BoltHudLayout.fits(content.hud().properties(), balance,
                graphics.guiWidth(), graphics.guiHeight())) {
            draw(graphics, content, mc.options.languageCode, now, balance, PINNED);
            return;
        }
        drawPinnedText(graphics, mc, balance);
    }

    private static void drawPinnedText(GuiGraphics graphics, Minecraft mc, long balance) {
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        String text = "Bolts: " + balance;
        int textWidth = mc.font.width(text);
        int margin = Math.min(8, Math.min(width, height) / 4);
        float scale = Math.min(1F, Math.min((width-2*margin)/(float)textWidth,
                (height-2*margin)/(float)mc.font.lineHeight));
        if (scale <= 0) return;
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(width-margin-textWidth*scale, margin, 0);
            graphics.pose().scale(scale, scale, 1);
            graphics.drawString(mc.font, text, 0, 0, 0xffffff);
        } finally { graphics.pose().popPose(); }
    }

    private static void renderPickup(GuiGraphics graphics, Minecraft mc, long now, boolean drawPickup) {
        var data = mc.player.getPersistentData();
        long lastPickup = data.getLong("racmcBoltPickupNanos");
        if (!Rac1BoltHudTime.visible(lastPickup, now)) return;
        var content = boltArt();
        if (content == null) return; // Pickup HUD keeps its original art requirement.
        var properties = content.hud().properties();
        var phase = ANIMATION.update(now, lastPickup, properties.get("openSteps"), properties.get("textSteps"),
                1_000_000_000L / properties.get("uiHz"));
        if (drawPickup && phase.panel() > 0) {
            draw(graphics, content, mc.options.languageCode, now, data.getLong("racmcBolts"), phase);
        }
    }

    private static void draw(GuiGraphics graphics, Rac1CacheContent content, String language, long now,
                             long balance, Rac1BoltHudAnimation.Phase phase) {
        var properties = content.hud().properties();
        String text = Long.toString(balance);
        int digits = text.length(), digitWidth = properties.get("digitWidth");
        // Responsive Minecraft anchor: original PS2-relative pixel dimensions at half scale.
        graphics.pose().pushPose();
        graphics.pose().scale(.5F, .5F, 1);
        int x = graphics.guiWidth() * 2 - 32, y = properties.get("top");
        try {
            int slide = (int) (digitWidth * digits * phase.panel());
            int middle = x - 28 - slide;
            float alpha = (int) ((int) (phase.panel() * 128) * .7F) / 128F;
            Rac1HudDrawing.sprite(graphics, content, "bolt_panel", 1,
                    x - 12, y, 32, 32, true, alpha);
            Rac1HudDrawing.sprite(graphics, content, "bolt_panel", 0,
                    middle, y, slide + 16, 32, false, alpha);
            Rac1HudDrawing.sprite(graphics, content, "bolt_panel", 1,
                    middle - 32, y, 32, 32, false, alpha);
            // Original modulo-60/shift-one indexing at nominal regional cadence.
            int frame = Rac1BoltHudLayout.frame(now, properties.get("uiHz"));
            Rac1HudDrawing.sprite(graphics, content, "bolt", frame, x - 32, y, 32, 32, false, 1);
            int color = Rac1BoltHudAnimation.tween(properties.get("textClear"),
                    properties.get("textOpaque"), phase.text());
            int shadow = Rac1BoltHudAnimation.tween(0, 0x80000000, phase.text());
            int tx = x + properties.get("textX"), ty = y + properties.get("textY");
            Rac1HudDrawing.textRight(graphics, content, "regular", text, tx + 1, ty + 1, shadow);
            Rac1HudDrawing.textRight(graphics, content, "regular", text, tx, ty, color);
            boolean dot = Rac1BoltHudLayout.dot(language);
            String separator = dot ? "." : "'";
            for (int group = 3; group < digits; group += 3) {
                int sx = x + properties.get(dot ? "dotX" : "separatorX") - digitWidth * group;
                int sy = y + properties.get(dot ? "dotY" : "separatorY");
                Rac1HudDrawing.textRight(graphics, content, "regular", separator, sx + 2, sy + 2, shadow);
                Rac1HudDrawing.textRight(graphics, content, "regular", separator, sx, sy, color);
            }
        } finally { graphics.pose().popPose(); }
    }

    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> Rac1HudTextures.release());
    }
}
