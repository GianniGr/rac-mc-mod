package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.RacMcConstants;
import java.util.function.Consumer;
import java.util.function.DoubleUnaryOperator;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** A temporary F5 perspective owned by one visible ceremony. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldBoltCamera {
    private static final float LOOK_PITCH = -8;
    private static final double BOOM = 4;

    private Rac1GoldBoltCamera() {}

    static final class Lease {
        private boolean pending;
        private boolean owned;

        Lease(CameraType initial) {
            pending = initial == CameraType.FIRST_PERSON;
        }

        void enter(CameraType current, boolean ready, Consumer<CameraType> set) {
            if (!pending || !ready || current != CameraType.FIRST_PERSON) return;
            pending = false;
            set.accept(CameraType.THIRD_PERSON_FRONT);
            owned = true;
        }

        void changed(CameraType current, CameraType next) {
            if (current == next) return;
            pending = false;
            owned = false;
        }

        boolean owns(CameraType current) {
            return owned && current == CameraType.THIRD_PERSON_FRONT;
        }

        void release(CameraType current, Consumer<CameraType> set) {
            boolean restore = owns(current);
            pending = false;
            owned = false;
            if (restore) set.accept(CameraType.FIRST_PERSON);
        }
    }

    static void perspective(Minecraft mc, CameraType type) {
        mc.options.setCameraType(type);
        mc.gameRenderer.checkEntityPostEffect(type.isFirstPerson() ? mc.getCameraEntity() : null);
        mc.levelRenderer.needsUpdate();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void angles(ViewportEvent.ComputeCameraAngles event) {
        if (!(event.getCamera().getEntity() instanceof LocalPlayer entity)) return;
        float yaw = Rac1GoldBoltClient.frontCameraYaw(entity);
        if (!Float.isFinite(yaw)) return;
        var eye = entity.getEyePosition((float) event.getPartialTick());
        double distance = BOOM * entity.getScale();
        event.setYaw(frontYaw(yaw, candidate -> {
            var away = Vec3.directionFromRotation(LOOK_PITCH, (float) candidate);
            var hit = TriangleRays.clip(entity.level(), new ClipContext(eye, eye.add(away.scale(distance)),
                    ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity));
            return eye.distanceTo(hit.getLocation());
        }));
        // Camera.setup flips this yaw and pitch before its native eight-ray boom clip.
        event.setPitch(LOOK_PITCH);
    }

    /** Prefer straight on; close terrain can use another angle within the front hemisphere. */
    static float frontYaw(float facing, DoubleUnaryOperator clearance) {
        double center = clearance.applyAsDouble(facing);
        if (center >= 1.65) return facing;
        float left = Mth.wrapDegrees(facing - 38);
        float right = Mth.wrapDegrees(facing + 38);
        double leftRoom = clearance.applyAsDouble(left);
        double rightRoom = clearance.applyAsDouble(right);
        if (Math.max(leftRoom, rightRoom) <= center + .25) return facing;
        return leftRoom >= rightRoom ? left : right;
    }
}
