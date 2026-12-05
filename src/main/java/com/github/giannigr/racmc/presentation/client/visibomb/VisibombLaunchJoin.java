package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombGunItem;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombMissile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Rejoins only the first 1.4 blocks of the rendered missile. The server entity stays at its tracked spawn. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
final class VisibombLaunchJoin {
    private static final Map<UUID, Socket> PALMS = new HashMap<>();
    private static ClientLevel world;
    private static Vec3 eye;
    private static Vec3 localMouth;
    private static UUID localToken;
    private static long frame;

    private record Socket(Vec3 mouth, long frame) {}

    private VisibombLaunchJoin() {}

    @SubscribeEvent public static void frame(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        var mc = Minecraft.getInstance();
        if (world != mc.level) {
            world = mc.level;
            PALMS.clear();
        }
        frame++;
        PALMS.values().removeIf(socket -> frame - socket.frame() > 1);
        eye = event.getCamera().getPosition();
        localMouth = null;
        localToken = null;
        var player = mc.player;
        if (player == null || event.getCamera().getEntity() != player || !mc.options.getCameraType().isFirstPerson()
                || mc.options.hideGui || !player.isAlive() || player.isSpectator() || player.isScoping()
                || !(player.getMainHandItem().getItem() instanceof VisibombGunItem)) return;
        var launch = VisibombClient.launch(player.getUUID());
        if (launch == null) return;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!(stack.getItem() instanceof VisibombGunItem)) return;
        var media = VisibombResources.get();
        if (media == null) return;

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var projection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(event.getCamera(), partial, false));
        var stackPose = new PoseStack();
        renderer.racmc$bobHurt(stackPose, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(stackPose, partial);
        stackPose.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial)
                - Mth.lerp(partial, player.xBobO, player.xBob)) * .1F));
        stackPose.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial)
                - Mth.lerp(partial, player.yBobO, player.yBob)) * .1F));
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var baked = mc.getItemRenderer().getModel(stack, world, player, player.getId() + context.ordinal());
        if (!baked.isCustomRenderer()) return;
        baked.getTransforms().getTransform(context).apply(left, stackPose);
        var posed = VisibombRendering.firstPerson(media, projection, left, player, partial, stackPose);
        if (posed == null) return;
        var inverse = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        var forward = VisibombHeldPose.vec(new Vector3f(0, 0, -1).rotate(event.getCamera().rotation()));
        localMouth = VisibombHeldPose.lift(projection, inverse,
                stackPose.last().pose().transformPosition(new Vector3f(posed.mouth())), eye, forward, launch.frame().point());
        if (localMouth != null) localToken = launch.frame().token();
    }

    static void capture(Player owner, Matrix4fc socket, Vector3f mouth) {
        if (world != owner.level() || eye == null || PALMS.size() >= 64
                || VisibombClient.launch(owner.getUUID()) == null || owner.distanceToSqr(eye) > 48 * 48) return;
        var position = eye.add(VisibombHeldPose.vec(socket.transformPosition(new Vector3f(mouth))));
        PALMS.put(owner.getUUID(), new Socket(position, frame));
    }

    static Vec3 offset(VisibombMissile missile, float partial) {
        if (missile.level() != world || !(missile.getOwner() instanceof Player owner)
                || !(owner.getMainHandItem().getItem() instanceof VisibombGunItem)) return Vec3.ZERO;
        var launch = VisibombClient.launch(owner.getUUID());
        if (launch == null || !missile.getUUID().equals(launch.frame().token())) return Vec3.ZERO;
        var mc = Minecraft.getInstance();
        Vec3 mouth = missile.getUUID().equals(localToken) ? localMouth : null;
        if (mouth == null && (owner != mc.getCameraEntity() || !mc.options.getCameraType().isFirstPerson())) {
            var socket = PALMS.get(owner.getUUID());
            if (socket != null) mouth = socket.mouth();
        }
        if (mouth == null) return Vec3.ZERO;
        var accepted = launch.frame().point();
        var tracked = missile.getPosition(partial);
        if (mouth.distanceToSqr(accepted) > .85 * .85 || tracked.distanceToSqr(accepted) >= 1.4 * 1.4) return Vec3.ZERO;
        var joined = VisibombHeldPose.join(tracked, accepted, mouth);
        return clear(owner, accepted, mouth) && clear(owner, mouth, joined) ? joined.subtract(tracked) : Vec3.ZERO;
    }

    private static boolean clear(Player owner, Vec3 from, Vec3 to) {
        return TriangleRays.clip(world, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner))
                .getType() == HitResult.Type.MISS;
    }
}
