package com.github.giannigr.racmc.presentation.client.suckcannon;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.suckcannon.SuckCannonMedia;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonItem;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonNetwork;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonNetwork.Frame;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonNetwork.Kind;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonShot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class SuckCannonClient {
    private static final int TIMEOUT = 4;
    private static final int FADE = 6;
    private static final int MAX_ACTORS = 32;
    private static final int MAX_LOOP_VOICES = 8;
    private static final int[] DRAW_TICKS = {2, 6, 11};
    private static final int[] DRAW_SLOTS = {4, 0, 3};
    private static final Map<UUID, Action> ACTIONS = new LinkedHashMap<>();
    private static final Map<UUID, Vec3> MOUTHS = new HashMap<>();
    private static final ArrayList<OneShot> ONE_SHOTS = new ArrayList<>();
    private static final ArrayList<Flash> FLASHES = new ArrayList<>();
    private static final ArrayList<Trail> TRAILS = new ArrayList<>();
    private static ClientLevel world;
    private static SuckCannonMedia media;
    private static boolean mediaRequested;
    private static Vec3 frameCamera;
    private static long tick;

    record Pose(int sequence, float seconds) { }
    record Flash(Frame frame, long since) { }
    record Trail(Vec3 point, Vec3 velocity, float age) { }
    private record OneShot(SuckCannonSound sound, long since) { }

    private static final class Action {
        Frame frame;
        Frame vortex;
        long changed;
        long refreshed;
        long vortexStarted;
        long stopped = Long.MIN_VALUE;
        long attemptedLoop = -20;
        long swallowed = Long.MIN_VALUE;
        int nextCue;
        SuckCannonSound loop;
    }

    private SuckCannonClient() {}

    static void install() { SuckCannonNetwork.installClient(SuckCannonClient::accept); }

    static SuckCannonMedia media() {
        mediaRequested = true;
        return media;
    }

    private static void accept(Level level, Frame frame) {
        var mc = Minecraft.getInstance();
        if (level == null || level != mc.level || !level.dimension().location().equals(frame.dimension())) return;
        if (frame.kind() != Kind.STOP) mediaRequested = true;
        refresh(mc);
        if (frame.kind() == Kind.STOP) {
            var old = ACTIONS.get(frame.owner());
            if (old != null && old.frame.entityId() == frame.entityId()) stop(old);
            return;
        }
        if (frame.kind() == Kind.IMPACT) {
            if (mc.player != null && frame.start().distanceToSqr(mc.player.position()) <= 64 * 64
                    && FLASHES.size() < 32) FLASHES.add(new Flash(frame, tick));
            return;
        }
        Player player = actor(frame, true);
        if (player == null) return;
        if (frame.kind() == Kind.SHOT) {
            if (FLASHES.size() < 32) FLASHES.add(new Flash(frame, tick));
        }
        if (!ACTIONS.containsKey(frame.owner()) && ACTIONS.size() >= MAX_ACTORS) return;
        var action = ACTIONS.computeIfAbsent(frame.owner(), ignored -> new Action());
        var previous = action.frame;
        action.frame = frame;
        if (previous == null || previous.kind() != frame.kind() || frame.kind() == Kind.SHOT) {
            action.changed = tick;
            action.nextCue = 0;
        }
        if (frame.kind() == Kind.WINDUP || frame.kind() == Kind.SUCTION) {
            if (previous == null || action.stopped != Long.MIN_VALUE) {
                action.vortexStarted = tick;
                action.vortex = null;
            }
            action.stopped = Long.MIN_VALUE;
            action.refreshed = tick;
            if (frame.kind() == Kind.SUCTION) action.vortex = frame;
        } else if (frame.kind() == Kind.SWALLOW) {
            action.swallowed = tick;
            play(5, frame.start());
        } else if (frame.kind() == Kind.SHOT || frame.kind() == Kind.DRAW) {
            stop(action);
        }
    }

    static Pose action(Player player, float partial) {
        if (player == null || !(player.getMainHandItem().getItem() instanceof SuckCannonItem)) return null;
        var action = ACTIONS.get(player.getUUID());
        if (action == null || action.frame.entityId() != player.getId()) return null;
        float time = (tick - action.changed + partial) / 20;
        if (action.swallowed != Long.MIN_VALUE && tick - action.swallowed < 5
                && action.frame.kind() != Kind.SHOT && action.frame.kind() != Kind.DRAW) {
            return new Pose(4, (tick - action.swallowed + partial) / 20);
        }
        return switch (action.frame.kind()) {
            case DRAW -> time < .96f ? new Pose(0, time) : null;
            case SHOT -> time < .45f ? new Pose(5, time) : null;
            case WINDUP, SUCTION -> action.stopped == Long.MIN_VALUE ? new Pose(3,
                    (tick - action.vortexStarted + partial) / 20) : null;
            default -> null;
        };
    }

    static void captureMouth(Player owner, Matrix4fc pose, SuckCannonPose.Sample sample) {
        if (frameCamera == null || !ACTIONS.containsKey(owner.getUUID())
                || owner.distanceToSqr(frameCamera) > 64 * 64) return;
        MOUTHS.put(owner.getUUID(), frameCamera.add(vec(pose.transformPosition(new Vector3f(sample.mouth())))));
    }

    static void trail(SuckCannonShot shot, float partial) {
        if (frameCamera != null && media != null && shot.distanceToSqr(frameCamera) < 64 * 64 && TRAILS.size() < 48) {
            TRAILS.add(new Trail(shot.getPosition(partial), shot.getDeltaMovement(), shot.tickCount + partial));
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        tick++;
        if (mc.level == null && world == null) return;
        refresh(mc);
        FLASHES.removeIf(flash -> tick - flash.since() >= 7);
        ONE_SHOTS.removeIf(voice -> {
            if (tick - voice.since() < 5 || mc.getSoundManager().isActive(voice.sound())) return false;
            voice.sound().close();
            return true;
        });
        int loops = (int) ACTIONS.values().stream().filter(action -> action.loop != null).count();
        for (var iterator = ACTIONS.values().iterator(); iterator.hasNext();) {
            var action = iterator.next();
            Player actor = actor(action.frame, true);
            if (actor == null || tick - Math.max(action.changed, action.refreshed) >= 26) {
                if (action.loop != null) loops--;
                stop(action);
                iterator.remove();
                continue;
            }
            int timeout = action.frame.kind() == Kind.WINDUP ? TIMEOUT + 2 : TIMEOUT;
            if (tick - action.refreshed >= timeout && action.stopped == Long.MIN_VALUE) {
                if (action.loop != null) loops--;
                stop(action);
            }
            authoredCue(action, actor);
            if (media == null || action.stopped != Long.MIN_VALUE) continue;
            if (action.loop != null && tick - action.attemptedLoop >= 5
                    && !mc.getSoundManager().isActive(action.loop)) {
                stopSound(action.loop);
                action.loop = null;
                loops--;
            }
            if (action.loop == null && loops < MAX_LOOP_VOICES && tick - action.attemptedLoop >= 10) {
                action.loop = new SuckCannonSound(media.clips().get(2), action.frame.start());
                action.attemptedLoop = tick;
                mc.getSoundManager().play(action.loop);
                loops++;
            }
            if (action.loop != null) action.loop.move(action.frame.start());
        }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            MOUTHS.clear();
            TRAILS.clear();
            frameCamera = world == mc.level && media != null ? event.getCamera().getPosition() : null;
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        frameCamera = null;
        if (world == null || world != mc.level || media == null) return;
        for (var action : ACTIONS.values()) {
            Player player = actor(action.frame, true);
            if (player == null || action.vortex == null) continue;
            double fade = action.stopped == Long.MIN_VALUE ? 1 : 1 - (tick - action.stopped) / (double) FADE;
            if (fade <= 0) continue;
            var frame = action.vortex;
            var socket = socket(mc, event, player, frame.start());
            SuckCannonEffects.vortex(event, media, player, frame, socket, tick - action.vortexStarted, fade);
        }
        for (var flash : FLASHES) {
            var frame = flash.frame();
            Player player = actor(frame, true);
            var point = frame.kind() == Kind.SHOT && player != null
                    ? socket(mc, event, player, frame.start()) : null;
            if (point != null && !SuckCannonView.clear(player, point, frame.start())) point = null;
            SuckCannonEffects.flash(event, media, point == null ? frame.start() : point, tick - flash.since(),
                    frame.kind() == Kind.IMPACT, frame.gold());
        }
        SuckCannonEffects.trails(event, media, TRAILS);
    }

    private static Vec3 socket(Minecraft mc, RenderLevelStageEvent event, Player owner, Vec3 accepted) {
        if (owner == mc.player && owner == event.getCamera().getEntity() && mc.options.getCameraType().isFirstPerson()) {
            return SuckCannonView.firstPerson(mc, event, media, accepted);
        }
        return MOUTHS.get(owner.getUUID());
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        world = null;
    }

    private static void refresh(Minecraft mc) {
        if (world != mc.level) {
            clear();
            world = mc.level;
        }
        var art = world == null || !mediaRequested ? null : SuckCannonResources.prepare();
        if (media != art) {
            ACTIONS.values().forEach(action -> {
                if (action.loop != null) {
                    stopSound(action.loop);
                    action.loop = null;
                }
            });
            ONE_SHOTS.forEach(voice -> stopSound(voice.sound()));
            ONE_SHOTS.clear();
            SuckCannonDrawing.clear();
            SuckCannonEffects.clear();
            media = art;
        }
    }

    private static void clear() {
        ACTIONS.values().forEach(SuckCannonClient::stop);
        ONE_SHOTS.forEach(voice -> stopSound(voice.sound()));
        ACTIONS.clear();
        ONE_SHOTS.clear();
        FLASHES.clear();
        MOUTHS.clear();
        TRAILS.clear();
        SuckCannonDrawing.clear();
        SuckCannonEffects.clear();
        media = null;
    }

    private static Player actor(Frame frame, boolean requireCannon) {
        if (world == null || !(world.getEntity(frame.entityId()) instanceof Player player)
                || !player.getUUID().equals(frame.owner()) || !player.isAlive() || player.isSpectator()
                || requireCannon && !(player.getMainHandItem().getItem() instanceof SuckCannonItem)) return null;
        return player;
    }

    private static void play(int slot, Vec3 point) {
        if (media == null || ONE_SHOTS.size() >= 16) return;
        var sound = new SuckCannonSound(media.clips().get(slot), point);
        ONE_SHOTS.add(new OneShot(sound, tick));
        Minecraft.getInstance().getSoundManager().play(sound);
    }

    private static void authoredCue(Action action, Player player) {
        long age = tick - action.changed;
        if (action.frame.kind() == Kind.DRAW && action.nextCue < DRAW_TICKS.length) {
            if (age >= DRAW_TICKS[action.nextCue]) play(DRAW_SLOTS[action.nextCue++], player.getEyePosition());
        } else if (action.frame.kind() == Kind.SHOT && action.nextCue == 0 && age >= 2) {
            action.nextCue++;
            play(1, action.frame.start());
        }
    }

    private static void stop(Action action) {
        if (action.stopped == Long.MIN_VALUE) action.stopped = tick;
        if (action.loop == null) return;
        stopSound(action.loop);
        action.loop = null;
    }

    private static void stopSound(SuckCannonSound sound) {
        Minecraft.getInstance().getSoundManager().stop(sound);
        sound.close();
    }

    static Vec3 vec(Vector3f value) { return new Vec3(value.x, value.y, value.z); }
}
