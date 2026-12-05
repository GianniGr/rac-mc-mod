package com.github.giannigr.racmc.presentation.client.hoverboard;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.hoverboard.HoverboardPayload;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class HoverboardClient {
    private static LocalPlayer localRider;
    private static Rac1Hoverboard board;
    private static boolean ownsChaseView;
    private static float chaseHeading;
    private static long epoch;
    private static long sequence;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var player = client.player;
        var mounted = player != null && player.isAlive() && !player.isSpectator()
                && player.getVehicle() instanceof Rac1Hoverboard ride && !ride.isRemoved() ? ride : null;
        if (mounted != board || player != localRider) {
            endSeat(client);
            if (mounted != null) {
                localRider = player;
                board = mounted;
                if (client.options.getCameraType().isFirstPerson() && client.getCameraEntity() == player) {
                    player.setYRot(mounted.getYRot());
                    player.setXRot(12);
                    client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    chaseHeading = mounted.getYRot();
                    ownsChaseView = true;
                }
            }
        }
        if (board == null) return;
        HoverboardResources.request();
        var options = client.options;
        if (options.getCameraType() != CameraType.THIRD_PERSON_BACK) ownsChaseView = false;
        if (ownsChaseView && client.getCameraEntity() == player) {
            float heading = board.getYRot();
            // Follow the board turn in the automatic chase view while preserving mouse-look offset.
            player.setYRot(player.getYRot() + Mth.wrapDegrees(heading - chaseHeading));
            chaseHeading = heading;
        }
        long session = board.inputEpoch();
        if (session != epoch) {
            epoch = session;
            sequence = 0;
        }
        if (session == 0) return;
        boolean active = client.isWindowActive() && !client.isPaused()
                && client.screen == null && client.getCameraEntity() == player;
        boolean moving = active && board.isReleased();
        int flags = active ? HoverboardPayload.keys(moving && options.keyUp.isDown(), moving && options.keyDown.isDown(),
                moving && options.keyLeft.isDown(), moving && options.keyRight.isDown(),
                moving && options.keyJump.isDown(), moving && options.keySprint.isDown(), options.keyShift.isDown()) : 0;
        PacketDistributor.sendToServer(new HoverboardPayload(epoch, ++sequence, flags));
    }

    private static void endSeat(Minecraft client) {
        if (ownsChaseView && client.options.getCameraType() == CameraType.THIRD_PERSON_BACK) {
            client.options.setCameraType(CameraType.FIRST_PERSON);
        }
        ownsChaseView = false;
        localRider = null;
        board = null;
        epoch = 0;
        sequence = 0;
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        endSeat(Minecraft.getInstance());
    }

    private HoverboardClient() {}
}
