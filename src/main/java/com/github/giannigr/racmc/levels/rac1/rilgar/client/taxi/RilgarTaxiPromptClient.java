package com.github.giannigr.racmc.levels.rac1.rilgar.client.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.clank.Rac1HydroHeldKeys;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiPromptNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class RilgarTaxiPromptClient {
    private static final KeyMapping CONFIRM = new KeyMapping("key.racmc.rilgar_taxi.confirm",
            KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_ENTER, "key.categories.racmc") {
        @Override public boolean isActiveAndMatches(InputConstants.Key key) {
            // Read the raw edge locally so the contextual mapping cannot intercept another binding.
            return false;
        }
    };
    private static final TaxiUsePress<Shown> PRESS = new TaxiUsePress<>();
    private record Visible(LocalPlayer player, ClientLevel world, ClientPacketListener connection, UUID nonce) {}
    private record Shown(Visible offer, InputConstants.Key key, KeyModifier modifier) {}
    private static Visible prompt;

    private RilgarTaxiPromptClient() {}

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            RilgarTaxiPromptNetwork.setClient(RilgarTaxiPromptClient::receive);
        }

        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) {
            event.register(CONFIRM);
        }
    }

    private static void receive(Player recipient, RilgarTaxiPromptNetwork.Prompt message) {
        var game = Minecraft.getInstance();
        if (recipient != game.player || game.player == null || game.level == null
                || !RilgarRaceCourse.LEVEL.equals(game.level.dimension()) || game.getConnection() == null) return;
        disarmConfirmation();
        prompt = message.nonce().map(nonce -> new Visible(game.player, game.level, game.getConnection(), nonce)).orElse(null);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var game = Minecraft.getInstance();
        if (!current(game)) prompt = null;
        if (shown(game) == null) disarmConfirmation();
    }

    @SubscribeEvent
    public static void opening(ScreenEvent.Opening event) {
        disarmConfirmation();
    }

    /** A prompt must be drawn again after a screen or focus transition. */
    public static void disarmConfirmation() {
        PRESS.hide();
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (CONFIRM.matches(event.getKey(), event.getScanCode())) confirm(event.getAction());
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        if (CONFIRM.matchesMouse(event.getButton())) confirm(event.getAction());
    }

    private static void confirm(int action) {
        var game = Minecraft.getInstance();
        var shown = shown(game);
        if (CONFIRM.isConflictContextAndModifierActive() && PRESS.press(shown, action == GLFW.GLFW_PRESS)) {
            prompt = null;
            PacketDistributor.sendToServer(new RilgarTaxiPromptNetwork.Confirm(shown.offer().nonce()));
        }
    }

    @SubscribeEvent
    public static void draw(RenderGuiEvent.Post event) {
        var game = Minecraft.getInstance();
        var shown = shown(game);
        if (shown == null) {
            disarmConfirmation();
            return;
        }
        var text = Component.translatable("prompt.racmc.rilgar_taxi", CONFIRM.getTranslatedKeyMessage());
        var graphics = event.getGuiGraphics();
        graphics.drawCenteredString(game.font, text, graphics.guiWidth() / 2, graphics.guiHeight() / 2 + 22, 0xFFFFFF);
        PRESS.draw(shown, Rac1HydroHeldKeys.down(CONFIRM, true));
    }

    private static Shown shown(Minecraft game) {
        return current(game) && game.isWindowActive() && game.screen == null && game.getOverlay() == null
                && !game.isPaused() && !game.options.hideGui && !CONFIRM.isUnbound()
                ? new Shown(prompt, CONFIRM.getKey(), CONFIRM.getKeyModifier()) : null;
    }

    private static boolean current(Minecraft game) {
        return prompt != null && game.player == prompt.player() && game.level == prompt.world()
                && game.player.isAlive() && !game.player.isSpectator() && !game.player.isPassenger()
                && game.getConnection() == prompt.connection()
                && game.getConnection().hasChannel(RilgarTaxiPromptNetwork.Confirm.TYPE);
    }
}
