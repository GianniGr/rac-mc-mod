package com.github.giannigr.racmc.presentation.client.crank;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.presentation.level.Rac1LevelDisplay;
import com.github.giannigr.racmc.presentation.client.visibomb.VisibombClient;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.crank.CrankSnapshot;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/** Applies an optional view only to the local player attached to the accepted operating session. */
public final class CrankOperatingCamera {
    private static Session session;
    private static CrankCameraCurve.Pose returning;
    private static long returnTick;
    private static CrankCameraCurve.Pose displayed;

    private static final class Session {
        final long latch;
        final CrankCameraLease lease = new CrankCameraLease();
        CrankCameraCurve curve;
        CrankSnapshot frame;
        long mediaGeneration;

        Session(CrankSnapshot frame) {
            latch = frame.latchTick();
            this.frame = frame;
        }
    }

    private CrankOperatingCamera() {}

    static void tick(Minecraft mc, CrankSnapshot frame) {
        if (frame == null) {
            if (session != null) {
                if (displayed != null && owns(mc)) {
                    returning = displayed;
                    returnTick = mc.level.getGameTime();
                }
                release(mc);
            }
            return;
        }
        if (session == null || session.latch != frame.latchTick()) {
            clear(mc);
            session = new Session(frame);
            var art = Rac1LevelDisplay.crankArt(mc.level);
            var camera = mc.gameRenderer.getMainCamera();
            if (!usable(mc) || art == null || camera.getEntity() != mc.player) return;
            var authored = art.cameras().entrySet().stream()
                    .filter(entry -> NovalisCranks.id(entry.getKey()).equals(frame.placement()))
                    .map(java.util.Map.Entry::getValue).findFirst().orElse(null);
            if (authored == null) return;
            var initial = vanilla(camera);
            var curve = new CrankCameraCurve(initial, frame.feet(), authored);
            if (clearPose(mc, curve.acceptedPose(), initial.eye()) == null) return;
            if (session.lease.enter(true, true, mc.options.getCameraType(), type -> perspective(mc, type))) {
                session.mediaGeneration = art.generation();
                session.curve = curve;
                displayed = initial;
            }
        }
        session.frame = frame;
        if (session.curve != null && !owns(mc)) {
            session.lease.perspectiveChanged(mc.options.getCameraType());
            session.lease.close(mc.options.getCameraType(), type -> perspective(mc, type));
            session.curve = null;
            displayed = null;
        }
    }

    private static boolean usable(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.player.isAlive()
                && mc.getCameraEntity() == mc.player && mc.screen == null && mc.isWindowActive()
                && !VisibombClient.following() && !Rac1GoldBoltClient.movementLocked(mc.player);
    }

    private static boolean owns(Minecraft mc) {
        var art = Rac1LevelDisplay.crankArt(mc.level);
        return session != null && session.curve != null && usable(mc)
                && art != null && art.generation() == session.mediaGeneration
                && session.lease.owns(mc.options.getCameraType());
    }

    public static boolean ownsLook() {
        return owns(Minecraft.getInstance());
    }

    public static boolean detachedReturn() {
        return returning != null && displayed != null && usable(Minecraft.getInstance());
    }

    static float steeringYaw(Minecraft mc) {
        if (owns(mc) && displayed != null) return (float) Math.toDegrees(displayed.yaw());
        var camera = mc.gameRenderer.getMainCamera();
        return camera.getEntity() == mc.player ? camera.getYRot() : mc.player.getYRot();
    }

    public static CrankCameraCurve.Pose adjust(Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        if (camera != mc.gameRenderer.getMainCamera()) return null;
        if (owns(mc) && camera.getEntity() == mc.player) {
            var frame = session.frame;
            double elapsed = Math.max(0, CrankClient.viewTick(frame, partial) - frame.latchTick()) / 20;
            session.curve.advance(elapsed, frame.feet());
            var target = session.curve.sample((elapsed * 60) % 1);
            var safe = clearPose(mc, target, displayed == null ? camera.getPosition() : displayed.eye());
            if (safe != null) {
                displayed = safe;
                return safe;
            }
            session.lease.close(mc.options.getCameraType(), type -> perspective(mc, type));
            session.curve = null;
            displayed = null;
        } else if (returning != null && usable(mc) && camera.getEntity() == mc.player
                && Rac1LevelDisplay.crankArt(mc.level) != null) {
            double elapsed = (mc.level.getGameTime() - returnTick + partial) / 20;
            var normal = vanilla(camera);
            var pose = CrankCameraCurve.returning(returning, normal, elapsed);
            if (pose != normal && clearPose(mc, pose,
                    displayed == null ? returning.eye() : displayed.eye()) != null) {
                displayed = pose;
                return pose;
            }
            returning = null;
            displayed = null;
        }
        if (!owns(mc)) displayed = null;
        return null;
    }

    private static CrankCameraCurve.Pose clearPose(Minecraft mc, CrankCameraCurve.Pose pose, Vec3 from) {
        return CrankCameraClearance.visible(pose, mc.player.getEyePosition(), from, (a, b) ->
                mc.level.hasChunkAt(BlockPos.containing(a)) && mc.level.hasChunkAt(BlockPos.containing(b))
                        && mc.level.hasChunkAt(BlockPos.containing(a.x, b.y, b.z))
                        && mc.level.hasChunkAt(BlockPos.containing(b.x, b.y, a.z))
                        && (a.distanceToSqr(b) < 1e-10 || !NovalisMechanismCollision.blocksRay(mc.level, a, b)
                        && TriangleRays.misses(TriangleRays.clip(mc.level,
                        new ClipContext(a, b, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player)))));
    }

    private static CrankCameraCurve.Pose vanilla(Camera camera) {
        return new CrankCameraCurve.Pose(camera.getPosition(), Math.toRadians(camera.getYRot()),
                Math.toRadians(camera.getXRot()), 0);
    }

    static void clear(Minecraft mc) {
        release(mc);
        returning = null;
        displayed = null;
    }

    private static void release(Minecraft mc) {
        if (session != null) session.lease.close(mc.options.getCameraType(), type -> perspective(mc, type));
        session = null;
    }

    private static void perspective(Minecraft mc, net.minecraft.client.CameraType type) {
        mc.options.setCameraType(type);
        mc.gameRenderer.checkEntityPostEffect(type.isFirstPerson() ? mc.getCameraEntity() : null);
        mc.levelRenderer.needsUpdate();
    }
}
