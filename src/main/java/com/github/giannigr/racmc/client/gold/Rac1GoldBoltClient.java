package com.github.giannigr.racmc.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.asset.Rac1GoldBoltHeroRig;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.gold.GoldBoltClientSync;
import com.github.giannigr.racmc.gold.Rac1GoldBoltNetwork;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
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
    private static CompletableFuture<Art> pending;
    private static long resources;
    private static Request requested;
    private static Request loading;
    private static Request attempted;
    private static Art ready;
    private static LocalPlayer actor;
    private static ClientLevel world;
    private static ClientPacketListener connection;
    private static long localToken;
    private static Stage stage;
    private static Particle glint;

    record Moment(Rac1GoldBoltScene scene, Rac1GoldBoltScene.Sample sample, float weight, float partial) {
        Rac1GoldBoltPose.Pose pose() {
            return sample.pose();
        }
    }

    private record Art(Rac1GoldBoltArt bolt, Rac1GoldBoltHeroRig hero) {}
    private record Request(Path path, String key, long generation, long resources) {}

    private static final class Stage {
        final long localToken;
        final Rac1GoldBoltNetwork.StagedPickup accepted;
        final Request media;
        final Rac1GoldBoltStageClock clock;
        final int receiptAge;
        final Rac1GoldBoltScene visual;
        boolean acknowledged;
        private Rac1GoldBoltScene.Sample sample;
        private boolean slim;

        Stage(long localToken, Rac1GoldBoltNetwork.StagedPickup accepted, Request media, int receiptAge,
              Rac1GoldBoltScene visual) {
            this.localToken = localToken;
            this.accepted = accepted;
            this.media = media;
            this.clock = new Rac1GoldBoltStageClock(accepted.startTick(), receiptAge);
            this.receiptAge = receiptAge;
            this.visual = visual;
        }

        Rac1GoldBoltScene.Sample sample(float seconds, boolean slim) {
            if (sample == null || sample.seconds() != seconds || this.slim != slim) {
                sample = visual.sample(seconds, slim);
                this.slim = slim;
            }
            return sample;
        }
    }

    private Rac1GoldBoltClient() {}

    public static void install() {
        GoldBoltClientSync.install(() -> Minecraft.getInstance().player,
                Rac1GoldBoltClient::acquired, Rac1GoldBoltClient::ended);
    }

    private static void acquired(Player receiver, Rac1GoldBoltNetwork.PickupFeedback packet) {
        long now = System.nanoTime();
        var mc = Minecraft.getInstance();
        updateContext(mc);
        if (receiver != actor || !validActor()) return;
        if (packet.stage() == null) {
            PLAYBACK.showBanner(now);
        } else if (PLAYBACK.acceptStage(packet.stage().token())) {
            beginStage(packet.stage(), now);
        }
    }

    private static void ended(Player receiver, Rac1GoldBoltNetwork.StageEnded packet) {
        updateContext(Minecraft.getInstance());
        if (receiver != actor || !validActor()) return;
        PLAYBACK.endStage(packet.token());
        if (stage != null && stage.accepted.token() == packet.token()) {
            retireStage(true, System.nanoTime());
        }
    }

    /** Absolute trusted Gold count for the current client actor, or empty before confirmation. */
    public static OptionalLong trustedCount() {
        var mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && mc.player.level() == mc.level && mc.getConnection() != null
                && mc.player.isAlive() && !mc.player.isSpectator() ? GoldBoltClientSync.count() : OptionalLong.empty();
    }

    static Rac1GoldBoltArt art() {
        Art art = pollArt();
        return art == null ? null : art.bolt;
    }

    private static Art pollArt() {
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
            if (stage != null && stage.media != null) retireStage(validActor(), System.nanoTime());
        }
        if (pending != null && pending.isDone()) {
            try {
                Art loaded = pending.join();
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
                    var level = Rac1LevelAssets.load(lease, 1);
                    var bolt = Rac1GoldBoltArt.read(level);
                    Rac1GoldBoltHeroRig hero;
                    try {
                        hero = Rac1GoldBoltHeroRig.read(level);
                    } catch (AssetFormatException unavailable) {
                        hero = null; // An unsupported hero rig does not retire ordinary idle bolt art.
                    }
                    lease.checkValid();
                    return new Art(bolt, hero);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return ready;
    }

    static Moment moment(LivingEntity receiver, float partial) {
        var mc = Minecraft.getInstance();
        if (receiver == null || receiver != mc.player) return null;
        updateContext(mc);
        if (stage == null || stage.visual == null) return null;
        pollArt();
        if (stage == null) return null;
        if (!localStagePresent(stage)) {
            retireStage(validActor(), System.nanoTime());
            return null;
        }
        float age = stage.clock.age(world.getGameTime(), partial);
        var visual = stage.visual;
        if (age >= visual.art().endSeconds() * 20) return null;
        var sample = stage.sample(age / 20, Rac1GoldBoltPlayerRendering.slim(actor));
        float entry = stage.receiptAge == 0 ? 1 : Math.clamp((age - stage.receiptAge) / 3, 0, 1);
        float weight = sample.weight() * entry * entry * (3 - 2 * entry);
        return new Moment(visual, sample, weight, partial);
    }

    private static void beginStage(Rac1GoldBoltNetwork.StagedPickup accepted, long now) {
        advance(now);
        if (stage != null) {
            PLAYBACK.showBanner(now);
            return;
        }
        int age = Rac1GoldBoltStageClock.ageAtReceipt(accepted.startTick(), world.getGameTime());
        if (age >= Rac1GoldBoltNetwork.STAGE_TICKS) {
            PLAYBACK.showBanner(now);
            return;
        }
        Art art = pollArt();
        Rac1GoldBoltScene visual = null;
        if (loaded(accepted.pos()) && art != null && art.hero != null
                && age < art.bolt.endSeconds() * 20 - 3
                && Rac1GoldBoltRendering.textures(art.bolt)) {
            visual = Rac1GoldBoltScene.at(accepted.pos(), accepted.incarnation(), accepted.feet(),
                    accepted.yaw(), accepted.startTick(), art.bolt, art.hero);
        }
        stage = new Stage(++localToken, accepted, requested, age, visual);
        if (!localStagePresent(stage)) {
            retireStage(true, now);
            return;
        }
        if (visual == null) acknowledge(stage, now);
        if (stage.media != null) Rac1GoldBoltAudio.startForScene(stage.localToken, age, accepted.cueSeed(), now);
    }

    private static boolean localStagePresent(Stage active) {
        return validActor() && !actor.isPassenger() && !actor.isSleeping()
                && actor.position().distanceToSqr(active.accepted.feet()) <= 1.0 && loaded(active.accepted.pos());
    }

    private static void acknowledge(Stage active, long now) {
        if (active.acknowledged) return;
        active.acknowledged = true;
        PLAYBACK.showBanner(now);
    }

    private static void advance(long now) {
        var playing = stage;
        if (playing == null) return;
        if (!localStagePresent(playing)) {
            retireStage(validActor(), now);
            return;
        }
        float age = playing.clock.age(world.getGameTime(), 0);
        if (age >= Rac1GoldBoltNetwork.STAGE_TICKS) {
            retireStage(true, now);
            return;
        }
        if (playing.visual == null || playing.acknowledged) return;
        float end = playing.visual.art().endSeconds();
        if (age < end * 20) return;
        acknowledge(playing, now);
        // A frame/tick stalled across the tail can acknowledge quietly, without replaying the spark.
        if (age > end * 20 + 4) return;
        var sample = playing.sample(end, Rac1GoldBoltPlayerRendering.slim(actor));
        var at = playing.visual.bolt(sample, actor.getScale()).center();
        if (!loaded(BlockPos.containing(at))) return;
        removeGlint();
        glint = Minecraft.getInstance().particleEngine.createParticle(ParticleTypes.ELECTRIC_SPARK,
                at.x, at.y, at.z, 0, 0.06, 0);
    }

    static boolean loaded(BlockPos site) {
        return world != null && world.getChunkSource().getChunk(
                SectionPos.blockToSectionCoord(site.getX()),
                SectionPos.blockToSectionCoord(site.getZ()), false) != null;
    }

    private static void updateContext(Minecraft mc) {
        var liveConnection = mc.getConnection();
        if (liveConnection != null && liveConnection != connection) {
            retireStage(false, 0);
            PLAYBACK.disconnect();
            connection = liveConnection;
        }
        if (world != mc.level || actor != mc.player) {
            retireStage(false, 0);
            PLAYBACK.clearBanner();
            world = mc.level;
            actor = mc.player;
        }
        if (stage != null && !validActor()) {
            retireStage(false, 0);
            PLAYBACK.clearBanner();
        }
    }

    private static boolean validActor() {
        return world != null && actor != null && actor.level() == world && actor.isAlive() && !actor.isSpectator();
    }

    private static void removeGlint() {
        if (glint != null) glint.remove();
        glint = null;
    }

    private static void retireStage(boolean acknowledge, long now) {
        var retired = stage;
        stage = null;
        if (retired != null) {
            Rac1GoldBoltAudio.stopForScene(retired.localToken);
            if (acknowledge) acknowledge(retired, now);
        }
        removeGlint();
    }

    public static void reload() {
        resources++;
        retireStage(validActor(), System.nanoTime());
        ready = null;
        Rac1GoldBoltRendering.releaseTextures();
        Rac1GoldBoltPlayerRendering.reload();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        updateContext(mc);
        if (mc.level != null) pollArt();
        advance(System.nanoTime());
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        retireStage(false, 0);
        PLAYBACK.disconnect();
        GoldBoltClientSync.clear();
        actor = null;
        world = null;
        connection = null;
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
        if (!validActor() || !PLAYBACK.banner(System.nanoTime()) || mc.options.hideGui) return;
        var graphics = event.getGuiGraphics();
        graphics.drawCenteredString(mc.font, ACQUIRED, graphics.guiWidth() / 2,
                Math.max(4, graphics.guiHeight() / 2 - 36), 0xFFFFD75E);
    }
}
