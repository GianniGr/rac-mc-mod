package com.github.giannigr.racmc.presentation.client.doom;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.doom.DoomMedia;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponMedia;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomCanister;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomCue;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomRules;
import com.github.giannigr.racmc.gameplay.weapons.doom.GloveOfDoomItem;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Bounded client state. Audio, fitted launch and reticle are derived presentation only. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class DoomClient {
    private record Held(int entityId, boolean ready, long released) {}
    private record Hand(ClientLevel world, long tick, float x, float y) {}
    private record Transient(DoomCue cue, long tick) {}
    private record Voice(DoomSound sound, long tick) {}

    private static final Map<UUID, Held> HELD = new LinkedHashMap<>();
    private static final ArrayDeque<Transient> CUES = new ArrayDeque<>();
    private static final ArrayDeque<Voice> VOICES = new ArrayDeque<>();
    private static ClientLevel world;
    private static DoomMedia media;
    private static Hand hand;
    private static Matrix4f worldProjection;

    private DoomClient() {}

    public static void accept(Level level, DoomCue cue) {
        var client = Minecraft.getInstance();
        if (client.level == null || client.level != level || client.player == null
                || !level.dimension().location().equals(cue.dimension())) return;
        context(client);
        long now = level.getGameTime();
        if (cue.kind() == DoomCue.Kind.READY || cue.kind() == DoomCue.Kind.EMPTY || cue.kind() == DoomCue.Kind.RELEASE) {
            var old = HELD.get(cue.owner());
            boolean ready = switch (cue.kind()) {
                case READY -> true;
                case RELEASE -> old != null && old.entityId == cue.ownerId() && old.ready;
                default -> false;
            };
            if (HELD.size() >= 512 && old == null) HELD.remove(HELD.keySet().iterator().next());
            HELD.put(cue.owner(), new Held(cue.ownerId(), ready, cue.kind() == DoomCue.Kind.RELEASE ? now
                    : old != null && old.entityId == cue.ownerId() ? old.released : Long.MIN_VALUE));
            if (cue.kind() != DoomCue.Kind.RELEASE) return;
        }
        if (cue.position().distanceToSqr(client.player.position()) > 52 * 52) return;
        if (CUES.size() == 32) CUES.removeFirst();
        CUES.addLast(new Transient(cue, now));
    }

    private static Held held(Player player) {
        if (player.level() != world) return null;
        var state = HELD.get(player.getUUID());
        return state != null && state.entityId == player.getId() ? state : null;
    }

    private static float releaseAge(Player player, float partial) {
        var held = held(player);
        return held == null || held.released == Long.MIN_VALUE ? -1
                : Math.max(0, player.level().getGameTime() - held.released + partial);
    }

    private static float windup(Player player, float partial) {
        return player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                && player.getUseItem().getItem() instanceof GloveOfDoomItem
                ? player.getTicksUsingItem() + partial : -1;
    }

    public static DoomGloveView.Motion motion(Player player, float partial) {
        return DoomGloveView.motion(windup(player, partial), releaseAge(player, partial));
    }

    static boolean showsCanister(Player player, float partial) {
        if (!(player.getMainHandItem().getItem() instanceof GloveOfDoomItem glove) || !player.isAlive()) return false;
        float age = releaseAge(player, partial);
        if (age >= 0 && age < DoomRules.COOLDOWN) return false;
        var state = held(player);
        return player == Minecraft.getInstance().player ? glove.loaded(player) : state != null && state.ready;
    }

    static void captureHand(Player player, Matrix4fc cameraPose, Matrix4fc projection) {
        if (world == null || player.level() != world) return;
        var clip = new Matrix4f(projection).mul(cameraPose).transform(new Vector4f(0, 0, 0, 1));
        if (clip.w <= .05f || Math.abs(clip.x / clip.w) > .98f || Math.abs(clip.y / clip.w) > .98f) return;
        hand = new Hand(world, world.getGameTime(), clip.x / clip.w, clip.y / clip.w);
    }

    static Vec3 flightOffset(DoomCanister canister, float partial) {
        var mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.getMainCamera();
        if (mc.player == null || camera.getEntity() != mc.player || !mc.options.getCameraType().isFirstPerson()
                || canister.casterId() != mc.player.getId() || worldProjection == null || hand == null
                || hand.world != canister.level() || world.getGameTime() - hand.tick > 4
                || canister.phase() != DoomCanister.Phase.FLIGHT) return Vec3.ZERO;
        float age = Math.max(0, canister.phaseAge() + partial);
        if (age > 2.5f) return Vec3.ZERO;
        var nativePoint = canister.getPosition(partial);
        var eye = camera.getPosition();
        var front = DoomGloveView.vector(camera.rotation().transform(new Vector3f(0, 0, -1)));
        double depth = nativePoint.subtract(eye).dot(front);
        if (depth < .26 || depth > 3) return Vec3.ZERO;
        var point = new Vector3f((float) ((hand.x + worldProjection.m20()) * depth / worldProjection.m00()),
                (float) ((hand.y + worldProjection.m21()) * depth / worldProjection.m11()), (float) -depth);
        var fitted = eye.add(DoomGloveView.vector(camera.rotation().transform(point)));
        var offset = fitted.subtract(nativePoint);
        if (offset.lengthSqr() > 1 || !clear(canister, eye, fitted) || !clear(canister, fitted, nativePoint))
            return Vec3.ZERO;
        return offset.scale(1 - DoomGloveView.ease(age / 2.5f));
    }

    private static boolean clear(DoomCanister source, Vec3 from, Vec3 to) {
        return TriangleRays.clip(source.level(), new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source))
                .getType() == HitResult.Type.MISS;
    }

    private static void context(Minecraft client) {
        if (world == client.level) return;
        world = client.level;
        HELD.clear();
        CUES.clear();
        hand = null;
        worldProjection = null;
        closeVoices(client);
        DoomVisuals.clearEffects();
    }

    private static void closeVoices(Minecraft client) {
        for (var voice : VOICES) {
            client.getSoundManager().stop(voice.sound);
            voice.sound.close();
        }
        VOICES.clear();
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        context(client);
        if (world == null) return;
        if (!CUES.isEmpty() || media != null || client.player != null
                && client.player.getMainHandItem().getItem() instanceof GloveOfDoomItem) {
            var selected = DoomResources.get();
            if (media != selected) {
                DoomVisuals.invalidate();
                DoomItemDrawing.invalidate();
                DoomEntityDrawing.invalidate();
                closeVoices(client);
                media = selected;
            }
        }
        long now = world.getGameTime();
        CUES.removeIf(cue -> now - cue.tick > 5);
        if (media != null) {
            Transient next;
            while ((next = CUES.pollFirst()) != null) present(client, next.cue, now);
        }
        while (!VOICES.isEmpty() && now - VOICES.getFirst().tick > 100) VOICES.removeFirst().sound.close();
        if (now % 40 == 0) HELD.entrySet().removeIf(entry ->
                !(world.getEntity(entry.getValue().entityId) instanceof Player player)
                        || !player.getUUID().equals(entry.getKey()));
    }

    private static void present(Minecraft client, DoomCue cue, long now) {
        if (cue.kind() == DoomCue.Kind.POP || cue.kind() == DoomCue.Kind.BLAST)
            DoomVisuals.burst(media, cue, now, client.gameRenderer.getMainCamera().getPosition());
        var gold = cue.kind() == DoomCue.Kind.BLAST && cue.gold()
                ? Rac1GoldWeaponMedia.sound(Rac1GoldWeapon.GLOVE_OF_DOOM) : null;
        var clip = switch (cue.kind()) {
            case DRY -> media.dry();
            case RELEASE -> media.release();
            case BLAST -> gold == null ? media.blast() : gold.clip();
            default -> null;
        };
        if (clip == null) return;
        if (VOICES.size() == 24) {
            var oldest = VOICES.removeFirst();
            client.getSoundManager().stop(oldest.sound);
            oldest.sound.close();
        }
        var voice = new DoomSound(clip, cue.position(), gold == null ? 0 : gold.pitchBendPercent());
        client.getSoundManager().play(voice);
        VOICES.addLast(new Voice(voice, now));
    }

    @SubscribeEvent public static void worldRender(RenderLevelStageEvent event) {
        if (world == null) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY)
            worldProjection = new Matrix4f(event.getProjectionMatrix());
        else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES)
            DoomVisuals.render(event, world.getGameTime());
    }
}
