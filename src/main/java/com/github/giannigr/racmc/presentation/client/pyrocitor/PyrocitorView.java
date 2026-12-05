package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.games.rac1.asset.pyrocitor.PyrocitorMedia;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.content.item.PyrocitorItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

final class PyrocitorView {
    private static final Map<UUID, PyrocitorJet.Socket> WORLD_SOCKETS = new HashMap<>();
    private static Vec3 frameCamera;

    private PyrocitorView() {}

    static void beginFrame(Vec3 camera) {
        frameCamera = camera;
        WORLD_SOCKETS.clear();
    }

    static void capture(Player owner, Matrix4fc item, PyrocitorPose.Model model) {
        if (frameCamera == null || WORLD_SOCKETS.size() >= 128 || owner.distanceToSqr(frameCamera) > 48 * 48) return;
        Vec3 lip = frameCamera.add(vec(item.transformPosition(model.lip())));
        Vec3 bore = vec(item.transformDirection(model.bore())).normalize();
        WORLD_SOCKETS.put(owner.getUUID(), new PyrocitorJet.Socket(lip, bore));
    }

    static PyrocitorJet.Socket socket(Minecraft mc, RenderLevelStageEvent event, Player owner,
                                     Vec3 launch, Vec3 end, PyrocitorMedia media) {
        if (!owner.isAlive() || owner.isSpectator() || owner.isSleeping()
                || !(owner.getMainHandItem().getItem() instanceof PyrocitorItem)) return null;
        var camera = event.getCamera();
        if (owner != mc.player || camera.getEntity() != owner || !mc.options.getCameraType().isFirstPerson())
            return WORLD_SOCKETS.get(owner.getUUID());
        var player = mc.player;
        if (mc.options.hideGui || player.isScoping()) return null;
        var off = player.getOffhandItem();
        if ((off.is(Items.BOW) || off.is(Items.CROSSBOW)) && player.isUsingItem()
                && player.getUsedItemHand() == InteractionHand.OFF_HAND) return null;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!(stack.getItem() instanceof PyrocitorItem)) return null;

        // The item extension consumes vanilla swing/equip; the hand pass still inherits
        // native bob and look lag. Rebuild that parent before applying the exact same item fit.
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var projection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(camera, partial, false));
        var pose = new PoseStack();
        renderer.racmc$bobHurt(pose, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(pose, partial);
        pose.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial)
                - Mth.lerp(partial, player.xBobO, player.xBob)) * .1f));
        pose.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial)
                - Mth.lerp(partial, player.yBobO, player.yBob)) * .1f));
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var baked = mc.getItemRenderer().getModel(stack, mc.level, player, player.getId() + context.ordinal());
        if (!baked.isCustomRenderer()) return null;
        baked.getTransforms().getTransform(context).apply(left, pose);
        pose.mulPose(PyrocitorDrawing.firstPersonFit(media, projection, left));
        var hand = pose.last().pose();
        var model = PyrocitorDrawing.heldModel(media);
        var inverse = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        // Use the accepted near plane for emergence, so even a little view lag cannot
        // project the cosmetic bridge behind the paid span.
        Vec3 forward = end.subtract(launch).normalize();
        return lift(projection, inverse, hand.transformPosition(model.lip()),
                hand.transformDirection(model.bore()).normalize(), camera.getPosition(), forward, launch);
    }

    static PyrocitorJet.Socket lift(Matrix4fc projection, Matrix4fc inverseWorld,
                                   Vector3f lip, Vector3f bore, Vec3 eye, Vec3 forward, Vec3 launch) {
        double depth = launch.subtract(eye).dot(forward) + .001;
        if (depth < .10 || depth > 2 || lip.z > -.05f) return null;
        var screen = projection.transformProject(new Vector3f(lip));
        if (!screen.isFinite() || Math.abs(screen.x) >= 1 || Math.abs(screen.y) >= 1) return null;
        var tangent = new Vector3f(lip).fma(.25f, bore);
        var projectedTangent = projection.transformProject(new Vector3f(tangent));
        Vec3 at = atDepth(inverseWorld, screen, forward, depth);
        Vec3 ahead = atDepth(inverseWorld, projectedTangent, forward, depth * tangent.z / lip.z);
        if (at == null || ahead == null || at.distanceToSqr(ahead) < 1e-8) return null;
        return new PyrocitorJet.Socket(eye.add(at), ahead.subtract(at).normalize());
    }

    private static Vec3 atDepth(Matrix4fc inverse, Vector3f screen, Vec3 forward, double depth) {
        var a = inverse.transformProject(new Vector3f(screen.x, screen.y, -1));
        var b = inverse.transformProject(new Vector3f(screen.x, screen.y, .9f));
        if (!a.isFinite() || !b.isFinite()) return null;
        Vec3 origin = vec(a);
        Vec3 line = vec(b).subtract(origin);
        double span = line.dot(forward);
        return span <= 1e-6 ? null : origin.add(line.scale((depth - origin.dot(forward)) / span));
    }

    private static Vec3 vec(Vector3fc point) { return new Vec3(point.x(), point.y(), point.z()); }
}
