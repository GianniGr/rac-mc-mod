package com.github.giannigr.racmc.presentation.client.actions;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionPresentation;
import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltPlayerRendering;
import com.github.giannigr.racmc.presentation.client.crank.CrankActorPose;
import com.github.giannigr.racmc.presentation.client.crank.CrankOperatingCamera;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Scoped native-Steve pose hooks. Original channel calibration is supplied, not guessed here.
 * Third-person runs after setupAnim; first-person requires an explicit complete arm+item draw.
 */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class WrenchPlayerPoseHook {
    private static final Deque<Scope> SCOPES = new ArrayDeque<>();
    private static final Map<UUID, Transition> TRANSITIONS = new HashMap<>();
    private static PoseSource source;
    private static HandRenderer handRenderer;

    private WrenchPlayerPoseHook() {}

    public static Player actor() {
        Scope scope = SCOPES.peek();
        return scope == null ? null : scope.player;
    }

    public static float actorPartialTick() {
        Scope scope = SCOPES.peek();
        return scope == null ? 0 : scope.partialTick;
    }

    public static GroundItem groundItem() {
        Scope scope = SCOPES.peek();
        return scope == null ? null : scope.groundItem;
    }

    public static CrankActorPose.Held crankItem() {
        Scope scope = SCOPES.peek();
        return scope == null ? null : scope.crankItem;
    }

    public static void install(PoseSource poses, HandRenderer hands) {
        restoreStaleScopes();
        TRANSITIONS.clear();
        source = poses;
        handRenderer = hands;
    }

    @SubscribeEvent
    public static void before(RenderPlayerEvent.Pre event) {
        if (source == null) return;
        PlayerModel<?> model = event.getRenderer().getModel();
        SCOPES.push(new Scope(model, event.getEntity(), event.getPartialTick(),
                WrenchModelPoseSnapshot.capture(model)));
    }

    /** Called only by the client-only PlayerModel tail Mixin, never by gameplay or packet code. */
    public static void afterSetup(PlayerModel<?> model, LivingEntity entity) {
        Scope scope = SCOPES.peek();
        if (source == null || scope == null || scope.model != model || scope.player != entity) return;
        if (Rac1GoldBoltPlayerRendering.takesPose(entity, scope.partialTick)) return;
        var crank = CrankActorPose.apply(scope.player, model, scope.partialTick);
        if (crank != null) {
            scope.root = crank.root();
            scope.crankItem = crank.held();
            return;
        }
        WrenchActionPresentation action = WrenchActionClient.presentation(
                scope.player, scope.partialTick);
        if (action.phase() == WrenchActionPresentation.Phase.IDLE) {
            TRANSITIONS.remove(scope.player.getUUID());
            scope.root = Rac1TraversalPlayerPose.apply(scope.player, model, scope.partialTick);
            return;
        }
        if (action.phase() == WrenchActionPresentation.Phase.NORMAL) {
            applyGround(scope);
            return;
        }
        Pose pose = source.sample(scope.player, action, scope.partialTick);
        if (pose == null) return;
        Transition start = TRANSITIONS.get(scope.player.getUUID());
        if (start == null || start.serial != action.serial()) {
            start = new Transition(action.serial(), new Pose(new org.joml.Matrix4f(),
                    Part.from(model.rightArm), Part.from(model.leftArm), 0));
            TRANSITIONS.put(scope.player.getUUID(), start);
        }
        Part.blend(start.pose.rightArm, pose.rightArm, action.bodyBlendWeight()).apply(model.rightArm);
        Part.blend(start.pose.leftArm, pose.leftArm, action.bodyBlendWeight()).apply(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.head.yRot -= pose.headYawCorrection;
        model.hat.copyFrom(model.head);
        scope.root = new org.joml.Matrix4f(pose.root);
    }

    private static void applyGround(Scope scope) {
        var draw = WrenchGroundRendering.pose(scope.player, scope.partialTick);
        if (draw == null) return;
        float nativeYaw = net.minecraft.util.Mth.rotLerp(scope.partialTick, scope.player.yBodyRotO,
                scope.player.yBodyRot);
        scope.ground = applyGround(scope.model, draw, nativeYaw, scope.player.getScale(), scope.player.isCrouching());
        scope.root = scope.ground.root;
    }

    static GroundPlacement applyGround(PlayerModel<?> model, WrenchGroundRendering.Draw draw,
            float nativeYaw, float scale, boolean crouching) {
        var source = draw.body();
        float weight = draw.weight();
        float yaw = (float) Math.toRadians(net.minecraft.util.Mth.wrapDegrees(draw.yaw() - nativeYaw) * weight);
        var root = new Matrix4f().rotateY(yaw).mul(WrenchGroundRendering.blendTransform(
                new Matrix4f(), source.root(), weight));
        var wrist = new Quaternionf().slerp(source.wrist(), weight);
        var nativeFrame = WrenchSteveRig.world(0, 0, 0, nativeYaw, scale, crouching);
        var grip = WrenchGroundRendering.alignGrip(new WrenchGroundRendering.Body(root,
                Part.blend(Part.from(model.rightArm), Part.from(source.right()), weight).rigPart(),
                Part.blend(Part.from(model.leftArm), Part.from(source.left()), weight).rigPart(), wrist),
                nativeFrame, draw);
        var body = grip.body();
        Part.from(body.right()).apply(model.rightArm);
        Part.from(body.left()).apply(model.leftArm);
        (draw.left() ? model.leftArm : model.rightArm).yScale *= grip.armLength();
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.head.yRot -= yaw;
        model.hat.copyFrom(model.head);
        var head = nativeFrame.invert().transformPosition(WrenchGroundRendering.point(draw.arc().head()));
        return new GroundPlacement(root, WrenchGroundRendering.wristAdjustment(wrist, grip.armLength()), head, weight);
    }

    /** Inside the native pushed model frame, before body AND all layers. */
    public static void applyModelRoot(LivingEntity entity, com.mojang.blaze3d.vertex.PoseStack poses) {
        Scope scope = SCOPES.peek();
        if (scope == null || scope.player != entity || scope.root == null || scope.rootApplied) return;
        if (scope.ground != null) scope.groundItem = scope.ground.item(poses.last().pose());
        poses.mulPose(scope.root);
        scope.rootApplied = true;
    }

    @SubscribeEvent
    public static void after(RenderPlayerEvent.Post event) {
        Scope scope = SCOPES.peek();
        if (scope != null && scope.player == event.getEntity()
                && scope.model == event.getRenderer().getModel()) {
            SCOPES.pop().restore();
        }
    }

    @SubscribeEvent
    public static void firstPerson(RenderHandEvent event) {
        if (CrankOperatingCamera.detachedReturn()) {
            event.setCanceled(true);
            return;
        }
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null || source == null || handRenderer == null
                || Rac1GoldBoltPlayerRendering.takesPose(player, event.getPartialTick())) return;
        WrenchActionPresentation action = WrenchActionClient.presentation(player);
        if (action.phase() != WrenchActionPresentation.Phase.IDLE
                && handRenderer.render(event, player, action, source)) {
            // Returning true promises the caller already drew the complete custom arm/item pass.
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void nextTick(ClientTickEvent.Pre event) {
        // A canceled render or exceptional render without Post cannot leak model pivots forever.
        restoreStaleScopes();
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) TRANSITIONS.clear();
        else TRANSITIONS.keySet().removeIf(id -> level.getPlayerByUUID(id) == null);
    }

    private static void restoreStaleScopes() {
        while (!SCOPES.isEmpty()) SCOPES.pop().restore();
    }

    /** Absolute native model values: pixels for pivots, radians for rotations; no limb scaling. */
    public record Part(float x, float y, float z, float xRot, float yRot, float zRot) {
        public Part {
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)
                    || !Float.isFinite(xRot) || !Float.isFinite(yRot) || !Float.isFinite(zRot)) {
                throw new IllegalArgumentException("Non-finite Steve pose");
            }
        }

        private void apply(ModelPart part) {
            part.setPos(x, y, z);
            part.setRotation(xRot, yRot, zRot);
        }

        private static Part from(ModelPart part) {
            return new Part(part.x, part.y, part.z, part.xRot, part.yRot, part.zRot);
        }

        private static Part from(com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig.Part part) {
            return new Part(part.x(), part.y(), part.z(), part.xRot(), part.yRot(), part.zRot());
        }

        private WrenchSteveRig.Part rigPart() {
            return new WrenchSteveRig.Part(x, y, z, xRot, yRot, zRot);
        }

        private static Part blend(Part from, Part to, double weight) {
            float t = (float) Math.clamp(weight, 0, 1);
            if (t == 0) return from;
            if (t == 1) return to;
            var q = new org.joml.Quaternionf().rotationZYX(from.zRot, from.yRot, from.xRot)
                    .slerp(new org.joml.Quaternionf().rotationZYX(to.zRot, to.yRot, to.xRot), t);
            var euler = q.getEulerAnglesZYX(new org.joml.Vector3f());
            return new Part(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t,
                    from.z + (to.z - from.z) * t, euler.x, euler.y, euler.z);
        }
    }

    public record Pose(org.joml.Matrix4f root, Part rightArm, Part leftArm, float headYawCorrection) {}

    record GroundPlacement(Matrix4f root, Matrix4f wrist, Vector3f head, float weight) {
        GroundItem item(Matrix4fc renderFrame) {
            return new GroundItem(wrist, renderFrame.transformPosition(head, new Vector3f()), weight);
        }
    }

    public record GroundItem(Matrix4f wrist, Vector3f renderHead, float weight) {}

    @FunctionalInterface
    public interface PoseSource {
        Pose sample(Player player, WrenchActionPresentation action, float partialTick);
    }

    @FunctionalInterface
    public interface HandRenderer {
        boolean render(RenderHandEvent event, Player player, WrenchActionPresentation action,
                PoseSource poses);
    }

    private static final class Scope {
        final PlayerModel<?> model;
        final Player player;
        final float partialTick;
        final WrenchModelPoseSnapshot saved;
        org.joml.Matrix4f root;
        GroundPlacement ground;
        GroundItem groundItem;
        CrankActorPose.Held crankItem;
        boolean rootApplied;

        Scope(PlayerModel<?> model, Player player, float partialTick, WrenchModelPoseSnapshot saved) {
            this.model = model;
            this.player = player;
            this.partialTick = partialTick;
            this.saved = saved;
        }
        void restore() {
            saved.restore();
        }
    }

    private record Transition(long serial, Pose pose) {}

}
