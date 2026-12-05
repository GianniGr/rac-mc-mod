package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.effect.EffectWorldRenderer;
import com.github.giannigr.racmc.presentation.client.sound.Rac1ClientAudio;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorPresentationNetwork;
import com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorPresentationSignal;
import com.github.giannigr.racmc.gameplay.weapons.devastator.Rac1DevastatorMissile;
import com.github.giannigr.racmc.games.rac1.audio.Rac1DevastatorAudio.Cue;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Generation-bound optional presentation. No client initiation or projectile physics. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class DevastatorClient {
    private static final int MAX_TRACKED_FLIGHTS = 32;
    private static final int MAX_HELD = 128;
    private static final ThreadPoolExecutor LOADER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> {
                var thread = new Thread(task, "racmc-devastator-media");
                thread.setDaemon(true);
                return thread;
            });
    private static final DevastatorPresentationGate GATE = new DevastatorPresentationGate();
    private static final Map<UUID, Held> HELD = new HashMap<>();
    private static final Map<UUID, Launch> LAUNCHES = new HashMap<>();
    private static final List<DevastatorPresentationSignal> PENDING_BLASTS = new ArrayList<>();
    private static final Map<UUID, DevastatorMuzzleView.Socket> SOCKETS = new HashMap<>();
    private static final List<MissileDraw> LAUNCH_DRAWS = new ArrayList<>();
    private static final Map<UUID, DevastatorLaunchVisual.Flight> JOINED_FLIGHTS = new HashMap<>();
    private static final Set<UUID> OCCLUDED_LAUNCHES = new HashSet<>();
    private static Vec3 frameCamera;
    private static final List<Voice> VOICES = new ArrayList<>();
    private static ClientLevel world;
    private static long generation = Long.MIN_VALUE;
    private static boolean requested;
    private static Future<?> loading;
    private static DevastatorMedia prepared;
    private static DevastatorFx fx;
    private static EffectGpuCatalog gpu;
    private static boolean gpuAttempted;

    record Held(UUID equip, long equipTick, long readyPoseTick, long launchTick, boolean running) {
        double equipAge(double now) { return now - equipTick; }
        double readyPoseAge(double now) { return readyPoseTick < 0 ? -1 : now - readyPoseTick; }
        double launchAge(double now) { return launchTick < 0 ? -1 : now - launchTick; }
    }

    private record Voice(long expiry, Runnable stop) {}
    private record MissileDraw(Rac1DevastatorMissile missile, Vec3 center, int light) {}
    private static final class Launch {
        final DevastatorPresentationSignal signal;
        boolean emitted;
        Launch(DevastatorPresentationSignal signal) { this.signal = signal; }
    }

    private DevastatorClient() {}

    static DevastatorMedia media() {
        return isCurrent() ? prepared : null;
    }

    static boolean visibleFlight(Rac1DevastatorMissile missile) {
        return isCurrent() && missile.level() == world && missile.isAccepted() && !missile.isRemoved()
                && !GATE.ended(missile.getUUID());
    }

    static Held held(Player player) {
        if (world == null || player.level() != world || !isHeld(player)) return null;
        return HELD.get(player.getUUID());
    }

    private static boolean isHeld(Player player) {
        return player.isAlive() && !player.isSpectator() && player.getMainHandItem().is(RacMcItems.DEVASTATOR.get());
    }

    private static boolean isCurrent() {
        var media = RacMcClient.media();
        return media.isReady() && !media.isChecking() && generation == media.generation();
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        DevastatorPresentationNetwork.setClientReceiver(DevastatorClient::receive);
        var mc = Minecraft.getInstance();
        reconcile(mc);
        if (world == null || mc.player == null) return;
        long now = world.getGameTime();
        HELD.entrySet().removeIf(entry -> {
            var pose = entry.getValue();
            return now - Math.max(pose.equipTick(), pose.launchTick()) > 22;
        });
        LAUNCHES.values().removeIf(launch -> now - launch.signal.serverTick() >= DevastatorLaunchVisual.TICKS);
        PENDING_BLASTS.removeIf(blast -> now - blast.serverTick() > 5);
        if (!PENDING_BLASTS.isEmpty() && prepareFx()) {
            for (var blast : PENDING_BLASTS) drawBlast(mc, blast);
            PENDING_BLASTS.clear();
        }
        VOICES.removeIf(voice -> voice.expiry() <= now);
        prepare(mc);
    }

    private static void reconcile(Minecraft mc) {
        long current = RacMcClient.media().generation();
        if (world == mc.level && generation == current) return;
        long fence = mc.level == null ? Long.MIN_VALUE : mc.level.getGameTime() - (world == mc.level ? 0 : 1);
        if (generation != current || mc.level == null) {
            if (loading != null) loading.cancel(true);
            loading = null;
            requested = false;
            prepared = null;
            DevastatorRegistration.clearTextures();
        }
        HELD.clear();
        LAUNCHES.clear();
        PENDING_BLASTS.clear();
        clearFrame();
        GATE.reset(fence);
        for (var voice : VOICES) voice.stop().run();
        VOICES.clear();
        if (gpu != null) gpu.close();
        gpu = null;
        fx = null;
        gpuAttempted = false;
        world = mc.level;
        generation = current;
    }

    private static void prepare(Minecraft mc) {
        if (requested || !isCurrent()) return;
        var cache = RacMcClient.assets().content().orElse(null);
        var media = RacMcClient.media();
        var path = media.configuredPath().orElse(null);
        if (cache == null || path == null) return;
        long request = generation;
        try {
            loading = LOADER.submit(() -> {
                try (var lease = media.lease(path, cache.discKey())) {
                    if (lease.generation() != request) return;
                    var source = DevastatorMedia.read(lease);
                    mc.execute(() -> {
                        if (isCurrent() && generation == request && world != null) prepared = source;
                    });
                } catch (Exception failure) {
                    if (media.generation() == request && !Thread.currentThread().isInterrupted())
                        RacMcMod.LOGGER.warn("Original Devastator media unavailable ({})",
                                failure.getClass().getSimpleName());
                }
            });
            requested = true;
        } catch (RejectedExecutionException oldGenerationBusy) {
            // Cancelled tasks can still be in a bounded decode. Retry admission next tick.
        }
    }

    private static void receive(DevastatorPresentationSignal signal) {
        var mc = Minecraft.getInstance();
        reconcile(mc);
        if (world == null || mc.player == null || mc.player.distanceToSqr(signal.point()) > 64 * 64
                || !GATE.accept(signal, world.dimension().location(), mc.player.getUUID(), world.getGameTime())) return;
        var old = HELD.get(signal.owner());
        var entity = world.getPlayerByUUID(signal.owner());
        switch (signal.kind()) {
            case EQUIP_START -> {
                if ((old == null && HELD.size() < MAX_HELD) || (old != null && signal.equipTick() > old.equipTick()))
                    HELD.put(signal.owner(), new Held(signal.equip(), signal.equipTick(), -1, -1, false));
            }
            case UNEQUIP -> {
                if (old != null && old.equip().equals(signal.equip())) HELD.remove(signal.owner());
                LAUNCHES.values().removeIf(launch -> launch.signal.equip().equals(signal.equip()));
            }
            case LAUNCH -> {
                if (!GATE.unequipped(signal.equip())
                        && ((old == null && HELD.size() < MAX_HELD)
                        || (old != null && old.equip().equals(signal.equip())))) {
                    boolean moving = entity != null && entity.walkAnimation.speed() >= .1f;
                    long poseTick = old != null && old.readyPoseTick() >= 0 ? old.readyPoseTick() : signal.serverTick();
                    HELD.put(signal.owner(), new Held(signal.equip(), signal.equipTick(), poseTick,
                            signal.serverTick(), moving));
                }
                if (!GATE.unequipped(signal.equip()) && LAUNCHES.size() < MAX_TRACKED_FLIGHTS)
                    LAUNCHES.put(signal.missile(), new Launch(signal));
            }
            case BLAST -> {
                if (!signal.continuing()) LAUNCHES.remove(signal.missile());
                if (prepareFx()) {
                    drawBlast(mc, signal);
                } else if (PENDING_BLASTS.size() < 32) PENDING_BLASTS.add(signal);
            }
            case DRY -> {
                if (old != null && old.equip().equals(signal.equip()) && old.readyPoseTick() < 0)
                    HELD.put(signal.owner(), new Held(old.equip(), old.equipTick(), signal.serverTick(),
                            old.launchTick(), old.running()));
            }
            case EQUIP_FIRST, EQUIP_SECOND -> { }
        }
        play(mc, signal);
    }

    private static void drawBlast(Minecraft mc, DevastatorPresentationSignal signal) {
        double cameraDistance = mc.gameRenderer.getMainCamera().getPosition().distanceTo(signal.point());
        fx.blast(signal.point(), signal.direction(), signal.normal(), cameraDistance, seed(signal), signal.gold());
    }

    static Cue cue(DevastatorPresentationSignal.Kind kind) {
        return switch (kind) {
            case EQUIP_FIRST -> Cue.EQUIP_FIRST;
            case EQUIP_SECOND -> Cue.EQUIP_SECOND;
            case DRY -> Cue.DRY;
            case LAUNCH -> Cue.LAUNCH;
            case BLAST -> Cue.BLAST;
            case EQUIP_START, UNEQUIP -> null;
        };
    }

    private static void play(Minecraft mc, DevastatorPresentationSignal signal) {
        var source = media();
        Cue cue = cue(signal.kind());
        if (source == null || cue == null) return;
        var clip = source.clips().get(cue);
        if (clip == null) return;
        Vec3 point = cue == Cue.EQUIP_FIRST || cue == Cue.EQUIP_SECOND || cue == Cue.DRY
                ? mc.player.getEyePosition() : signal.point();
        var stop = Rac1ClientAudio.playVerifiedOneShot(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "devastator." + cue.key()),
                seed(signal), point, clip);
        if (stop != null) {
            long lifetime = (long) Math.ceil(clip.loopEnd() * 20.0 / clip.rate()) + 20;
            VOICES.add(new Voice(world.getGameTime() + lifetime, stop));
        }
    }

    private static boolean prepareFx() {
        var source = media();
        if (source == null || source.fx() == null) return false;
        if (!gpuAttempted) {
            gpuAttempted = true;
            try {
                // Existing shared render backend uses nonnegative IDs; this private generation
                // occupies a separate texture namespace without replacing a general effect texture.
                gpu = new EffectGpuCatalog(~generation, source.fx().textures(), List.of(source.fx().flash()));
                fx = new DevastatorFx(source.fx(), source.timing());
            } catch (RuntimeException failure) {
                RacMcMod.LOGGER.warn("Original Devastator effects could not upload ({})",
                        failure.getClass().getSimpleName());
            }
        }
        return fx != null;
    }

    static void captureSocket(Player player, Matrix4fc item, DevastatorPose.Sample sample) {
        if (frameCamera == null || player.level() != world || LAUNCHES.values().stream()
                .noneMatch(launch -> launch.signal.owner().equals(player.getUUID()))) return;
        var lip = DevastatorMuzzleView.vec(item.transformPosition(sample.lip())).add(frameCamera);
        var bore = DevastatorMuzzleView.vec(item.transformDirection(new Vector3f(sample.bore()))).normalize();
        SOCKETS.put(player.getUUID(), new DevastatorMuzzleView.Socket(lip, bore));
    }

    static boolean deferLaunch(Rac1DevastatorMissile missile, float partial, int light) {
        if (frameCamera == null || !LAUNCHES.containsKey(missile.getUUID())) return false;
        var center = nativeCenter(missile, partial);
        var signal = LAUNCHES.get(missile.getUUID()).signal;
        if (!DevastatorLaunchVisual.inWindow(world.getGameTime() + (double) partial - signal.serverTick(),
                signal.point(), center)) return false;
        LAUNCH_DRAWS.add(new MissileDraw(missile, center, light));
        return true;
    }

    static boolean nearLaunch(Rac1DevastatorMissile missile, double x, double y, double z) {
        return frameCamera != null && missile.distanceToSqr(x, y, z) <= 64 * 64
                && LAUNCHES.containsKey(missile.getUUID()) && visibleFlight(missile);
    }

    private static Vec3 nativeCenter(Rac1DevastatorMissile missile, float partial) {
        // LevelRenderer#renderEntity interpolates xOld/yOld/zOld, not Entity#getPosition's xo/yo/zo.
        return new Vec3(Mth.lerp((double) partial, missile.xOld, missile.getX()),
                Mth.lerp((double) partial, missile.yOld, missile.getY()),
                Mth.lerp((double) partial, missile.zOld, missile.getZ()));
    }

    private static void clearFrame() {
        frameCamera = null;
        SOCKETS.clear();
        LAUNCH_DRAWS.clear();
        JOINED_FLIGHTS.clear();
        OCCLUDED_LAUNCHES.clear();
    }

    private static boolean clear(Player context, Vec3 from, Vec3 to) {
        return from.distanceToSqr(to) < 1e-10 || TriangleRays.clip(world, new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, context)).getType() == HitResult.Type.MISS;
    }

    private static boolean open(Rac1DevastatorMissile missile, AABB bounds) {
        return !world.getBlockCollisions(missile, bounds).iterator().hasNext();
    }

    private static void drawLaunches(Minecraft mc, RenderLevelStageEvent event) {
        var cameraPosition = frameCamera;
        frameCamera = null;
        var source = media();
        if (source == null || source.models() == null || cameraPosition == null) return;
        var buffers = mc.renderBuffers().bufferSource();
        var pose = new PoseStack();
        for (var draw : LAUNCH_DRAWS) {
            var missile = draw.missile();
            if (!visibleFlight(missile)) continue;
            var launch = LAUNCHES.get(missile.getUUID());
            if (launch == null) continue;
            var signal = launch.signal;
            var shooter = world.getPlayerByUUID(signal.owner());
            var camera = event.getCamera();
            var heading = missile.getDeltaMovement().normalize();
            if (heading.lengthSqr() == 0) continue;
            var center = draw.center();
            float scale = 1;
            float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
            var shooterPose = shooter == null ? null : held(shooter);
            if (shooterPose != null && shooterPose.equip().equals(signal.equip())) {
                boolean first = shooter == mc.player && camera.getEntity() == shooter
                        && mc.options.getCameraType().isFirstPerson();
                var socket = first ? DevastatorMuzzleView.firstPerson(mc, event, source, signal.point())
                        : SOCKETS.get(signal.owner());
                var eye = first ? cameraPosition : shooter.getEyePosition(partial);
                double age = world.getGameTime() + (double) partial - signal.serverTick();
                var joined = DevastatorLaunchVisual.join(signal.point(), signal.direction(), center, heading,
                        socket, eye, age, (from, to) -> clear(shooter, from, to),
                        bounds -> open(missile, bounds));
                if (joined != null) {
                    center = joined.center();
                    heading = joined.heading();
                    scale = joined.scale();
                    JOINED_FLIGHTS.put(missile.getUUID(), joined);
                    if (!launch.emitted && prepareFx()) {
                        launch.emitted = true;
                        fx.muzzle(socket.lip(), socket.bore(), seed(signal), first);
                    }
                }
            }
            if (!JOINED_FLIGHTS.containsKey(missile.getUUID())
                    && !open(missile, DevastatorLaunchVisual.bounds(center, heading, 1))) {
                OCCLUDED_LAUNCHES.add(missile.getUUID());
                continue;
            }
            pose.pushPose();
            pose.translate(center.x - cameraPosition.x, center.y - cameraPosition.y, center.z - cameraPosition.z);
            DevastatorMissileRenderer.draw(source, pose, buffers, draw.light(), heading, scale, true);
            pose.popPose();
        }
        LAUNCH_DRAWS.clear();
        SOCKETS.clear();
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        if (world == null || world != mc.level || !isCurrent()) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            clearFrame();
            if (!LAUNCHES.isEmpty()) frameCamera = event.getCamera().getPosition();
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            drawLaunches(mc, event);
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES && prepareFx()) {
            renderEffects(event, mc);
        }
    }

    private static void renderEffects(RenderLevelStageEvent event, Minecraft mc) {
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var camera = event.getCamera();
        var flights = new ArrayList<DevastatorFx.Flight>();
        for (var entity : world.entitiesForRendering()) {
            if (flights.size() == MAX_TRACKED_FLIGHTS) break;
            if (entity instanceof Rac1DevastatorMissile missile && visibleFlight(missile)
                    && !OCCLUDED_LAUNCHES.contains(missile.getUUID())
                    && missile.distanceToSqr(camera.getPosition()) <= 64 * 64) {
                var heading = missile.getDeltaMovement().normalize();
                var joined = JOINED_FLIGHTS.get(missile.getUUID());
                if (heading.lengthSqr() > 0) flights.add(joined != null
                        ? new DevastatorFx.Flight(missile.getUUID(), joined.exhaust(), joined.heading(), true)
                        : new DevastatorFx.Flight(missile.getUUID(), nativeCenter(missile,
                                event.getPartialTick().getGameTimeDeltaPartialTick(
                                        !world.tickRateManager().isEntityFrozen(missile))), heading, false));
            }
        }
        var draws = fx.frame((world.getGameTime() + (double) partial) / 20, mc.isPaused(), flights,
                camera.getPosition(), (from, to) -> clear(mc.player, from, to));
        if (draws.isEmpty()) return;
        EffectWorldRenderer.render(new PoseStack(), mc.renderBuffers().bufferSource(), gpu, draws,
                DevastatorFx.point(camera.getPosition()), camera.rotation());
    }

    private static long seed(DevastatorPresentationSignal signal) {
        var identity = signal.missile() == null ? signal.equip() : signal.missile();
        return identity.getLeastSignificantBits() ^ signal.serverTick();
    }
}
