package com.github.giannigr.racmc.presentation.client.taunter;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.taunter.TaunterMedia;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.weapons.taunter.TaunterFrame;
import com.github.giannigr.racmc.gameplay.weapons.taunter.TaunterItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class TaunterClient {
    private static final int SOURCE_LIMIT = 24, RINGS_PER_SOURCE = 4;
    private static final int RING_TICKS = 10, MIN_WHISTLE = 10, MAX_WHISTLE = 40;
    private static final Map<UUID, Source> SOURCES = new LinkedHashMap<>();
    private static final Map<UUID, TaunterView.Socket> SOCKETS = new HashMap<>();
    private static long tick;
    private static Level world;
    private static TaunterMedia media;
    private static Vec3 frameCamera;
    private static EffectGpuCatalog gpu;
    private static long gpuGeneration = Long.MIN_VALUE / 2;

    private static final class Source {
        TaunterFrame frame;
        long updated;
        long whistle = -MAX_WHISTLE;
        boolean sounding;
        TaunterSound sound;
        final ArrayDeque<Ring> rings = new ArrayDeque<>();
    }

    private static final class Ring {
        final long born;
        TaunterView.Socket socket;

        Ring(long born) { this.born = born; }
    }

    private TaunterClient() {}

    public static void accept(Level level, TaunterFrame frame) {
        var mc = Minecraft.getInstance();
        if (level != mc.level || !level.dimension().location().equals(frame.dimension())) return;
        var player = actor(level, frame);
        if (player == null) return;
        refresh(mc, true);
        if (media == null) return;
        var source = SOURCES.get(frame.owner());
        if (source != null && (source.frame.tick() > frame.tick()
                || source.frame.tick() == frame.tick() && (frame.cue() != TaunterFrame.STOP
                || source.frame.cue() == TaunterFrame.STOP))) return;
        if (frame.cue() == TaunterFrame.STOP) {
            if (source != null) {
                source.frame = frame;
                source.updated = tick;
                source.sounding = false;
                if (tick - source.whistle >= MIN_WHISTLE) stopSound(source);
            }
            return;
        }
        if (source == null) {
            if (SOURCES.size() >= SOURCE_LIMIT) return;
            source = new Source();
            SOURCES.put(frame.owner(), source);
        }
        source.frame = frame;
        source.updated = tick;
        if (frame.cue() >= 0) {
            stopSound(source);
            source.whistle = tick;
            source.sounding = true;
            source.sound = new TaunterSound(media.whistles().get(frame.cue()), player.getEyePosition());
            mc.getSoundManager().play(source.sound);
        } else if (!source.sounding) {
            source.whistle = tick; // Tracking began mid-whistle; render the ring, without replaying audio.
            source.sounding = true;
        }
        if (frame.ring() && source.rings.size() < RINGS_PER_SOURCE) source.rings.addLast(new Ring(tick));
    }

    private static Player actor(Level level, TaunterFrame frame) {
        if (level == null || !(level.getEntity(frame.actor()) instanceof Player player)
                || !player.getUUID().equals(frame.owner()) || !player.isAlive() || player.isSpectator()
                || !(player.getMainHandItem().getItem() instanceof TaunterItem)) return null;
        return player;
    }

    static boolean sounding(Player player) {
        var source = SOURCES.get(player.getUUID());
        return source != null && source.sounding && actor(world, source.frame) == player
                && tick - source.updated < 5;
    }

    static int whistleFrame(Player player, int frames) {
        var source = SOURCES.get(player.getUUID());
        if (source == null) return 0;
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        return Math.floorMod((int) ((tick - source.whistle + partial) * 1.5f), frames);
    }

    static void capture(Player player, Vector3f position, Vector3f axis) {
        if (frameCamera != null && SOURCES.containsKey(player.getUUID())) {
            SOCKETS.put(player.getUUID(), new TaunterView.Socket(frameCamera.add(TaunterView.vec(position)),
                    TaunterView.vec(axis).normalize()));
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        tick++;
        if (mc.level == null && world == null) return;
        refresh(mc, false);
        for (var it = SOURCES.values().iterator(); it.hasNext();) {
            var source = it.next();
            var player = actor(world, source.frame);
            if (player == null || tick - source.updated >= MAX_WHISTLE) {
                stopSound(source);
                it.remove();
                continue;
            }
            source.rings.removeIf(ring -> tick - ring.born >= RING_TICKS);
            if (tick - source.updated >= 5) source.sounding = false;
            if (source.sound != null) {
                if (tick - source.whistle >= MAX_WHISTLE || !source.sounding && tick - source.whistle >= MIN_WHISTLE) {
                    stopSound(source);
                } else {
                    source.sound.move(player.getEyePosition());
                }
            }
        }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            SOCKETS.clear();
            frameCamera = world == mc.level && !SOURCES.isEmpty() ? event.getCamera().getPosition() : null;
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        frameCamera = null;
        if (world != mc.level || media == null || TaunterResources.get(false) != media
                || SOURCES.values().stream().allMatch(source -> source.rings.isEmpty())) return;
        var reference = new EffectAssetRef(media.sha1(), TaunterMedia.LEVEL, EffectAssetRef.Bank.FX, TaunterMedia.RING);
        if (gpu == null) gpu = new EffectGpuCatalog(++gpuGeneration,
                List.of(new EffectGpuCatalog.CpuTexture(reference, media.ring())), List.of());
        var type = gpu.type(reference, EffectMaterial.ADDITIVE);
        var buffers = mc.renderBuffers().bufferSource();
        var camera = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (var source : SOURCES.values()) {
            var player = actor(world, source.frame);
            if (player == null || player.distanceToSqr(camera) > 48 * 48 || source.rings.isEmpty()) continue;
            boolean fp = player == mc.player && player == event.getCamera().getEntity()
                    && mc.options.getCameraType().isFirstPerson();
            TaunterView.Socket socket = fp ? firstPerson(mc, event) : SOCKETS.get(player.getUUID());
            if (socket != null && source.sound != null) source.sound.move(socket.origin());
            for (var ring : source.rings) {
                long age = tick - ring.born;
                if (ring.socket == null && age <= 2 && socket != null && socket.axis().lengthSqr() > .99
                        && clear(player, player.getEyePosition(partial), socket.origin())) ring.socket = socket;
                if (ring.socket == null || age >= RING_TICKS) continue;
                drawRing(buffers.getBuffer(type), player, ring.socket, camera, age + partial);
            }
        }
        buffers.endBatch(type);
    }

    private static void drawRing(com.mojang.blaze3d.vertex.VertexConsumer out, Player player,
                                 TaunterView.Socket socket, Vec3 camera, float age) {
        float progression = Math.clamp(age / RING_TICKS, 0, 1);
        Vec3 center = socket.origin().add(socket.axis().scale(age)); // 20 units/s on a 20 Hz clock.
        if (!clear(player, socket.origin(), center)) return;
        var side = socket.axis().cross(Math.abs(socket.axis().y) > .98 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
        var up = side.cross(socket.axis());
        float size = Mth.lerp(progression, .3f, 10f);
        int alpha = Math.round(40 * (1 - progression)); // PS2 0x14 in its 0..128 coverage convention.
        int color = alpha << 24 | 0x50507f;
        center = center.subtract(camera);
        for (int n = 0; n < 4; n++) {
            int u = n == 1 || n == 2 ? 1 : 0;
            int v = n >= 2 ? 1 : 0;
            Vec3 point = center.add(side.scale((2 * u - 1) * size)).add(up.scale((1 - 2 * v) * size));
            out.addVertex((float) point.x, (float) point.y, (float) point.z).setUv(u, v).setColor(color);
        }
    }

    private static boolean clear(Player player, Vec3 from, Vec3 to) {
        var first = BlockPos.containing(from);
        var last = BlockPos.containing(to);
        return world.hasChunksAt(first, last) && world.getWorldBorder().isWithinBounds(last)
                && world.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                .getType() == HitResult.Type.MISS;
    }

    private static TaunterView.Socket firstPerson(Minecraft mc, RenderLevelStageEvent event) {
        var player = mc.player;
        if (mc.options.hideGui || player.isSleeping() || player.isScoping()) return null;
        var use = player.getUseItem();
        if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND
                && (use.is(Items.BOW) || use.is(Items.CROSSBOW))) return null;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!(stack.getItem() instanceof TaunterItem)) return null;
        var camera = event.getCamera();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var projection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(camera, partial, false));
        var poses = new PoseStack();
        renderer.racmc$bobHurt(poses, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(poses, partial);
        poses.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial)
                - Mth.lerp(partial, player.xBobO, player.xBob)) * .1f));
        poses.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial)
                - Mth.lerp(partial, player.yBobO, player.yBob)) * .1f));
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var model = mc.getItemRenderer().getModel(stack, mc.level, player, player.getId() + context.ordinal());
        if (!model.isCustomRenderer()) return null;
        model.getTransforms().getTransform(context).apply(left, poses);
        var sample = TaunterRendering.firstPerson(media, projection, left, player, poses);
        if (sample == null) return null;
        var matrix = poses.last().pose();
        var inverse = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        return TaunterView.lift(projection, inverse, matrix.transformPosition(new Vector3f(sample.horn())),
                matrix.transformDirection(new Vector3f(0, 0, 1)), camera.getPosition(), new Quaternionf(camera.rotation()));
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        world = null;
        media = null;
    }

    private static void refresh(Minecraft mc, boolean demand) {
        var current = mc.level == null ? null : TaunterResources.get(demand);
        if (world != mc.level || media != current) {
            clear();
            world = mc.level;
            media = current;
        }
    }

    private static void stopSound(Source source) {
        if (source.sound == null) return;
        Minecraft.getInstance().getSoundManager().stop(source.sound);
        source.sound.close();
        source.sound = null;
    }

    private static void clear() {
        SOURCES.values().forEach(TaunterClient::stopSound);
        SOURCES.clear();
        SOCKETS.clear();
        frameCamera = null;
        TaunterRendering.clear();
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
    }
}
