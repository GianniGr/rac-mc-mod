package com.github.giannigr.racmc.levels.rac1.rilgar.client.host;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby.Mode;
import com.github.giannigr.racmc.levels.rac1.rilgar.host.RilgarHostMenu;
import com.github.giannigr.racmc.levels.rac1.rilgar.host.RilgarHostSelection;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class RilgarHostScreen extends AbstractContainerScreen<RilgarHostMenu> {
    private Button solo;
    private Button friends;
    private boolean sent;

    private RilgarHostScreen(RilgarHostMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 216;
        imageHeight = 94;
    }

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(RilgarHostMenu.TYPE.get(), RilgarHostScreen::new);
    }

    @Override protected void init() {
        super.init();
        solo = choice(Mode.SOLO, 12, "solo", "Solo", "Race on your own against the original rivals.");
        friends = choice(Mode.FRIENDS, 111, "friends", "Friends", "Open a lobby for nearby players.");
        solo.active = friends.active = !sent;
    }

    private Button choice(Mode mode, int x, String key, String name, String hint) {
        return addRenderableWidget(Button.builder(text(key, name), button -> select(mode))
                .bounds(leftPos + x, topPos + 57, 93, 20)
                .tooltip(Tooltip.create(text(key + ".hint", hint))).build());
    }

    private void select(Mode mode) {
        if (sent || minecraft == null || minecraft.player == null || minecraft.player.containerMenu != menu
                || minecraft.getConnection() == null || !minecraft.getConnection().hasChannel(RilgarHostSelection.TYPE)) {
            return;
        }
        sent = true;
        solo.active = friends.active = false;
        PacketDistributor.sendToServer(new RilgarHostSelection(menu.token(), mode));
    }

    @Override protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF353D4A);
        graphics.fill(leftPos + 1, topPos + 1, leftPos + imageWidth - 1, topPos + imageHeight - 1, 0xFF20252E);
    }

    @Override protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 12, 12, 0xFFF2C772);
        graphics.drawString(font, text("choose", "Choose a hoverboard race mode."), 12, 32, 0xFFE7E9ED);
    }

    private static Component text(String key, String fallback) {
        return Component.translatableWithFallback("menu.racmc.rilgar_race." + key, fallback);
    }
}
