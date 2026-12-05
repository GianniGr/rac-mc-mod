package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Client-only presentation. The movement receiver owns acceptance, tracking and all gameplay state. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class SwingshotPresentation {
    public record Target(int classId, Vec3 anchor) {}

    private record HeldJoint(long serial, Vec3 point) {}
    private record HeldItem(ItemStack stack, long since) {}
    private record Voice(Player actor, long serial, SwingshotSound sound, long started) {}

    private static final SwingshotFrameHistory HISTORY = new SwingshotFrameHistory();
    private static final Map<Player, HeldJoint> JOINTS = new HashMap<>();
    private static final Map<Player, EnumMap<InteractionHand, HeldItem>> EQUIPPED = new WeakHashMap<>();
    private static final List<Voice> VOICES = new ArrayList<>();
    private static final Rac1ItemTextureLease<ResourceLocation> CABLE =
            Rac1ImportedItemDrawing.textures("swingshot_cable");
    private static final int MAX_VOICES = 4;

    private static Function<Player, SwingshotPresentationFrame> frames = player -> null;
    private static Item item;
    private static ClientLevel world;
    private static Player viewer;
    private static Vec3 frameCamera;
    private static SwingshotMediaSlot.Key mediaKey;
    private static long tick;

    private SwingshotPresentation() {}

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    @SuppressWarnings("removal")
    public static final class Models {
        private Models() {}

        @SubscribeEvent public static void baked(ModelEvent.ModifyBakingResult event) {
            SwingshotItemRendering.baked(event);
            SwingshotTargetRendering.baked(event);
        }
    }

    public static void registerItem(RegisterClientExtensionsEvent event, Item swingshot,
                                    Function<Player, SwingshotPresentationFrame> currentFrame) {
        item = Objects.requireNonNull(swingshot);
        frames = Objects.requireNonNull(currentFrame);
        SwingshotItemRendering.register(event, item);
    }

    public static <T extends BlockEntity> void registerTargets(EntityRenderersEvent.RegisterRenderers event,
            BlockEntityType<T> type, Function<T, Target> transform) {
        event.registerBlockEntityRenderer(type, context -> new SwingshotTargetRendering<>(transform));
    }

    /** Main-thread callback for each accepted frame, including RESET and cue-free observer snapshots. */
    public static void accept(SwingshotPresentationFrame frame) {
        var mc = Minecraft.getInstance();
        refresh(mc);
        if (world == null || viewer == null) return;
        var actor = world.getPlayerByUUID(frame.actor());
        var admitted = HISTORY.accept(frame, world.getGameTime(), tick);
        if (HISTORY.current(frame)) {
            VOICES.removeIf(voice -> voice.actor() == actor
                    && (voice.serial() < frame.serial() || frame.phase() == SwingshotPresentationFrame.Phase.RESET
                    && voice.serial() == frame.serial()) && stop(mc, voice));
        }
        if (admitted == null || actor == null || !actor.isAlive() || VOICES.size() >= MAX_VOICES) return;
        var media = SwingshotMediaSlot.get();
        var key = mediaKey;
        if (media == null || media.cues().size() != 3 || key == null
                || !key.equals(SwingshotMediaSlot.currentKey())) return;
        Vec3 at = frame.origin(); // Original calls emit all three slots from the hand item's moby.
        if (viewer.distanceToSqr(at) > 32 * 32) return;
        var voice = new SwingshotSound(media.cues().get(admitted.ordinal()), at, key.generation());
        VOICES.add(new Voice(actor, frame.serial(), voice, tick));
        mc.getSoundManager().play(voice);
    }

    static SwingshotPresentationFrame latest(Player player) {
        if (!player.isAlive() || player.isSpectator()) return null;
        var frame = frames.apply(player);
        return frame != null && frame.actor().equals(player.getUUID())
                && frame.phase() != SwingshotPresentationFrame.Phase.RESET
                && item != null && player.getItemInHand(frame.hand()).is(item) ? frame : null;
    }

    static float deployAge(SwingshotPresentationFrame frame, float partial) {
        if (frame == null) return 0;
        var track = HISTORY.track(frame);
        long start = track == null ? frame.phaseTick() : track.deployTick();
        if (start < 0 || track == null && frame.phase() != SwingshotPresentationFrame.Phase.FIRE)
            return Float.POSITIVE_INFINITY;
        return seconds(frame, start, partial);
    }

    static float heldAge(Player player, InteractionHand hand, ItemStack stack, float partial) {
        var slots = EQUIPPED.get(player);
        var equipped = slots == null ? null : slots.get(hand);
        return equipped == null || equipped.stack() != stack ? Float.POSITIVE_INFINITY
                : (tick - equipped.since() + partial) / 20f;
    }

    private static void trackEquipped() {
        if (item == null) return;
        EQUIPPED.keySet().removeIf(actor -> world.getPlayerByUUID(actor.getUUID()) != actor);
        for (var player : world.players()) {
            for (var hand : InteractionHand.values()) {
                var stack = player.getItemInHand(hand);
                var slots = EQUIPPED.get(player);
                if (!stack.is(item)) {
                    if (slots != null) slots.remove(hand);
                    continue;
                }
                if (slots == null) slots = EQUIPPED.computeIfAbsent(player, key -> new EnumMap<>(InteractionHand.class));
                var equipped = slots.get(hand);
                if (equipped == null || equipped.stack() != stack) slots.put(hand, new HeldItem(stack, tick));
            }
        }
    }

    private static float seconds(SwingshotPresentationFrame frame, long start, float partial) {
        return Math.max(0, frame.serverTick() - start + partial) / 20f;
    }

    static void capture(Player actor, SwingshotPresentationFrame frame, Vector3f joint) {
        if (frameCamera != null && joint.isFinite()) {
            JOINTS.put(actor, new HeldJoint(frame.serial(), frameCamera.add(joint.x, joint.y, joint.z)));
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        tick++;
        var mc = Minecraft.getInstance();
        refresh(mc);
        SwingshotMediaSlot.publishOnTick();
        HISTORY.expire(tick);
        if (world == null) return;
        trackEquipped();
        VOICES.removeIf(voice -> {
            var active = latest(voice.actor());
            return (!voice.actor().isAlive() || voice.actor().isSpectator()
                    || tick - voice.started() >= 3 && (active == null || active.serial() != voice.serial())
                    || world.getPlayerByUUID(voice.actor().getUUID()) != voice.actor()
                    || tick - voice.started() >= 4 && !mc.getSoundManager().isActive(voice.sound())
                    || tick - voice.started() >= 25) && stop(mc, voice);
        });
    }

    private static boolean stop(Minecraft mc, Voice voice) {
        voice.sound().close();
        mc.getSoundManager().stop(voice.sound());
        return true;
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearLevel();
    }

    @SubscribeEvent public static void shutdown(GameShuttingDownEvent event) {
        clearLevel();
    }

    private static void clearLevel() {
        clearMedia(Minecraft.getInstance());
        HISTORY.clear();
        EQUIPPED.clear();
        world = null;
        viewer = null;
        mediaKey = null;
    }

    private static void clearMedia(Minecraft mc) {
        VOICES.forEach(voice -> stop(mc, voice));
        VOICES.clear();
        JOINTS.clear();
        frameCamera = null;
        SwingshotItemRendering.clear();
        SwingshotTargetRendering.clear();
        CABLE.clear();
    }

    private static void refresh(Minecraft mc) {
        if (world != mc.level || viewer != mc.player) {
            clearLevel();
            world = mc.level;
            viewer = mc.player;
        }
        var next = SwingshotMediaSlot.currentKey();
        if (!Objects.equals(next, mediaKey)) {
            clearMedia(mc);
            mediaKey = next;
        }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            refresh(Minecraft.getInstance());
            JOINTS.clear();
            frameCamera = event.getCamera().getPosition();
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            draw(event);
            JOINTS.clear();
            frameCamera = null;
        }
    }

    private static void draw(RenderLevelStageEvent event) {
        if (world == null || frameCamera == null || item == null) return;
        var mc = Minecraft.getInstance();
        var media = SwingshotMediaSlot.get();
        if (media == null || media.hook() == null) return;
        var buffers = mc.renderBuffers().bufferSource();
        var pose = new PoseStack();
        for (var actor : world.players()) {
            var frame = latest(actor);
            if (frame == null) continue;
            boolean localFirstPerson = actor == mc.player && actor == event.getCamera().getEntity()
                    && mc.options.getCameraType().isFirstPerson();
            float partial = event.getPartialTick().getGameTimeDeltaPartialTick(localFirstPerson
                    || !world.tickRateManager().isEntityFrozen(actor));
            var track = HISTORY.track(frame);
            Vec3 hook = track == null ? frame.hook() : track.hook(partial);
            if (hook.distanceToSqr(frameCamera) > 64 * 64 || !world.hasChunkAt(BlockPos.containing(hook))) continue;
            Vec3 joint = localFirstPerson ? firstPerson(event, actor, frame) : observerJoint(actor, frame);
            long latch = track == null ? frame.phaseTick() : track.latchTick();
            boolean contact = frame.phase() != SwingshotPresentationFrame.Phase.FIRE;
            float sinceLatch = latch < 0 ? 0 : seconds(frame, latch, partial);
            boolean retract = frame.phase() == SwingshotPresentationFrame.Phase.RETRACT;
            var sample = retract ? SwingshotPose.sample(media.hook(), 7, seconds(frame, frame.phaseTick(), partial), false)
                    : SwingshotPose.hook(media.hook(), true, contact, contact ? sinceLatch : deployAge(frame, partial));
            int light = LevelRenderer.getLightColor(world, BlockPos.containing(hook));
            pose.pushPose();
            Vec3 relative = hook.subtract(frameCamera);
            pose.translate(relative.x, relative.y, relative.z);
            pose.mulPose(SwingshotItemRendering.forward(frame.anchor().subtract(frame.origin()).normalize()));
            SwingshotItemRendering.draw(media.hook(), sample, SwingshotItemRendering.HOOK, pose, buffers, light, true);
            pose.popPose();
            if (joint == null || media.cable() == null
                    || !clearToJoint(actor, localFirstPerson ? frameCamera : actor.getEyePosition(partial), joint)) continue;
            var cable = SwingshotCable.strip(joint, hook, frameCamera, contact ? sinceLatch : 0,
                    frame.swing(), area -> empty(actor, area));
            if (cable.isEmpty()) continue;
            var texture = CABLE.get(media, Rac1ImportedItemDrawing.epoch(), new Rac1Texture[] {media.cable()}).getFirst();
            var type = RenderType.entityTranslucent(texture);
            var vertices = buffers.getBuffer(type);
            for (int i = 1; i < cable.size(); i++) {
                var previous = cable.get(i - 1);
                var next = cable.get(i);
                vertex(vertices, previous.low(), 0, 0, light);
                vertex(vertices, previous.high(), 0, 1, light);
                vertex(vertices, next.high(), 1, 1, light);
                vertex(vertices, next.low(), 1, 0, light);
            }
            buffers.endBatch(type);
        }
    }

    private static boolean empty(Player actor, AABB area) {
        return world.hasChunksAt(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ))
                && !world.getBlockCollisions(actor, area).iterator().hasNext();
    }

    private static void vertex(VertexConsumer buffer, Vec3 point, float u, float v, int light) {
        Vec3 relative = point.subtract(frameCamera);
        buffer.addVertex((float) relative.x, (float) relative.y, (float) relative.z)
                // PS2 GS channel 0x80 is multiplication by one (also for source alpha).
                .setColor(255, 255, 255, 255).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
    }

    private static Vec3 observerJoint(Player player, SwingshotPresentationFrame frame) {
        var joint = JOINTS.get(player);
        return joint != null && joint.serial() == frame.serial() ? joint.point() : null;
    }

    private static boolean clearToJoint(Player actor, Vec3 eye, Vec3 joint) {
        return eye.distanceToSqr(joint) <= 9 && world.clip(new ClipContext(eye, joint, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, actor)).getType() == HitResult.Type.MISS;
    }

    private static Vec3 firstPerson(RenderLevelStageEvent event, Player actor, SwingshotPresentationFrame frame) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || player != actor || mc.options.hideGui || player.isSleeping() || player.isScoping()) return null;
        if (!handVisible(player, frame.hand())) return null;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var hand = (BlasterHandRendererAccess) renderer.racmc$handRenderer();
        var rendered = frame.hand() == InteractionHand.MAIN_HAND
                ? hand.racmc$renderedMainHand() : hand.racmc$renderedOffHand();
        if (!rendered.is(item)) return null;
        var media = SwingshotMediaSlot.get();
        if (media == null || media.item() == null) return null;
        var camera = event.getCamera();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var projection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(camera, partial, false));
        var pose = new PoseStack();
        renderer.racmc$bobHurt(pose, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(pose, partial);
        pose.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial) - Mth.lerp(partial, player.xBobO, player.xBob)) * .1f));
        pose.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial) - Mth.lerp(partial, player.yBobO, player.yBob)) * .1f));
        boolean slim = SwingshotWrist.slim(player);
        pose.mulPose(SwingshotWrist.inFirstPerson(
                SwingshotItemRendering.arm(player, frame.hand()) == HumanoidArm.LEFT, slim));
        var sample = SwingshotPose.item(media.item(), true, deployAge(frame, partial));
        var original = sample.joint();
        var joint = pose.last().pose().transformPosition(
                SwingshotWrist.fitPoint(original.x, original.y, original.z, slim, new Vector3f()));
        var inverseWorld = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        var look = new Vector3f(0, 0, -1).rotate(camera.rotation());
        return SwingshotCable.firstPersonJoint(projection, inverseWorld, joint, frameCamera,
                new Vec3(look.x, look.y, look.z), frame.origin());
    }

    private static boolean handVisible(Player player, InteractionHand hand) {
        if (player.isUsingItem()) {
            var use = player.getUseItem();
            if (use.is(Items.BOW) || use.is(Items.CROSSBOW)) return player.getUsedItemHand() == hand;
            if (hand == InteractionHand.OFF_HAND && player.getUsedItemHand() == InteractionHand.MAIN_HAND) {
                var off = player.getOffhandItem();
                return !off.is(Items.CROSSBOW) || !CrossbowItem.isCharged(off);
            }
        } else if (hand == InteractionHand.OFF_HAND) {
            var main = player.getMainHandItem();
            return !main.is(Items.CROSSBOW) || !CrossbowItem.isCharged(main);
        }
        return true;
    }
}
