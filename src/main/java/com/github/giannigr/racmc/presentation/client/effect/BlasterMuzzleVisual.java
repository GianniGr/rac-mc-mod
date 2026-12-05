package com.github.giannigr.racmc.presentation.client.effect;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterHand;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.gameplay.effect.EffectPlaybackSession;
import com.github.giannigr.racmc.gameplay.effect.EffectRuntime.Draw;
import com.github.giannigr.racmc.gameplay.effect.EffectSignal.Point;
import com.github.giannigr.racmc.content.item.Rac1BlasterGrip;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Reprojects the early local shot in the ordinary world effect pass. */
final class BlasterMuzzleVisual {
    static final double JOIN_DISTANCE = 4;
    private static final double GLOW_REFERENCE_DEPTH = 3;

    private BlasterMuzzleVisual() {}

    static void align(Minecraft mc, RenderLevelStageEvent event, EffectPlaybackSession session,
                      List<EffectPlaybackSession.Source> localShots, List<Draw> draws) {
        var frame = frame(mc, event);
        if (frame == null) return;
        var indices = new HashMap<Long, Integer>();
        for (int index = 0; index < draws.size(); index++) indices.put(draws.get(index).handle(), index);
        for (var shot : localShots) {
            var handles = session.projectileSprites(shot.lifecycle());
            var launch = session.launch(shot.lifecycle());
            if (handles.length == 0 || launch == null || vec(shot.tangent()).dot(frame.forward()) < .5) continue;
            var headIndex = indices.get(handles[0]);
            if (headIndex == null) continue;
            var origin = vec(launch.origin());
            var head = vec(draws.get(headIndex).position());
            if (head.distanceToSqr(origin) >= JOIN_DISTANCE * JOIN_DISTANCE) continue;
            var muzzle = frame.muzzleAt(origin);
            if (muzzle == null || !clear(mc, frame.eye(), muzzle)) continue;
            var visibleHead = displayedHead(head, origin, muzzle);
            if (!clear(mc, muzzle, visibleHead)) continue;
            double headDepth = visibleHead.subtract(frame.eye()).dot(frame.forward());
            for (int slot = 0; slot < handles.length; slot++) {
                Integer index = indices.get(handles[slot]);
                if (index != null)
                    draws.set(index, place(draws.get(index), slot, head, origin, muzzle, headDepth));
            }
        }
    }

    static BlasterMuzzleVisual.Frame frame(Minecraft mc, RenderLevelStageEvent event) {
        var player = mc.player;
        if (player == null || event.getCamera().getEntity() != player
                || !mc.options.getCameraType().isFirstPerson() || mc.options.hideGui
                || player.isSpectator() || !player.isAlive() || player.isSleeping() || player.isScoping()
                || !player.getMainHandItem().is(RacMcItems.BLASTER.get())) return null;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!stack.is(RacMcItems.BLASTER.get())) return null;
        var asset = RacMcClient.assets().content().orElse(null);
        if (asset == null || asset.blaster() == null || asset.blaster().mesh().triangleCount() == 0) return null;

        // Reuse the current native hand projection, bob and item transform in the world pass.
        // The native hand cancels its camera rotation before applying this chain.
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var handProjection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(event.getCamera(), partial, false));
        var pose = new PoseStack();
        renderer.racmc$bobHurt(pose, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(pose, partial);
        float armPitch = Mth.lerp(partial, player.xBobO, player.xBob);
        float armYaw = Mth.lerp(partial, player.yBobO, player.yBob);
        pose.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial) - armPitch) * .1f));
        pose.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial) - armYaw) * .1f));
        boolean using = player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND;
        float swing = player.swingingArm == InteractionHand.OFF_HAND ? 0 : player.getAttackAnim(partial);
        var arm = player.getMainArm();
        Rac1BlasterHand.apply(pose, handProjection, arm, using, swing);
        boolean left = arm == HumanoidArm.LEFT;
        var context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var model = mc.getItemRenderer().getModel(stack, mc.level, player, player.getId() + context.ordinal());
        if (!model.isCustomRenderer()) return null;
        model.getTransforms().getTransform(context).apply(left, pose);
        // Cube translation cancels in BlasterItemRenderer. Its animation correction keeps this ring fixed.
        var muzzle = new Vector3f((float) Rac1BlasterGrip.BORE_X, (float) Rac1BlasterGrip.BORE_Y,
                (float) Rac1BlasterGrip.MUZZLE_Z);
        pose.last().pose().transformPosition(muzzle);
        handProjection.transformProject(muzzle);
        if (!muzzle.isFinite() || Math.abs(muzzle.x) >= 1 || Math.abs(muzzle.y) >= 1) return null;
        var worldClip = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        var forward = event.getCamera().rotation().transform(new Vector3f(0, 0, -1));
        return new Frame(worldClip.invert(), muzzle, event.getCamera().getPosition(),
                new Vec3(forward.x, forward.y, forward.z));
    }

    record Frame(Matrix4fc inverseWorldClip, Vector3f muzzle, Vec3 eye, Vec3 forward) {
        Vec3 muzzleAt(Vec3 actualLaunch) {
            // Match screen coordinates at the native launch depth instead of using the cosmetic
            // viewmodel's depth as a world-space fire origin.
            double depth = actualLaunch.subtract(eye).dot(forward);
            if (depth < .1 || depth > 2) return null;
            var relative = atDepth(inverseWorldClip, muzzle, forward, depth);
            if (relative == null) return null;
            var world = eye.add(relative);
            return Math.abs(world.x) <= 30_000_000 && Math.abs(world.y) <= 30_000_000
                    && Math.abs(world.z) <= 30_000_000 ? world : null;
        }
    }

    static Vec3 atDepth(Matrix4fc inverse, Vector3f screen, Vec3 forward, double depth) {
        var a = inverse.transformProject(new Vector3f(screen.x, screen.y, -1));
        var b = inverse.transformProject(new Vector3f(screen.x, screen.y, .9f));
        var origin = new Vec3(a.x, a.y, a.z);
        var line = new Vec3(b.x, b.y, b.z).subtract(origin);
        double span = line.dot(forward);
        if (!a.isFinite() || !b.isFinite() || span <= 1e-6) return null;
        return origin.add(line.scale((depth - origin.dot(forward)) / span));
    }

    static boolean clear(Minecraft mc, Vec3 from, Vec3 to) {
        return TriangleRays.clip(mc.level, new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS;
    }

    static Vec3 displayedHead(Vec3 head, Vec3 launch, Vec3 muzzle) {
        return head.add(muzzle.subtract(launch).scale(1 - join(head.distanceTo(launch))));
    }

    static Draw place(Draw draw, int slot, Vec3 head, Vec3 launch, Vec3 muzzle, double headDepth) {
        double distance = head.distanceTo(launch);
        double progress = join(distance);
        if (progress == 1) return draw;
        var old = vec(draw.position());
        var visibleHead = displayedHead(head, launch, muzzle);
        // At release the ordered trail joins the head back to the lip. Fade back to the
        // original class-305 trail as the head finishes merging with the world trajectory.
        var position = slot == 0 ? visibleHead
                : muzzle.lerp(visibleHead, 1 - (slot - 1) / 16.0).lerp(old, progress);
        // Class 305 creates its glow at launch. The first-person adjustment caps
        // its apparent radius for close views rather than growing it over time.
        // The sprite projection divides apparent size by depth + .5.
        double headScale = Math.clamp((headDepth + .5) / (GLOW_REFERENCE_DEPTH + .5), 0, 1);
        float size = draw.size() * (float) (slot == 0 ? Math.max(headScale, progress) : Mth.lerp(progress, .28, 1));
        int rgba = draw.rgba();
        if (slot != 0 && distance < .8) {
            // Do not stack all 17 bright trail samples on the stationary first frame.
            rgba = (rgba & ~255) | (int) ((rgba & 255) * (distance / .8));
        }
        return new Draw(draw.handle(), draw.asset(), draw.geometry(), new Point(position.x, position.y, position.z),
                size, draw.rotation(), rgba, draw.material(), Mth.lerp(progress, .05, draw.near()), draw.far());
    }

    static Vec3 vec(Point point) {
        return new Vec3(point.x(), point.y(), point.z());
    }

    private static double join(double distance) {
        double t = Math.clamp(distance / JOIN_DISTANCE, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
