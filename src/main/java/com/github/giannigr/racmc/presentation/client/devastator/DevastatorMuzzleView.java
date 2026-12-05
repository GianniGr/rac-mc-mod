package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Lift the exact hand-pass socket ray into the depth-tested world pass at native launch depth. */
final class DevastatorMuzzleView {
    record Socket(Vec3 lip, Vec3 bore, double scale) {
        Socket(Vec3 lip, Vec3 bore) { this(lip, bore, 1); }
    }

    private DevastatorMuzzleView() {}

    static Socket firstPerson(Minecraft mc, RenderLevelStageEvent event, DevastatorMedia source, Vec3 launch) {
        var player = mc.player;
        var camera = event.getCamera();
        if (player == null || camera.getEntity() != player || !mc.options.getCameraType().isFirstPerson()
                || mc.options.hideGui || player.isSpectator() || player.isSleeping() || player.isScoping()
                || !player.getMainHandItem().is(RacMcItems.DEVASTATOR.get())) return null;
        var off = player.getOffhandItem();
        if ((off.is(Items.BOW) || off.is(Items.CROSSBOW)) && player.isUsingItem()
                && player.getUsedItemHand() == InteractionHand.OFF_HAND) return null;

        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!stack.is(RacMcItems.DEVASTATOR.get())) return null;

        // As in BlasterMuzzleVisual, native camera rotation cancels in the hand pass.
        // The Devastator Forge hook consumes vanilla swing/equip, so only native bob and lag remain.
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var handProjection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(camera, partial, false));
        var pose = new PoseStack();
        renderer.racmc$bobHurt(pose, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(pose, partial);
        pose.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial)
                - Mth.lerp(partial, player.xBobO, player.xBob)) * .1f));
        pose.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial)
                - Mth.lerp(partial, player.yBobO, player.yBob)) * .1f));
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var model = mc.getItemRenderer().getModel(stack, mc.level, player, player.getId() + context.ordinal());
        if (!model.isCustomRenderer()) return null;
        model.getTransforms().getTransform(context).apply(left, pose);
        var sample = DevastatorRegistration.launcher().firstPerson(source, handProjection, player, left, pose);
        var hand = pose.last().pose();
        var lip = hand.transformPosition(sample.lip());
        var bore = hand.transformDirection(new Vector3f(sample.bore())).normalize();
        var inverseWorldClip = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        var forward = vec(camera.rotation().transform(new Vector3f(0, 0, -1)));
        return lift(handProjection, inverseWorldClip, lip, bore, camera.getPosition(), forward, launch);
    }

    static Socket lift(Matrix4fc handProjection, Matrix4fc inverseWorldClip, Vector3fc lip, Vector3fc bore,
                       Vec3 eye, Vec3 forward, Vec3 launch) {
        double depth = launch.subtract(eye).dot(forward);
        if (depth < .10 || depth > 2 || lip.z() > -.05f) return null;
        var screen = handProjection.transformProject(new Vector3f(lip));
        if (!screen.isFinite() || Math.abs(screen.x) >= 1 || Math.abs(screen.y) >= 1) return null;
        // Lift two points with the same depth ratio so the posed bore, not just its position,
        // survives the change of projection (hand FOV, world FOV, bob and look lag can differ).
        var tangent = new Vector3f(lip).fma(.25f, bore);
        var screenTangent = handProjection.transformProject(tangent, new Vector3f());
        var at = atDepth(inverseWorldClip, screen, forward, depth);
        var ahead = atDepth(inverseWorldClip, screenTangent, forward, depth * tangent.z / lip.z());
        var screenUp = handProjection.transformProject(new Vector3f(lip).add(0, .25f, 0));
        var above = atDepth(inverseWorldClip, screenUp, forward, depth);
        if (at == null || ahead == null || above == null || at.distanceToSqr(ahead) < 1e-8) return null;
        // The hand is drawn at a different apparent distance. Match its angular scale at
        // emergence, then restore the native class-153 scale as the flight joins tracking.
        double scale = Math.clamp(at.distanceTo(above) / .25, .05, 1);
        return new Socket(eye.add(at), ahead.subtract(at).normalize(), scale);
    }

    private static Vec3 atDepth(Matrix4fc inverse, Vector3f screen, Vec3 forward, double depth) {
        var a = inverse.transformProject(new Vector3f(screen.x, screen.y, -1));
        var b = inverse.transformProject(new Vector3f(screen.x, screen.y, .9f));
        if (!a.isFinite() || !b.isFinite()) return null;
        var origin = vec(a);
        var line = vec(b).subtract(origin);
        double span = line.dot(forward);
        if (span <= 1e-6) return null;
        return origin.add(line.scale((depth - origin.dot(forward)) / span));
    }

    static Vec3 vec(Vector3fc point) { return new Vec3(point.x(), point.y(), point.z()); }
}
