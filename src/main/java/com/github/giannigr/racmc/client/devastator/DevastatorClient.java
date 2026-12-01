package com.github.giannigr.racmc.client.devastator;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.client.effect.EffectWorldRenderer;
import com.github.giannigr.racmc.client.sound.Rac1ClientAudio;
import com.github.giannigr.racmc.item.RacMcItems;
import com.github.giannigr.racmc.item.weapon.devastator.DevastatorPresentationNetwork;
import com.github.giannigr.racmc.item.weapon.devastator.DevastatorPresentationSignal;
import com.github.giannigr.racmc.item.weapon.devastator.Rac1DevastatorMissile;
import com.github.giannigr.racmc.sound.Rac1DevastatorAudio.Cue;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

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
                if (prepareFx()) {
                    boolean firstPerson = signal.owner().equals(mc.player.getUUID())
                            && mc.options.getCameraType().isFirstPerson();
                    fx.muzzle(signal.point(), signal.direction(), seed(signal), !firstPerson);
                }
            }
            case BLAST -> {
                if (prepareFx()) {
                    double cameraDistance = mc.gameRenderer.getMainCamera().getPosition().distanceTo(signal.point());
                    fx.blast(signal.point(), signal.direction(), signal.normal(), cameraDistance, seed(signal));
                }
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

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        if (world == null || world != mc.level || !prepareFx()) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var camera = event.getCamera();
        var flights = new ArrayList<DevastatorFx.Flight>();
        for (var entity : world.entitiesForRendering()) {
            if (flights.size() == MAX_TRACKED_FLIGHTS) break;
            if (entity instanceof Rac1DevastatorMissile missile && visibleFlight(missile)
                    && missile.distanceToSqr(camera.getPosition()) <= 64 * 64) {
                var heading = missile.getDeltaMovement().normalize();
                if (heading.lengthSqr() > 0) flights.add(new DevastatorFx.Flight(
                        missile.getUUID(), missile.getPosition(partial), heading));
            }
        }
        var draws = fx.frame((world.getGameTime() + (double) partial) / 20, mc.isPaused(), flights, camera.getPosition());
        if (draws.isEmpty()) return;
        EffectWorldRenderer.render(new PoseStack(), mc.renderBuffers().bufferSource(), gpu, draws,
                DevastatorFx.point(camera.getPosition()), camera.rotation());
    }

    private static long seed(DevastatorPresentationSignal signal) {
        var identity = signal.missile() == null ? signal.equip() : signal.missile();
        return identity.getLeastSignificantBits() ^ signal.serverTick();
    }
}
