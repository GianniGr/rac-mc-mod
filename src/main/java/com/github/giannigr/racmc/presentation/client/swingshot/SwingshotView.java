package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.clank.Rac1HydroHeldKeys;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** Render/audio read seam and local owner checkpoint. The client never simulates or targets a rope. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class SwingshotView {
    private static final long FRAME_TICKS = 6;
    private static final int MAX_VIEWS = 256;
    private static final Map<UUID, Seen> VIEWS = new HashMap<>();
    private static ClientLevel world;
    private static ItemStack heldStack = ItemStack.EMPTY;
    private static InputConstants.Key heldKey;
    private static KeyModifier heldModifier;

    private record Seen(Player player, SwingshotFrame frame, long receiptTick) {}

    private SwingshotView() {}

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    @SuppressWarnings("removal")
    public static final class Setup {
        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            SwingshotNetwork.installClient(SwingshotView::accept, SwingshotView::ownsTravel);
        }
    }

    @Nullable
    public static SwingshotFrame latest(Player actor) {
        Seen seen = current(actor);
        if (seen == null || seen.frame.phase() == SwingshotFrame.Phase.RESET
                || !actor.getItemInHand(seen.frame.hand()).is(RacMcItems.SWINGSHOT.get())) return null;
        if (actor == Minecraft.getInstance().player && (!gameplayContext()
                || seen.frame.phase() != SwingshotFrame.Phase.RETRACT
                    && (!actor.isUsingItem() || actor.getUsedItemHand() != seen.frame.hand() || !useHeld()))) return null;
        return seen.frame;
    }

    private static Seen current(Player actor) {
        var client = Minecraft.getInstance();
        if (world == null || client.level != world || actor.level() != world
                || !actor.isAlive() || actor.isRemoved() || actor.isSpectator() || actor.isPassenger()
                || actor.getAbilities().flying || actor.isFallFlying() || world.getEntity(actor.getId()) != actor) {
            return null;
        }
        Seen seen = VIEWS.get(actor.getUUID());
        return seen != null && seen.player == actor && world.getGameTime() - seen.receiptTick <= FRAME_TICKS
                ? seen : null;
    }

    private static boolean ownsTravel(Player actor) {
        if (actor != Minecraft.getInstance().player) return false;
        Seen seen = current(actor);
        // Native release can precede its authoritative terminal checkpoint by a round trip.
        return seen != null && seen.frame.controlsTravel();
    }

    private static void accept(SwingshotFrame frame) {
        var client = Minecraft.getInstance();
        switchWorld(client.level);
        if (world == null || !world.dimension().location().equals(frame.dimension())
                || !(world.getEntity(frame.entity()) instanceof Player actor)
                || !actor.getUUID().equals(frame.actor())) return;
        Seen old = VIEWS.get(frame.actor());
        if (old != null && old.player == actor && !advances(old.frame, frame)) return;
        if (old == null && VIEWS.size() >= MAX_VIEWS) return;
        VIEWS.put(frame.actor(), new Seen(actor, frame, world.getGameTime()));
        boolean endsTravel = frame.handoff()
                && old != null && old.player == actor && old.frame.serial() == frame.serial()
                && old.frame.controlsTravel();
        if (actor == client.player && actor.isAlive() && (frame.controlsTravel() || endsTravel)) {
            actor.setPos(frame.feet());
            actor.setDeltaMovement(frame.velocity());
            actor.setOnGround(frame.grounded());
        }
    }

    static boolean advances(SwingshotFrame old, SwingshotFrame next) {
        if (next.serial() != old.serial()) return next.serial() > old.serial();
        if (old.phase() == SwingshotFrame.Phase.RESET || next.serverTick() < old.serverTick()
                || next.phase().ordinal() < old.phase().ordinal()) return false;
        return next.serverTick() > old.serverTick() || next.phase() != old.phase();
    }

    @SubscribeEvent
    public static void before(ClientTickEvent.Pre event) {
        var client = Minecraft.getInstance();
        switchWorld(client.level);
        if (world == null) return;
        VIEWS.values().removeIf(seen -> world.getGameTime() - seen.receiptTick > FRAME_TICKS
                || world.getEntity(seen.player.getId()) != seen.player);
        LocalPlayer player = client.player;
        if (player == null || !player.isUsingItem() || !player.getUseItem().is(RacMcItems.SWINGSHOT.get())) {
            forgetKey();
            return;
        }
        var key = client.options.keyUse;
        if (heldStack != player.getUseItem()) {
            heldStack = player.getUseItem();
            heldKey = key.getKey();
            heldModifier = key.getKeyModifier();
        }
        var connection = client.getConnection();
        boolean supported = connection != null && connection.hasChannel(SwingshotNetwork.Held.TYPE);
        boolean invalid = !gameplayContext() || !key.isConflictContextAndModifierActive()
                || !key.getKey().equals(heldKey) || key.getKeyModifier() != heldModifier;
        if (invalid || !useHeld()) {
            if (invalid && supported) {
                PacketDistributor.sendToServer(new SwingshotNetwork.Held(player.getUsedItemHand(), 0, true));
            }
            if (client.gameMode != null) client.gameMode.releaseUsingItem(player);
            forgetKey();
            return;
        }
        if (supported && player.tickCount % 2 == 0) {
            int directions = 0;
            if (client.options.keyUp.isDown()) directions |= SwingshotNetwork.FORWARD;
            if (client.options.keyDown.isDown()) directions |= SwingshotNetwork.BACK;
            if (client.options.keyLeft.isDown()) directions |= SwingshotNetwork.LEFT;
            if (client.options.keyRight.isDown()) directions |= SwingshotNetwork.RIGHT;
            PacketDistributor.sendToServer(new SwingshotNetwork.Held(player.getUsedItemHand(), directions, false));
        }
    }

    private static boolean useHeld() {
        var client = Minecraft.getInstance();
        return Rac1HydroHeldKeys.down(client.options.keyUse, gameplayContext());
    }

    private static boolean gameplayContext() {
        var client = Minecraft.getInstance();
        return client.screen == null && client.getOverlay() == null && client.isWindowActive()
                && client.getCameraEntity() == client.player;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        switchWorld(null);
    }

    private static void switchWorld(ClientLevel next) {
        if (world == next) return;
        world = next;
        VIEWS.clear();
        forgetKey();
    }

    private static void forgetKey() {
        heldStack = ItemStack.EMPTY;
        heldKey = null;
        heldModifier = null;
    }
}
