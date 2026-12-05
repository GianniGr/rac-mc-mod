package com.github.giannigr.racmc.presentation.client.suckcannon;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.games.rac1.asset.suckcannon.SuckCannonMedia;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

final class SuckCannonView {
    private SuckCannonView() {}

    static Vec3 firstPerson(Minecraft mc, RenderLevelStageEvent event, SuckCannonMedia media, Vec3 start) {
        var player = mc.player;
        if (player == null || mc.options.hideGui || player.isScoping() || player.isSleeping()) return null;
        var use = player.getUseItem();
        if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND
                && (use.is(Items.BOW) || use.is(Items.CROSSBOW))) return null;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!(stack.getItem() instanceof SuckCannonItem)) return null;

        var camera = event.getCamera();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var handProjection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(camera, partial, false));
        var hand = new PoseStack();
        renderer.racmc$bobHurt(hand, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(hand, partial);
        hand.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial)
                - Mth.lerp(partial, player.xBobO, player.xBob)) * .1f));
        hand.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial)
                - Mth.lerp(partial, player.yBobO, player.yBob)) * .1f));
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var baked = mc.getItemRenderer().getModel(stack, mc.level, player, player.getId() + context.ordinal());
        if (!baked.isCustomRenderer()) return null;
        baked.getTransforms().getTransform(context).apply(left, hand);
        hand.mulPose(SuckCannonDrawing.firstPerson(media, handProjection, left));
        var sample = SuckCannonDrawing.held(media, player, stack, partial);
        var mouth = hand.last().pose().transformPosition(new Vector3f(sample.mouth()));
        var inverse = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        var forward = SuckCannonClient.vec(camera.rotation().transform(new Vector3f(0, 0, -1)));
        return lift(handProjection, inverse, mouth, camera.getPosition(), forward, start);
    }

    static Vec3 lift(Matrix4fc handProjection, Matrix4fc inverse, Vector3f mouth, Vec3 eye, Vec3 forward, Vec3 accepted) {
        double depth = accepted.subtract(eye).dot(forward);
        if (depth < .10 || depth > 2 || mouth.z > -.05f) return null;
        var screen = handProjection.transformProject(new Vector3f(mouth));
        if (!screen.isFinite() || Math.abs(screen.x) >= 1 || Math.abs(screen.y) >= 1) return null;
        var near = inverse.transformProject(new Vector3f(screen.x, screen.y, -1));
        var far = inverse.transformProject(new Vector3f(screen.x, screen.y, .9f));
        if (!near.isFinite() || !far.isFinite()) return null;
        Vec3 origin = SuckCannonClient.vec(near), line = SuckCannonClient.vec(far).subtract(origin);
        double span = line.dot(forward);
        if (span <= 1e-6) return null;
        return eye.add(origin.add(line.scale((depth - origin.dot(forward)) / span)));
    }

    static boolean clear(Player player, Vec3 from, Vec3 to) {
        var level = player.level();
        var a = BlockPos.containing(from);
        var b = BlockPos.containing(to);
        if (!level.hasChunksAt(a, b) || !level.getWorldBorder().isWithinBounds(a)
                || !level.getWorldBorder().isWithinBounds(b)
                || TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) return false;
        for (var crate : level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(from, to).inflate(.01),
                falling -> RangedCrateHits.eligible(falling.getBlockState()))) {
            var bounds = crate.getBoundingBox();
            if (bounds.contains(from) || bounds.contains(to) || bounds.clip(from, to).isPresent()) return false;
        }
        return true;
    }
}
