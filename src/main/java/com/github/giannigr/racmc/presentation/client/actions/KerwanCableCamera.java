package com.github.giannigr.racmc.presentation.client.actions;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

/** One local rear-camera session from an accepted cable grab through the player's landing. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class KerwanCableCamera {
    private static LocalPlayer owner;
    private static ClientLevel level;
    private static final RideView VIEW = new RideView();

    private KerwanCableCamera() {}

    static final class RideView {
        private @Nullable CameraType previous;
        private boolean manual;

        CameraType update(CameraType camera, boolean riding, boolean grounded) {
            if (previous == null) {
                if (!riding) return camera;
                previous = camera;
                return CameraType.THIRD_PERSON_BACK;
            }
            if (camera != CameraType.THIRD_PERSON_BACK) manual = true;
            if (!riding && grounded) {
                boolean returnToFirstPerson = !manual;
                clear();
                return returnToFirstPerson ? CameraType.FIRST_PERSON : camera;
            }
            return camera;
        }

        CameraType cancel(CameraType camera) {
            var restore = previous;
            boolean owns = restore != null && !manual && camera == CameraType.THIRD_PERSON_BACK;
            clear();
            return owns ? restore : camera;
        }

        private void clear() {
            previous = null;
            manual = false;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (owner != player || level != client.level) {
            end(client);
            owner = player;
            level = client.level;
        }
        if (player == null) return;
        if (client.getCameraEntity() != player) {
            // A different camera owns the viewport. Forget this ride without touching that view.
            VIEW.clear();
            return;
        }
        if (!player.isAlive() || player.isPassenger() || player.isSpectator() || player.getAbilities().flying) {
            end(client);
            return;
        }
        int pose = KerwanCablePose.of(player);
        boolean riding = pose == KerwanCablePose.GRAB || pose == KerwanCablePose.SLIDE;
        perspective(client, VIEW.update(client.options.getCameraType(), riding, player.onGround()));
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        end(Minecraft.getInstance());
    }

    private static void end(Minecraft client) {
        perspective(client, VIEW.cancel(client.options.getCameraType()));
        owner = null;
        level = null;
    }

    private static void perspective(Minecraft client, CameraType type) {
        if (client.options.getCameraType() == type) return;
        client.options.setCameraType(type);
        client.gameRenderer.checkEntityPostEffect(type.isFirstPerson() ? client.getCameraEntity() : null);
        client.levelRenderer.needsUpdate();
    }
}
