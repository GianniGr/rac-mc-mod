package com.github.giannigr.racmc.presentation.client.tesla;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.tesla.TeslaClawArt;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.content.item.TeslaClawItem;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import com.github.giannigr.racmc.gameplay.weapons.tesla.TeslaClawNetwork.Frame;
import com.github.giannigr.racmc.gameplay.weapons.tesla.TeslaClawNetwork.Kind;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Current visual state only; an expired snapshot cannot keep audio or lighting alive. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class TeslaClawClient {
    private static final int TIMEOUT_TICKS = 3;
    private static final int BEAM_LIMIT = 48;
    private static final int LOOP_LIMIT = 8;
    private static final Map<UUID, Beam> BEAMS = new LinkedHashMap<>();
    private static final Map<UUID, Vec3> EMITTERS = new HashMap<>();
    private static Vec3 frameCamera;
    private static final ArrayList<OneShot> CUES = new ArrayList<>();
    private static Level world;
    private static TeslaClawArt.Media media;
    private static long tick;
    private static long drawStarted = Long.MIN_VALUE;

    private record OneShot(TeslaClawSound sound, long started) {}

    private static final class Beam {
        Frame frame;
        long updated;
        long started;
        long loopAttempt = -20;
        TeslaClawSound loop;
    }

    private TeslaClawClient() {}

    public static void accept(Level level, Frame frame) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != level || !level.dimension().location().equals(frame.dimension())) return;
        refresh(mc);
        if (frame.kind() == Kind.STOP) {
            stop(BEAMS.remove(frame.owner()));
            return;
        }
        Player player = actor(frame);
        if (player == null) return;
        if (frame.kind().active()) {
            if (!BEAMS.containsKey(frame.owner()) && BEAMS.size() >= BEAM_LIMIT) return;
            var beam = BEAMS.computeIfAbsent(frame.owner(), id -> {
                var state = new Beam();
                state.started = tick;
                return state;
            });
            beam.updated = tick;
            beam.frame = frame;
            if (frame.kind() == Kind.LOCK) playCue(1, frame.start());
            return;
        }
        if (player != mc.player) return;
        if (frame.kind() == Kind.DRAW_START) {
            drawStarted = tick;
            return;
        }
        int slot = switch (frame.kind()) {
            case DRY -> 0;
            case DRAW_FIRST_SOUND -> 2;
            case DRAW_FINISH -> 3;
            default -> throw new IllegalStateException("Unexpected Tesla cue");
        };
        playCue(slot, player.getEyePosition());
    }

    static float drawAge() {
        return drawStarted == Long.MIN_VALUE ? Float.POSITIVE_INFINITY
                : (tick - drawStarted + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false)) / 20f;
    }

    private static Player actor(Frame frame) {
        if (world == null || !(world.getEntity(frame.entityId()) instanceof Player player)
                || !player.getUUID().equals(frame.owner()) || !player.isAlive() || player.isSpectator()
                || !(player.getMainHandItem().getItem() instanceof TeslaClawItem)) return null;
        return player;
    }

    static boolean beaming(Player player) {
        var beam = BEAMS.get(player.getUUID());
        return beam != null && tick - beam.updated < TIMEOUT_TICKS && actor(beam.frame) == player;
    }

    static void captureEmitter(Player player, Vector3f emitter) {
        if (frameCamera != null && beaming(player))
            EMITTERS.put(player.getUUID(), frameCamera.add(TeslaClawView.vec(emitter)));
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        tick++;
        if (mc.level == null && world == null) return;
        refresh(mc);
        var soundManager = mc.getSoundManager();
        CUES.removeIf(cue -> {
            if (tick - cue.started() < 5 || soundManager.isActive(cue.sound())) return false;
            cue.sound().close();
            return true;
        });
        int voices = (int) BEAMS.values().stream().filter(beam -> beam.loop != null).count();
        for (Iterator<Beam> iterator = BEAMS.values().iterator(); iterator.hasNext();) {
            Beam beam = iterator.next();
            if (tick - beam.updated >= TIMEOUT_TICKS || actor(beam.frame) == null) {
                if (beam.loop != null) voices--;
                stop(beam);
                iterator.remove();
                continue;
            }
            if (beam.loop != null && tick - beam.loopAttempt >= 5 && !soundManager.isActive(beam.loop)) {
                stop(beam);
                voices--;
            }
            if (media != null && beam.loop == null && voices < LOOP_LIMIT && tick - beam.loopAttempt >= 12) {
                beam.loop = new TeslaClawSound(media.sounds().get(4), beam.frame.start());
                beam.loopAttempt = tick;
                soundManager.play(beam.loop);
                voices++;
            }
            if (beam.loop != null) beam.loop.move(beam.frame.start());
        }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            EMITTERS.clear();
            frameCamera = world == mc.level && !BEAMS.isEmpty() ? event.getCamera().getPosition() : null;
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        frameCamera = null;
        if (world != mc.level || media == null || TeslaClawResources.get() != media) return;
        for (Beam beam : BEAMS.values()) {
            Player player = actor(beam.frame);
            if (player == null) continue;
            Frame frame = beam.frame;
            Vec3 eye = event.getCamera().getPosition();
            if (frame.start().distanceToSqr(eye) > 64 * 64) continue;
            boolean localHand = player == mc.player && player == event.getCamera().getEntity()
                    && mc.options.getCameraType().isFirstPerson();
            Vec3 emitter = localHand ? firstPersonEmitter(mc, event, frame.start()) : EMITTERS.get(frame.owner());
            float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            var join = TeslaClawBeamJoin.choose(frame.start(), frame.end(), emitter, eye, player.getEyePosition(partial),
                    (from, to) -> clearJoin(player, from, to));
            TeslaClawRendering.drawBeam(event, media, frame, tick - beam.started, join, localHand);
            var chained = frame.chainedEnd();
            if (frame.gold() && chained != null && clearJoin(player, frame.end(), chained)) {
                TeslaClawRendering.drawChain(event, media, frame.end(), chained, tick - beam.started);
            }
        }
        EMITTERS.clear();
    }

    private static boolean clearJoin(Player player, Vec3 from, Vec3 to) {
        var a = BlockPos.containing(from);
        var b = BlockPos.containing(to);
        if (!world.hasChunksAt(a, b) || !world.getWorldBorder().isWithinBounds(a)
                || !world.getWorldBorder().isWithinBounds(b)
                || world.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) return false;
        var carriers = world.getEntitiesOfClass(FallingBlockEntity.class, new AABB(from, to).inflate(.01),
                falling -> RangedCrateHits.eligible(falling.getBlockState()));
        for (var carrier : carriers) {
            var bounds = carrier.getBoundingBox();
            if (bounds.contains(from) || bounds.contains(to) || bounds.clip(from, to).isPresent()) return false;
        }
        return true;
    }

    private static Vec3 firstPersonEmitter(Minecraft mc, RenderLevelStageEvent event, Vec3 start) {
        var player = mc.player;
        if (mc.options.hideGui || player.isSleeping() || player.isScoping()) return null;
        var use = player.getUseItem();
        if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND
                && (use.is(Items.BOW) || use.is(Items.CROSSBOW))) return null;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!(stack.getItem() instanceof TeslaClawItem)) return null;

        // The native hand camera cancels its base view rotation. Rebuild only bob, look lag
        // and the same item-model transform/pose the held renderer applies.
        var camera = event.getCamera();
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
        var sample = TeslaClawRendering.firstPerson(media, handProjection, left, player, pose);
        if (sample == null) return null;
        var emitter = pose.last().pose().transformPosition(new Vector3f(sample.emitter()));
        var inverseWorldClip = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        var forward = TeslaClawView.vec(camera.rotation().transform(new Vector3f(0, 0, -1)));
        return TeslaClawView.lift(handProjection, inverseWorldClip, emitter, camera.getPosition(), forward, start);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        world = null;
        media = null;
        TeslaClawResources.invalidate();
    }

    private static void refresh(Minecraft mc) {
        if (world != mc.level) {
            clear();
            world = mc.level;
        }
        var current = world == null ? null : TeslaClawResources.get();
        if (current != media) {
            // Fresh active snapshots may start again after a media change; old one-shots are never replayed.
            BEAMS.values().forEach(TeslaClawClient::stop);
            closeCues();
            TeslaClawRendering.clearTextures();
            media = current;
        }
    }

    private static void playCue(int slot, Vec3 position) {
        if (media == null || CUES.size() >= 12) return;
        var sound = new TeslaClawSound(media.sounds().get(slot), position);
        CUES.add(new OneShot(sound, tick));
        Minecraft.getInstance().getSoundManager().play(sound);
    }

    private static void stop(Beam beam) {
        if (beam == null || beam.loop == null) return;
        Minecraft.getInstance().getSoundManager().stop(beam.loop);
        beam.loop.close();
        beam.loop = null;
    }

    private static void closeCues() {
        var manager = Minecraft.getInstance().getSoundManager();
        for (OneShot cue : CUES) {
            manager.stop(cue.sound());
            cue.sound().close();
        }
        CUES.clear();
    }

    private static void clear() {
        BEAMS.values().forEach(TeslaClawClient::stop);
        BEAMS.clear();
        EMITTERS.clear();
        frameCamera = null;
        closeCues();
        drawStarted = Long.MIN_VALUE;
        TeslaClawRendering.clearTextures();
    }
}
