package com.github.giannigr.racmc.presentation.client.mine;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.mine.MineGloveArt;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponMedia;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveAction;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveCast;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveItem;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveMine;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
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
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Client state owns only view transitions and bounded audio/FX, never a mine action. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class MineGloveClient {
    private static final int CAST_LIMIT = 48;
    private static final int SOUND_LIMIT = 32;
    private static final int LOOP_LIMIT = 8;
    private static final int RECOVERY_TICKS = 6;

    private record Release(UUID thrower, Vec3 origin, long at, boolean palmOrigin) {}
    private static final Map<UUID, Release> FLIGHTS = new HashMap<>();
    private static final Map<UUID, Long> RELEASED = new HashMap<>();
    private static final Set<UUID> LOADED = new HashSet<>();
    private static final Map<UUID, MineGloveSound> LOOPS = new HashMap<>();
    private static final Map<MineGloveSound, Long> ONESHOTS = new HashMap<>();
    private static final Map<UUID, Vec3> PALMS = new HashMap<>();
    private static Vec3 camera;
    private static Vec3 fpEmitter;
    private static ClientLevel world;
    private static MineGloveArt.Media media;
    private static long tick;

    private MineGloveClient() {}

    public static void install() { MineGloveAction.installClient(MineGloveClient::accept); }

    private static void accept(Level level, MineGloveAction action) {
        var mc = Minecraft.getInstance();
        if (level != mc.level || mc.level == null) return;
        refresh(mc, action.kind() != MineGloveAction.Kind.READY && action.kind() != MineGloveAction.Kind.EMPTY);
        UUID actor = action.actor();
        switch (action.kind()) {
            case READY -> {
                if (LOADED.size() < 128) LOADED.add(actor);
            }
            case EMPTY -> LOADED.remove(actor);
            case RELEASE -> {
                LOADED.remove(actor);
                if (FLIGHTS.size() < CAST_LIMIT) {
                    if (FLIGHTS.putIfAbsent(action.projectile(),
                            new Release(actor, action.point(), tick, action.palmOrigin())) != null) return;
                    RELEASED.put(actor, tick);
                }
                if (media != null) play(media.throwVoice(), action.point());
            }
            case DRY -> {
                if (media != null) play(media.dry(), action.point());
            }
            case PICKUP -> {
                if (media != null) play(media.pickup(), action.point());
            }
            case SEEK -> {
                if (media != null) play(media.seek(), action.point());
            }
            case WATER_ENTRY, WATER_BURST, BLAST, AIR_BLAST, RETIRE -> {
                if (media == null) return;
                MineGloveFx.accept(action, tick, media);
                if (action.kind() != MineGloveAction.Kind.WATER_ENTRY && action.kind() != MineGloveAction.Kind.RETIRE) {
                    var gold = action.gold() && action.kind() == MineGloveAction.Kind.BLAST
                            ? Rac1GoldWeaponMedia.sound(Rac1GoldWeapon.MINE_GLOVE) : null;
                    if (gold == null) play(media.detonate(), action.point());
                    else play(gold.clip(), action.point(), gold.pitchBendPercent());
                }
            }
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        tick++;
        if (mc.level == null && world == null) return;
        refresh(mc, mc.player != null && mc.player.getMainHandItem().getItem() instanceof MineGloveItem);
        if (world == null) return;
        RELEASED.values().removeIf(at -> tick - at >= RECOVERY_TICKS);
        FLIGHTS.values().removeIf(flight -> tick - flight.at() >= RECOVERY_TICKS);
        LOADED.removeIf(id -> world.getPlayerByUUID(id) == null);
        MineGloveFx.tick(tick);
        var manager = mc.getSoundManager();
        ONESHOTS.entrySet().removeIf(entry -> {
            if (tick - entry.getValue() < 5 || manager.isActive(entry.getKey())) return false;
            entry.getKey().stopVoice();
            return true;
        });
        if (media == null || mc.player == null) return;
        var seeking = new HashSet<UUID>();
        for (var entity : world.entitiesForRendering()) {
            if (!(entity instanceof MineGloveMine mine) || mine.phase() != MineGloveMine.Phase.SEEKING
                    || mine.distanceToSqr(mc.player) > 32 * 32) continue;
            var id = mine.getUUID();
            seeking.add(id);
            var voice = LOOPS.get(id);
            if (voice == null && LOOPS.size() < LOOP_LIMIT) {
                voice = new MineGloveSound(media.seekLoop(), mine.position());
                LOOPS.put(id, voice);
                manager.play(voice);
            }
            if (voice != null) voice.move(mine.position());
        }
        LOOPS.entrySet().removeIf(entry -> {
            if (seeking.contains(entry.getKey())) return false;
            stop(entry.getValue());
            return true;
        });
    }

    private static void refresh(Minecraft mc, boolean request) {
        var next = mc.level == null ? null : MineGloveMedia.get(request);
        if (world != mc.level || media != next) {
            LOOPS.values().forEach(MineGloveClient::stop);
            ONESHOTS.keySet().forEach(MineGloveClient::stop);
            LOOPS.clear();
            ONESHOTS.clear();
            MineGloveFx.clear();
            if (world != mc.level) {
                LOADED.clear();
                FLIGHTS.clear();
                RELEASED.clear();
            }
            if (media != next) {
                MineGloveItemDrawing.invalidate();
                MineGloveMineRenderer.invalidate();
                MineGloveFx.invalidate();
            }
            world = mc.level;
            media = next;
        }
    }

    private static void play(Rac1AudioCatalog.Clip clip, Vec3 point) {
        play(clip, point, 0);
    }

    private static void play(Rac1AudioCatalog.Clip clip, Vec3 point, int pitchBendPercent) {
        if (ONESHOTS.size() >= SOUND_LIMIT) return;
        var voice = new MineGloveSound(clip, point, pitchBendPercent);
        ONESHOTS.put(voice, tick);
        Minecraft.getInstance().getSoundManager().play(voice);
    }

    private static void stop(MineGloveSound sound) {
        Minecraft.getInstance().getSoundManager().stop(sound);
        sound.stopVoice();
    }

    public static float recovery(Player player, float partial) {
        var at = RELEASED.get(player.getUUID());
        return at == null ? 0 : Math.clamp((tick - at + partial + .001f) / RECOVERY_TICKS, 0, 1);
    }

    public static float windup(Player player, float partial) {
        if (!player.isUsingItem() || player.getUsedItemHand() != InteractionHand.MAIN_HAND
                || !(player.getUseItem().getItem() instanceof MineGloveItem)) return 0;
        int elapsed = player.getTicksUsingItem();
        return elapsed >= MineGloveItem.WINDUP_TICKS ? 0
                : Math.clamp((elapsed + partial) / (MineGloveItem.WINDUP_TICKS - 1), 0, 1);
    }

    static boolean loaded(Player player) { return LOADED.contains(player.getUUID()); }

    static void palm(Player player, Vector3f emitter) {
        if (camera != null) PALMS.put(player.getUUID(), camera.add(emitter.x, emitter.y, emitter.z));
    }

    static Vec3 launchOffset(MineGloveMine mine, float partial) {
        var flight = FLIGHTS.get(mine.getUUID());
        if (flight == null || !flight.palmOrigin() || mine.phase() != MineGloveMine.Phase.FLIGHT
                || world == null) return Vec3.ZERO;
        var shooter = world.getPlayerByUUID(flight.thrower());
        if (shooter == null || !(shooter.getMainHandItem().getItem() instanceof MineGloveItem)) return Vec3.ZERO;
        var mc = Minecraft.getInstance();
        boolean localHand = shooter == mc.player && mc.options.getCameraType().isFirstPerson();
        var visible = localHand ? fpEmitter : PALMS.get(shooter.getUUID());
        return MineGloveView.join(flight.origin().add(0, .23, 0), visible, mine.getPosition(partial),
                shooter.getEyePosition(partial), tick - flight.at() + partial,
                (from, to) -> MineGloveCast.clear(shooter, from, to));
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            PALMS.clear();
            camera = event.getCamera().getPosition();
            fpEmitter = null;
            if (media != null && world == mc.level && mc.player != null && mc.options.getCameraType().isFirstPerson()) {
                for (var flight : FLIGHTS.values()) {
                    if (flight.palmOrigin() && flight.thrower().equals(mc.player.getUUID()))
                        fpEmitter = handEmitter(mc, event, flight.origin());
                }
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            if (media != null && world == mc.level) MineGloveFx.draw(event, media, tick);
            camera = null;
        }
    }

    private static Vec3 handEmitter(Minecraft mc, RenderLevelStageEvent event, Vec3 start) {
        var player = mc.player;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand() || mc.options.hideGui || player.isSleeping() || player.isScoping()
                || player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND) return null;
        var hands = (BlasterHandRendererAccess) renderer.racmc$handRenderer();
        var stack = hands.racmc$renderedMainHand();
        if (!(stack.getItem() instanceof MineGloveItem)) return null;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var camera = event.getCamera();
        var handProjection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(camera, partial, false));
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
        var sample = MineGloveItemDrawing.sample(media);
        float equip = 1 - Mth.lerp(partial, hands.racmc$previousMainHandHeight(), hands.racmc$mainHandHeight());
        var fitted = MineGloveItemDrawing.firstPerson(media, handProjection, player, left, equip, partial);
        if (fitted == null) return null;
        poses.mulPose(fitted);
        var point = poses.last().pose().transformPosition(new Vector3f(sample.grip().origin()));
        var inverseWorld = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        var forward = camera.rotation().transform(new Vector3f(0, 0, -1));
        return MineGloveView.lift(handProjection, inverseWorld, point, camera.getPosition(),
                new Vec3(forward.x, forward.y, forward.z), start.add(0, .23, 0));
    }
}
