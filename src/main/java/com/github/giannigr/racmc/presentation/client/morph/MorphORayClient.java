package com.github.giannigr.racmc.presentation.client.morph;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.morph.MorphORayMedia;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponMedia;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.content.item.Rac1BlasterMovement;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayAction;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayAim;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayChicken;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayItem;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class MorphORayClient {
    private static final int TIMEOUT = 3, MAX_BEAMS = 32, MAX_VOICES = 4;
    // Crossings 8/16, 34/16, 64/16 at ten keys per second, rounded up to 20 Hz.
    private static final int[] DRAW_CUE_TICKS = {1, 5, 8};
    private static final Map<UUID, Beam> BEAMS = new LinkedHashMap<>();
    private static final Map<UUID, MorphORayView.Emitter> EMITTERS = new HashMap<>();
    private static final ArrayList<Cue> CUES = new ArrayList<>();
    private static final ArrayList<Burst> BURSTS = new ArrayList<>();
    private static Level world;
    private static MorphORayMedia media;
    private static Vec3 frameCamera;
    private static long tick;
    private static Player drawOwner;
    private static boolean held;
    private static long drawStarted = Long.MIN_VALUE;
    private static int nextDraw;

    private static final class Beam {
        MorphORayAction sample;
        long updated;
        long started;
        long attempt = Long.MIN_VALUE / 2;
        MorphORaySound voice;
    }

    private record Cue(Vec3 at, long created, MorphORaySound sound, boolean flash) {}
    private record Burst(Vec3 at, long created) {}

    private MorphORayClient() {}

    public static void registerItemExtensions(RegisterClientExtensionsEvent event) {
        MorphORayItemRenderer.register(event);
    }

    public static void registerEntityRenderer(EntityRenderersEvent.RegisterRenderers event) {
        var type = MorphORayChicken.registeredType();
        if (type != null) event.registerEntityRenderer(type, MorphORayChickenRenderer::new);
    }

    public static void accept(Level level, MorphORayAction sample) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != level || !level.dimension().location().equals(sample.dimension())) return;
        refresh(mc, true);
        if (sample.kind() == MorphORayAction.Kind.CHICKEN_BURST) {
            // The actor is the chicken, independent of the converter's held item or current beam pull.
            if (sample.gold() && mc.player != null && sample.end().distanceToSqr(mc.player.position()) <= 48 * 48
                    && BURSTS.size() < 12) {
                BURSTS.add(new Burst(sample.end(), tick));
                Rac1GoldWeaponMedia.play(Rac1GoldWeapon.MORPH_O_RAY, sample.actor(), sample.end());
            }
            return;
        }
        Beam old = BEAMS.get(sample.owner());
        if (old != null && sample.pull() < old.sample.pull()) return;
        if (sample.kind() == MorphORayAction.Kind.STOP) {
            if (old != null) {
                stop(old);
                BEAMS.remove(sample.owner());
            }
            return;
        }
        if (actor(sample) == null) return;
        if (sample.kind() == MorphORayAction.Kind.CONVERTED) {
            if (media != null) emit(media.conversion(), sample.end(), true);
            return;
        }
        if (old == null && BEAMS.size() >= MAX_BEAMS) return;
        if (old == null || old.sample.pull() != sample.pull()) {
            if (old != null) stop(old);
            old = new Beam();
            old.started = tick;
            BEAMS.put(sample.owner(), old);
        }
        old.updated = tick;
        old.sample = sample;
    }

    private static Player actor(MorphORayAction sample) {
        if (world == null || !(world.getEntity(sample.actor()) instanceof Player player)
                || !player.getUUID().equals(sample.owner()) || !player.isAlive() || player.isSpectator()
                || !(player.getMainHandItem().getItem() instanceof MorphORayItem)) return null;
        return player;
    }

    static boolean beaming(Player player) {
        var beam = BEAMS.get(player.getUUID());
        return beam != null && tick - beam.updated < TIMEOUT && actor(beam.sample) == player;
    }

    static void capture(Player player, Matrix4fc model, Vector3f emitter) {
        if (frameCamera == null || !beaming(player)) return;
        Vec3 position = frameCamera.add(MorphORayView.vec(model.transformPosition(new Vector3f(emitter))));
        Vec3 direction = MorphORayView.vec(model.transformDirection(new Vector3f(0, 0, 1)));
        EMITTERS.put(player.getUUID(), new MorphORayView.Emitter(position, direction));
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        tick++;
        var mc = Minecraft.getInstance();
        boolean holding = mc.player != null && mc.player.getMainHandItem().getItem() instanceof MorphORayItem;
        refresh(mc, !BEAMS.isEmpty() || !BURSTS.isEmpty() || holding);
        BURSTS.removeIf(burst -> tick - burst.created() >= 10);
        if (drawOwner != mc.player) {
            drawOwner = mc.player;
            held = holding;
            drawStarted = Long.MIN_VALUE;
        } else if (holding != held) {
            held = holding;
            drawStarted = holding ? tick : Long.MIN_VALUE;
            nextDraw = 0;
        }
        if (drawStarted != Long.MIN_VALUE && nextDraw < DRAW_CUE_TICKS.length
                && tick - drawStarted >= DRAW_CUE_TICKS[nextDraw]) {
            int slot = nextDraw++;
            if (media != null) emit(media.draw().get(slot), mc.player.getEyePosition(), false);
        }
        var manager = mc.getSoundManager();
        CUES.removeIf(cue -> {
            if (tick - cue.created() < 5 || manager.isActive(cue.sound()) && tick - cue.created() < 40) return false;
            manager.stop(cue.sound());
            cue.sound().close();
            return true;
        });
        int voices = (int) BEAMS.values().stream().filter(beam -> beam.voice != null).count();
        for (Iterator<Beam> iterator = BEAMS.values().iterator(); iterator.hasNext();) {
            Beam beam = iterator.next();
            if (tick - beam.updated >= TIMEOUT || actor(beam.sample) == null) {
                if (beam.voice != null) voices--;
                stop(beam);
                iterator.remove();
                continue;
            }
            if (beam.voice != null && !manager.isActive(beam.voice) && tick - beam.attempt >= 5) {
                stop(beam);
                voices--;
            }
            if (media != null && beam.voice == null && voices < MAX_VOICES && tick - beam.attempt >= 12) {
                beam.voice = new MorphORaySound(media.loop(), beam.sample.start());
                beam.attempt = tick;
                manager.play(beam.voice);
                voices++;
            }
            if (beam.voice != null) beam.voice.move(beam.sample.start());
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
        if (media == null || world != mc.level || MorphORayResources.get(false) != media) return;
        Vec3 camera = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Beam beam : BEAMS.values()) {
            var sample = beam.sample;
            var player = actor(sample);
            if (player == null || sample.start().distanceToSqr(camera) > 48 * 48
                    || sample.start().distanceToSqr(sample.end()) < .0001
                    || !MorphORayAim.clear(player, sample.start(), sample.end())) continue;
            boolean local = player == mc.player && player == event.getCamera().getEntity()
                    && mc.options.getCameraType().isFirstPerson();
            var emitter = local ? firstPerson(mc, event, sample.start()) : EMITTERS.get(sample.owner());
            var points = MorphORayView.chain(sample.start(), sample.end(), emitter, player.getEyePosition(partial),
                    camera, (a, b) -> MorphORayAim.clear(player, a, b));
            MorphORayEffects.beam(event, media, points, tick - beam.started + partial, sample.charge(),
                    local && emitter != null && points[0].equals(emitter.position()), sample.gold());
        }
        for (Cue cue : CUES) {
            float age = tick - cue.created() + partial;
            if (cue.flash() && age <= 5 && cue.at().distanceToSqr(camera) <= 48 * 48) {
                MorphORayEffects.flash(event, media, cue.at(), age, false);
            }
        }
        for (Burst burst : BURSTS) {
            float age = tick - burst.created() + partial;
            if (age < 10 && burst.at().distanceToSqr(camera) <= 48 * 48)
                MorphORayEffects.flash(event, media, burst.at(), age, true);
        }
        EMITTERS.clear();
    }

    @SubscribeEvent public static void meter(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.screen != null || mc.options.hideGui || !player.isUsingItem()
                || player.getUsedItemHand() != InteractionHand.MAIN_HAND || !beaming(player)) return;
        int charge = BEAMS.get(player.getUUID()).sample.charge();
        if (charge == 0) return;
        var graphics = event.getGuiGraphics();
        int x = graphics.guiWidth() / 2 - 12;
        int y = graphics.guiHeight() / 2 + 9;
        graphics.fill(x - 1, y - 1, x + 25, y + 3, 0xbc28152d);
        graphics.fill(x, y, x + (24 * charge + 99) / 100, y + 2, 0xffff92f0);
    }

    private static MorphORayView.Emitter firstPerson(Minecraft mc, RenderLevelStageEvent event, Vec3 start) {
        var player = mc.player;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (mc.options.hideGui || player.isSleeping() || player.isScoping() || !renderer.racmc$rendersHand()) return null;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!(stack.getItem() instanceof MorphORayItem)) return null;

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
        if (!MorphORayItemRenderer.firstPerson(media, handProjection, left, pose)) return null;

        var tip = MorphORayItemRenderer.drawSample(media).emitter();
        var emitter = pose.last().pose().transformPosition(new Vector3f(tip));
        var ahead = pose.last().pose().transformPosition(new Vector3f(tip).add(0, 0, .18f));
        var inverse = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        var forward = MorphORayView.vec(camera.rotation().transform(new Vector3f(0, 0, -1)));
        return MorphORayView.liftEmitter(handProjection, inverse, emitter, ahead, camera.getPosition(), forward, start);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        BEAMS.values().forEach(MorphORayClient::stop);
        BEAMS.clear();
        clearMedia();
        world = null;
        media = null;
        drawOwner = null;
        drawStarted = Long.MIN_VALUE;
    }

    private static void refresh(Minecraft mc, boolean needed) {
        if (world != mc.level) {
            BEAMS.values().forEach(MorphORayClient::stop);
            BEAMS.clear();
            BURSTS.clear();
            clearMedia();
            world = mc.level;
            drawOwner = null;
        }
        var current = world == null ? null : MorphORayResources.get(needed);
        if (current != media) {
            BEAMS.values().forEach(MorphORayClient::stop);
            clearMedia();
            media = current;
        }
    }

    private static void stop(Beam beam) {
        if (beam.voice == null) return;
        Minecraft.getInstance().getSoundManager().stop(beam.voice);
        beam.voice.close();
        beam.voice = null;
    }

    static float drawAge() {
        return drawStarted == Long.MIN_VALUE ? Float.POSITIVE_INFINITY
                : (tick - drawStarted + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false)) / 20f;
    }

    private static void emit(Rac1AudioCatalog.Clip clip, Vec3 point, boolean flash) {
        if (CUES.size() >= 12) return;
        var cue = new MorphORaySound(clip, point);
        CUES.add(new Cue(point, tick, cue, flash));
        Minecraft.getInstance().getSoundManager().play(cue);
    }

    @SubscribeEvent public static void movement(MovementInputUpdateEvent event) {
        var player = Minecraft.getInstance().player;
        if (player == null || player != event.getEntity() || !player.isUsingItem() || player.isPassenger()
                || player.getUsedItemHand() != InteractionHand.MAIN_HAND
                || !(player.getUseItem().getItem() instanceof MorphORayItem)) return;
        var input = event.getInput();
        input.leftImpulse = Rac1BlasterMovement.compensate(input.leftImpulse);
        input.forwardImpulse = Rac1BlasterMovement.compensate(input.forwardImpulse);
    }

    private static void clearMedia() {
        var manager = Minecraft.getInstance().getSoundManager();
        for (Cue cue : CUES) {
            manager.stop(cue.sound());
            cue.sound().close();
        }
        CUES.clear();
        EMITTERS.clear();
        frameCamera = null;
        MorphORayItemRenderer.clear();
        MorphORayChickenRenderer.clear();
        MorphORayEffects.clear();
    }
}
