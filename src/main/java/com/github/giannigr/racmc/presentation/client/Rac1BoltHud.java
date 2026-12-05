package com.github.giannigr.racmc.presentation.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1BoltHudDefinition;
import com.github.giannigr.racmc.games.rac1.cache.Rac1CacheContent;
import com.github.giannigr.racmc.presentation.client.Rac1BoltHudLayout.Row;
import com.github.giannigr.racmc.presentation.client.Rac1BoltHudLayout.Text;
import com.github.giannigr.racmc.presentation.client.Rac1BoltHudVisibility.GameplayDisplay;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltRendering;
import com.github.giannigr.racmc.presentation.client.pda.Rac1PdaOriginalScreen;
import com.github.giannigr.racmc.presentation.client.pda.Rac1PdaScreen;
import com.github.giannigr.racmc.presentation.client.render.Rac1HudDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1HudTextures;
import com.github.giannigr.racmc.presentation.client.settings.RacClientPreferences;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopPreviewScreen;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import java.util.OptionalLong;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Imported original panel, icon frames and ordinary glyph atlas. Owner-specific four-second timeout. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.MOD)
public final class Rac1BoltHud {
    private static final Rac1BoltHudAnimation ANIMATION = new Rac1BoltHudAnimation();
    private static final Rac1BoltHudAnimation.Phase PINNED = new Rac1BoltHudAnimation.Phase(1, 1);
    private static final Rac1BoltHudVisibility VISIBILITY = new Rac1BoltHudVisibility();
    private static final int GOLD_ICON_SPACE = 12;
    private static final ItemStack GOLD_FALLBACK = new ItemStack(Items.GOLD_NUGGET);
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
                    boolean showHud = RacClientPreferences.snapshot().boltHudVisible();
                    var display = VISIBILITY.gameplayDisplay(now, showHud);
                    renderPickup(graphics, mc, now, display == GameplayDisplay.PICKUP);
                    if (display == GameplayDisplay.PINNED && mc.screen == null) {
                        drawPinned(graphics, mc, now, Rac1GoldBoltClient.trustedCount(), graphics.guiHeight());
                    }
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
            if (!VISIBILITY.screenBalanceVisible(now, RacClientPreferences.snapshot().boltHudVisible())) return;
            var gold = Rac1GoldBoltClient.trustedCount();
            if (screen instanceof Rac1PdaOriginalScreen pda) {
                drawPinnedText(graphics, mc, mc.player.getPersistentData().getLong("racmcBolts"),
                        gold, pda.walletBottom());
            } else {
                int bottom = screen instanceof Rac1ShopPreviewScreen shop ? shop.walletBottom() : graphics.guiHeight();
                drawPinned(graphics, mc, now, gold, bottom);
            }
        }
    }

    private static Rac1CacheContent boltArt() {
        var content = RacMcClient.assets().content().orElse(null);
        return content != null && Rac1BoltHudDefinition.complete(content.hud()) ? content : null;
    }

    private static void drawPinned(GuiGraphics graphics, Minecraft mc, long now, OptionalLong gold, int bottom) {
        long balance = mc.player.getPersistentData().getLong("racmcBolts");
        var content = boltArt();
        int width = graphics.guiWidth();
        if (content != null && (gold.isPresent()
                ? Rac1BoltHudLayout.fitsPair(content.hud().properties(), balance, width, bottom, mc.font.lineHeight)
                : Rac1BoltHudLayout.fits(content.hud().properties(), balance, width, bottom))) {
            draw(graphics, mc, content, now, balance, PINNED, gold, bottom);
            return;
        }
        drawPinnedText(graphics, mc, balance, gold, bottom);
    }

    private static void drawPinnedText(GuiGraphics graphics, Minecraft mc, long balance,
                                       OptionalLong gold, int bottom) {
        int width = graphics.guiWidth(), height = bottom;
        String text = "Bolts: " + balance;
        int textWidth = mc.font.width(text);
        int margin = Math.min(8, Math.min(width, height) / 4);
        if (gold.isPresent()) {
            var normal = Rac1BoltHudLayout.nativeWallet(width, height, margin, textWidth, mc.font.lineHeight);
            if (normal != null) {
                drawText(graphics, mc, Component.literal(text), normal.text(), 0xffffff);
                drawGold(graphics, mc, gold, normal.row(), normal.bounds(), true, 1);
                return;
            }
        }
        float scale = Math.min(1F, Math.min((width-2*margin)/(float)textWidth,
                (height-2*margin)/(float)mc.font.lineHeight));
        if (scale <= 0) return;
        drawText(graphics, mc, Component.literal(text), new Text(width - margin - textWidth * scale, margin, scale),
                0xffffff);
    }

    public static void drawGoldBelowImported(GuiGraphics graphics, Minecraft mc, Rac1CacheContent content,
                                            OptionalLong gold, int bottom, int frame) {
        drawGoldBelowImported(graphics, mc, content, gold, bottom, frame, PINNED, .7F);
    }

    private static void drawGoldBelowImported(GuiGraphics graphics, Minecraft mc, Rac1CacheContent content,
                                              OptionalLong gold, int bottom, int frame,
                                              Rac1BoltHudAnimation.Phase phase, float panelAlpha) {
        String text = Rac1BoltHudLayout.importedGoldDigits(gold);
        if (text == null) return;
        var properties = content.hud().properties();
        int width = graphics.guiWidth(), top = properties.get("top");
        var row = Rac1BoltHudLayout.importedCompanion(width, bottom, top, properties.get("digitWidth"), text,
                phase.panel());
        if (row == null) return;
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(row.right(), row.top(), 0);
            pose.scale(row.scale(), row.scale(), 1);
            // The original right cap ends at x+20. Keep that edge fixed even when this row scales down.
            int x = -20;
            drawPanel(graphics, content, x, 0, row.slide(), panelAlpha);
            drawGoldIcon(graphics, x - 16, 16, 28, frame);
            drawDigits(graphics, content, mc.options.languageCode, text, x, 0, phase);
        } finally { pose.popPose(); }
    }

    public static void drawGoldBelowNative(GuiGraphics graphics, Minecraft mc, OptionalLong gold,
                                           int left, int normalTop, int right, int bottom) {
        var row = new Row(left, normalTop, right, normalTop + mc.font.lineHeight + 1);
        drawGold(graphics, mc, gold, row, new Row(left, 0, right, Math.min(bottom, graphics.guiHeight())), false, 1);
    }

    private static void drawGold(GuiGraphics graphics, Minecraft mc, OptionalLong gold, Row normal, Row bounds,
                                 boolean rightAligned, float opacity) {
        // Minecraft treats very low alpha as an RGB-only color. Wait until it can represent the fade.
        int alpha = (int) (255 * opacity);
        if (alpha < 4 || gold.isEmpty()) return;
        var digits = Rac1BoltHudLayout.goldDigits(gold, mc.options.languageCode);
        if (digits.isEmpty()) return;
        var label = Component.translatable("hud.racmc.gold_bolts", digits.get());
        int width = mc.font.width(label);
        int color = (alpha << 24) | 0xffd060;
        if (alpha == 255) {
            var withIcon = Rac1BoltHudLayout.below(normal, bounds, rightAligned, width + GOLD_ICON_SPACE,
                    mc.font.lineHeight);
            if (withIcon != null && withIcon.scale() == 1F) {
                drawGoldIcon(graphics, withIcon.x() + 4.5F, withIcon.y() + 4.5F, 9, 0);
                drawText(graphics, mc, label, new Text(withIcon.x() + GOLD_ICON_SPACE, withIcon.y(), 1), color);
                return;
            }
        }
        var position = Rac1BoltHudLayout.below(normal, bounds, rightAligned, width, mc.font.lineHeight);
        if (position != null) drawText(graphics, mc, label, position, color);
    }

    private static void drawGoldIcon(GuiGraphics graphics, float centerX, float centerY, float size, int frame) {
        if (Rac1GoldBoltRendering.drawHudIcon(graphics, centerX, centerY, size, frame)) return;
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(centerX - size / 2, centerY - size / 2, 0);
            pose.scale(size / 16F, size / 16F, 1);
            graphics.renderFakeItem(GOLD_FALLBACK, 0, 0);
        } finally { pose.popPose(); }
    }

    private static void drawText(GuiGraphics graphics, Minecraft mc, Component text, Text position, int color) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(position.x(), position.y(), 0);
            graphics.pose().scale(position.scale(), position.scale(), 1);
            graphics.drawString(mc.font, text, 0, 0, color);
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
            draw(graphics, mc, content, now, data.getLong("racmcBolts"), phase,
                    Rac1GoldBoltClient.trustedCount(), graphics.guiHeight());
        }
    }

    private static void draw(GuiGraphics graphics, Minecraft mc, Rac1CacheContent content, long now,
                             long balance, Rac1BoltHudAnimation.Phase phase, OptionalLong gold, int bottom) {
        var properties = content.hud().properties();
        String text = Long.toString(balance);
        int digits = text.length(), digitWidth = properties.get("digitWidth");
        // Responsive Minecraft anchor: original PS2-relative pixel dimensions at half scale.
        graphics.pose().pushPose();
        graphics.pose().scale(.5F, .5F, 1);
        int x = graphics.guiWidth() * 2 - 32, y = properties.get("top");
        int slide = (int) (digitWidth * digits * phase.panel());
        float alpha = (int) ((int) (phase.panel() * 128) * .7F) / 128F;
        int frame = Rac1BoltHudLayout.frame(now, properties.get("uiHz"));
        try {
            drawPanel(graphics, content, x, y, slide, alpha);
            // Original modulo-60/shift-one indexing at nominal regional cadence.
            Rac1HudDrawing.sprite(graphics, content, "bolt", frame, x - 32, y, 32, 32, false, 1);
            drawDigits(graphics, content, mc.options.languageCode, text, x, y, phase);
        } finally { graphics.pose().popPose(); }
        drawGoldBelowImported(graphics, mc, content, gold, bottom, frame, phase, alpha);
    }

    private static void drawPanel(GuiGraphics graphics, Rac1CacheContent content,
                                  int x, int y, int slide, float alpha) {
        int middle = x - 28 - slide;
        Rac1HudDrawing.sprite(graphics, content, "bolt_panel", 1, x - 12, y, 32, 32, true, alpha);
        Rac1HudDrawing.sprite(graphics, content, "bolt_panel", 0, middle, y, slide + 16, 32, false, alpha);
        Rac1HudDrawing.sprite(graphics, content, "bolt_panel", 1, middle - 32, y, 32, 32, false, alpha);
    }

    private static void drawDigits(GuiGraphics graphics, Rac1CacheContent content, String language,
                                   String text, int x, int y, Rac1BoltHudAnimation.Phase phase) {
        var properties = content.hud().properties();
        int digitWidth = properties.get("digitWidth");
        int color = Rac1BoltHudAnimation.tween(properties.get("textClear"),
                properties.get("textOpaque"), phase.text());
        int shadow = Rac1BoltHudAnimation.tween(0, 0x80000000, phase.text());
        int tx = x + properties.get("textX"), ty = y + properties.get("textY");
        Rac1HudDrawing.textRight(graphics, content, "regular", text, tx + 1, ty + 1, shadow);
        Rac1HudDrawing.textRight(graphics, content, "regular", text, tx, ty, color);
        boolean dot = Rac1BoltHudLayout.dot(language);
        String separator = dot ? "." : "'";
        for (int group = 3; group < text.length(); group += 3) {
            int sx = x + properties.get(dot ? "dotX" : "separatorX") - digitWidth * group;
            int sy = y + properties.get(dot ? "dotY" : "separatorY");
            Rac1HudDrawing.textRight(graphics, content, "regular", separator, sx + 2, sy + 2, shadow);
            Rac1HudDrawing.textRight(graphics, content, "regular", separator, sx, sy, color);
        }
    }

    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> Rac1HudTextures.release());
    }
}
