package com.github.giannigr.racmc.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.gold.Rac1GoldBoltNetwork;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldBoltClient {
    private static final Rac1GoldBoltPlayback PLAYBACK = new Rac1GoldBoltPlayback();
    // At most one import in flight, with no pending queue. Retired results cannot publish.
    private static final Executor WORKER = task -> {
        var thread = new Thread(task, "racmc-gold-bolt-art");
        thread.setDaemon(true);
        thread.start();
    };
    private static final Component ACQUIRED = Component.translatable("message.racmc.gold_bolt.acquired");
    private static CompletableFuture<Rac1GoldBoltArt> pending;
    private static long resources;
    private static Request requested;
    private static Request loading;
    private static Request attempted;
    private static Rac1GoldBoltArt ready;
    private static LocalPlayer actor;
    private static ClientLevel world;
    private static Scene scene;
    private static Particle glint;

    record Scene(BlockPos site, Vec3 root, float yaw, Rac1GoldBoltArt art) {}
    private record Request(Path path, String key, long generation, long resources) {}

    private Rac1GoldBoltClient() {}

    public static void install() {
        Rac1GoldBoltNetwork.installClient(Rac1GoldBoltClient::snapshot, Rac1GoldBoltClient::acquired);
    }

    private static void snapshot(Player receiver, Rac1GoldBoltNetwork.Snapshot packet) {
        if (receiver != Minecraft.getInstance().player) return;
        PLAYBACK.snapshot(packet.owned(), packet.complete());
    }

    private static void acquired(Player receiver, Rac1GoldBoltNetwork.Acquired packet) {
        var mc = Minecraft.getInstance();
        if (mc.player != receiver) return;
        updateContext(mc);
        boolean present = mc.player.isAlive() && !mc.player.isSpectator() && mc.level != null
                && mc.level.dimension().location().equals(packet.dimension());
        Rac1GoldBoltArt art = present && loaded(packet.pos()) ? art() : null;
        long now = System.nanoTime();
        float duration = art == null ? 0 : art.endSeconds();
        if (!PLAYBACK.accepted(packet.id(), present, duration, now)) return;
        removeGlint();
        Vec3 anchor = Vec3.atCenterOf(packet.pos());
        Vec3 heading = anchor.subtract(mc.player.position());
        float yaw = heading.horizontalDistanceSqr() > 0.0001
                ? (float) Math.atan2(-heading.z, heading.x) : (float) Math.toRadians(-mc.player.getYRot() - 90);
        // The source +X axis faces from the collector to the placement. Match key zero's
        // joint to the pickup anchor and keep this root and yaw fixed for every later key.
        Vec3 first = new Vec3(art.firstX(), art.firstY(), art.firstZ()).yRot(yaw);
        scene = new Scene(packet.pos(), anchor.subtract(first), yaw, art);
    }

    /** Absolute trusted Gold count for the current client actor, or empty before confirmation. */
    public static OptionalLong trustedCount() {
        var mc = Minecraft.getInstance();
        updateContext(mc);
        if (world == null || actor == null || actor.level() != world || !actor.isAlive() || actor.isSpectator()) {
            return OptionalLong.empty();
        }
        return PLAYBACK.trustedCount();
    }

    static boolean visible(UUID id) {
        return PLAYBACK.visible(id);
    }

    static Rac1GoldBoltArt art() {
        var media = RacMcClient.media();
        var assets = RacMcClient.assets();
        var cache = assets.isReady() ? assets.content().orElse(null) : null;
        var path = media.configuredPath().orElse(null);
        var current = path == null || cache == null || !media.isReady() || media.isChecking()
                ? null : new Request(path, cache.discKey(), media.generation(), resources);
        if (!Objects.equals(current, requested)) {
            requested = current;
            ready = null;
            attempted = null;
            Rac1GoldBoltRendering.releaseTextures();
            if (scene != null) {
                scene = null;
                var mc = Minecraft.getInstance();
                if (mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()) {
                    PLAYBACK.fallback(System.nanoTime());
                } else {
                    PLAYBACK.cancel();
                }
            }
            removeGlint();
        }
        if (pending != null && pending.isDone()) {
            try {
                Rac1GoldBoltArt loaded = pending.join();
                if (loading.equals(requested)) ready = loaded;
            } catch (CompletionException failure) {
                if (loading.equals(requested)) RacMcMod.LOGGER.debug("Gold Bolt original art unavailable");
            } finally {
                pending = null;
                loading = null;
            }
        }
        if (current != null && pending == null && !current.equals(attempted)) {
            attempted = loading = current;
            pending = CompletableFuture.supplyAsync(() -> {
                try (var lease = media.lease(current.path, current.key)) {
                    if (lease.generation() != current.generation) throw new IOException("Stale Gold Bolt media");
                    return Rac1GoldBoltArt.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return ready;
    }

    static Scene currentScene(long now) {
        updateContext(Minecraft.getInstance());
        if (scene != null) {
            art();
            advance(now);
        }
        return scene;
    }

    static float elapsed(long now) {
        return PLAYBACK.time(now);
    }

    static void visualFailure(long now) {
        scene = null;
        PLAYBACK.fallback(now);
    }

    private static void advance(long now) {
        if (scene == null) return;
        if (!loaded(scene.site)) {
            visualFailure(now);
            return;
        }
        if (!PLAYBACK.complete(now)) return;
        float[] end = scene.art.joint(scene.art.endSeconds());
        Vec3 site = scene.root.add(new Vec3(end[0], end[1], end[2]).yRot(scene.yaw));
        if (loaded(BlockPos.containing(site))) {
            removeGlint();
            glint = Minecraft.getInstance().particleEngine.createParticle(ParticleTypes.ELECTRIC_SPARK,
                    site.x, site.y, site.z, 0, 0.06, 0);
        }
        scene = null;
    }

    private static boolean loaded(BlockPos site) {
        return world != null && world.getChunkSource().getChunk(
                SectionPos.blockToSectionCoord(site.getX()),
                SectionPos.blockToSectionCoord(site.getZ()), false) != null;
    }

    private static void updateContext(Minecraft mc) {
        if (world != mc.level || actor != mc.player || actor == null || !actor.isAlive() || actor.isSpectator()) {
            cancel();
            world = mc.level;
            actor = mc.player;
        }
    }

    private static void removeGlint() {
        if (glint != null) glint.remove();
        glint = null;
    }

    private static void cancel() {
        PLAYBACK.cancel();
        scene = null;
        removeGlint();
    }

    public static void reload() {
        resources++;
        cancel();
        ready = null;
        Rac1GoldBoltRendering.releaseTextures();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        updateContext(mc);
        if (mc.level != null) art();
        advance(System.nanoTime());
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        PLAYBACK.disconnect();
        actor = null;
        world = null;
        reload();
    }

    @SubscribeEvent
    public static void shutdown(GameShuttingDownEvent event) {
        reload();
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        updateContext(mc);
        if (!PLAYBACK.banner(System.nanoTime()) || mc.options.hideGui) return;
        var graphics = event.getGuiGraphics();
        graphics.drawCenteredString(mc.font, ACQUIRED, graphics.guiWidth() / 2,
                Math.max(4, graphics.guiHeight() / 2 - 36), 0xFFFFD75E);
    }
}
