package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.gameplay.gold.GoldBoltClientSync;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldBoltClient {
    private static final Rac1GoldBoltPlayback PLAYBACK = new Rac1GoldBoltPlayback();
    private static final Rac1GoldBoltObservers<RemotePlayer> OBSERVERS = new Rac1GoldBoltObservers<>();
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

    record Moment(Rac1GoldBoltScene scene, Rac1GoldBoltScene.Sample sample, float weight, float partial,
                  boolean boltInFlight) {
        Rac1GoldBoltPose.Pose pose() {
            return sample.pose();
        }
    }

    private record Art(Rac1GoldBoltArt bolt, Rac1GoldBoltHeroRig hero) {}
    private record Request(Path path, String key, long generation, long resources) {}

    private static final class Stage {
        final long localToken;
        final Rac1GoldBoltNetwork.StagedPickup accepted;
        final Rac1GoldBoltStageClock clock;
        final int receiptAge;
        final Rac1GoldBoltCamera.Lease camera;
        Request media;
        Rac1GoldBoltScene visual;
        boolean acknowledged;
        private Rac1GoldBoltScene.Sample sample;
        private boolean slim;

        Stage(long localToken, Rac1GoldBoltNetwork.StagedPickup accepted, Request media, int receiptAge,
              Rac1GoldBoltScene visual, CameraType perspective) {
            this.localToken = localToken;
            this.accepted = accepted;
            this.media = media;
            this.clock = new Rac1GoldBoltStageClock(accepted.startTick(), receiptAge);
            this.receiptAge = receiptAge;
            this.visual = visual;
            this.camera = new Rac1GoldBoltCamera.Lease(perspective);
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
        Rac1GoldBoltObserverNetwork.install(Rac1GoldBoltClient::observerStart, Rac1GoldBoltClient::observerEnd);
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

    private static void observerStart(Player receiver, Rac1GoldBoltObserverNetwork.Start packet) {
        updateContext(Minecraft.getInstance());
        if (receiver != actor || connection == null || world == null || receiver.level() != world) return;
        if (world.getEntity(packet.key().entityId()) instanceof RemotePlayer remote && liveRemote(remote)) {
            OBSERVERS.start(remote, world.dimension().location(), remote.getId(), remote.getUUID(),
                    packet, world.getGameTime());
        }
    }

    private static void observerEnd(Player receiver, Rac1GoldBoltObserverNetwork.End packet) {
        updateContext(Minecraft.getInstance());
        if (receiver == actor && connection != null && world != null && receiver.level() == world) {
            OBSERVERS.end(packet.key());
        }
    }

    private static boolean liveRemote(RemotePlayer player) {
        return world != null && player.level() == world && world.getEntity(player.getId()) == player
                && !player.isRemoved() && player.isAlive() && !player.isSpectator();
    }

    /** Trusted Gold Bolt wallet count for the current client actor, or empty before confirmation. */
    public static OptionalLong trustedCount() {
        var mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && mc.player.level() == mc.level && mc.getConnection() != null
                && mc.player.isAlive() && !mc.player.isSpectator() ? GoldBoltClientSync.walletCount() : OptionalLong.empty();
    }

    static Rac1GoldBoltArt art() {
        Art art = pollArt();
        return art == null ? null : art.bolt;
    }

    /** Read-ready only: a HUD render cannot start an import or retire a ceremony. */
    static Rac1GoldBoltArt readyHudArt() {
        return ready != null && Objects.equals(requested, artRequest()) ? ready.bolt : null;
    }

    private static Request artRequest() {
        var media = RacMcClient.media();
        var assets = RacMcClient.assets();
        var cache = assets.isReady() ? assets.content().orElse(null) : null;
        var path = media.configuredPath().orElse(null);
        return path == null || cache == null || !media.isReady() || media.isChecking()
                ? null : new Request(path, cache.discKey(), media.generation(), resources);
    }

    private static Art pollArt() {
        var current = artRequest();
        if (!Objects.equals(current, requested)) {
            requested = current;
            ready = null;
            attempted = null;
            Rac1GoldBoltRendering.releaseTextures();
            if (stage != null && stage.media != null) retirePresentation(stage, validActor(), System.nanoTime());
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
            var media = RacMcClient.media();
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
        if (stage.visual == null) return null;
        if (!loaded(stage.accepted.pos())) {
            retirePresentation(stage, true, System.nanoTime());
            return null;
        }
        float age = stage.clock.age(world.getGameTime(), partial);
        var visual = stage.visual;
        float finish = visual.art().endSeconds();
        var sample = stage.sample(Math.min(age / 20, finish), Rac1GoldBoltPlayerRendering.slim(actor));
        float entry = stage.receiptAge == 0 ? 1 : Math.clamp((age - stage.receiptAge) / 3, 0, 1);
        float weight = sample.weight() * entry * entry * (3 - 2 * entry);
        return new Moment(visual, sample, weight, partial, age < finish * 20);
    }

    static Moment worldMoment(LivingEntity receiver, float partial) {
        if (!(receiver instanceof RemotePlayer remote)) return moment(receiver, partial);
        updateContext(Minecraft.getInstance());
        var view = OBSERVERS.get(remote.getId(), remote);
        return view == null || !liveRemote(remote) ? null : observerMoment(view, partial);
    }

    static void observedMoments(float partial, BiConsumer<RemotePlayer, Moment> draw) {
        updateContext(Minecraft.getInstance());
        if (actor == null) return;
        for (var view : OBSERVERS.views()) {
            if (!liveRemote(view.actor) || view.actor.isInvisibleTo(actor)) continue;
            var moment = observerMoment(view, partial);
            if (moment != null) draw.accept(view.actor, moment);
        }
    }

    private static Moment observerMoment(Rac1GoldBoltObservers.View<RemotePlayer> view, float partial) {
        var art = ready;
        if (art == null || art.hero == null || !Objects.equals(requested, artRequest())
                || !Rac1GoldBoltRendering.textures(art.bolt)) return null;
        return view.moment(world.getGameTime(), partial, Rac1GoldBoltPlayerRendering.slim(view.actor),
                art.bolt, art.hero);
    }

    private static void beginStage(Rac1GoldBoltNetwork.StagedPickup accepted, long now) {
        // A newer server stage supersedes an old local timer; immediate awards never get here.
        if (stage != null) retireStage(true, now);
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
            visual = Rac1GoldBoltScene.at(accepted.dimension(), accepted.pos(), accepted.incarnation(), accepted.feet(),
                    accepted.yaw(), accepted.startTick(), art.bolt, art.hero);
        }
        var mc = Minecraft.getInstance();
        stage = new Stage(++localToken, accepted, requested, age, visual, mc.options.getCameraType());
        if (!movementLocked(actor)) return;
        pinFeet(actor);
        if (visual == null) acknowledge(stage, now);
        if (stage.media != null && loaded(accepted.pos())) {
            Rac1GoldBoltAudio.startForScene(stage.localToken, age, accepted.cueSeed(), now);
        }
        updateCamera(mc, stage);
    }

    public static boolean movementLocked(LocalPlayer player) {
        if (stage == null || player != actor) return false;
        updateContext(Minecraft.getInstance());
        return stage != null;
    }

    public static void clearInput(Input input) {
        input.leftImpulse = input.forwardImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
    }

    @SubscribeEvent
    public static void beforeMove(PlayerTickEvent.Pre event) {
        if (event.getEntity() instanceof LocalPlayer player && movementLocked(player)) pinFeet(player);
    }

    @SubscribeEvent
    public static void afterMove(PlayerTickEvent.Post event) {
        // Player.tick posts before LocalPlayer sends the native move/look packet.
        if (event.getEntity() instanceof LocalPlayer player && movementLocked(player)) pinFeet(player);
    }

    private static void pinFeet(LocalPlayer player) {
        Vec3 feet = stage.accepted.feet();
        if (!feet.equals(player.position())) {
            player.setPos(feet.x, feet.y, feet.z);
        }
        player.xOld = player.xo = feet.x;
        player.yOld = player.yo = feet.y;
        player.zOld = player.zo = feet.z;
        if (!player.onGround()) player.setOnGround(true); // The accepted server anchor is supported.
        player.setDeltaMovement(Vec3.ZERO);
        player.setSprinting(false);
    }

    public static void serverPositionApplied(ClientPacketListener source) {
        if (source != connection || !movementLocked(actor)) return;
        // Local prediction is never evidence of a teleport. Check only a position
        // already resolved and acknowledged by the native server-packet handler.
        if (sameAnchor(stage.accepted.feet(), actor.position())) pinFeet(actor);
        else retireStage(false, 0);
    }

    static boolean sameAnchor(Vec3 accepted, Vec3 corrected) {
        return accepted.distanceToSqr(corrected) <= 1.0 / (256 * 256);
    }

    public static void perspectiveChanged(Options options, CameraType next) {
        if (stage != null && options == Minecraft.getInstance().options) {
            stage.camera.changed(options.getCameraType(), next);
        }
    }

    static float frontCameraYaw(Entity viewer) {
        var mc = Minecraft.getInstance();
        if (viewer != actor || !movementLocked(actor) || stage.visual == null
                || !stage.camera.owns(mc.options.getCameraType())) return Float.NaN;
        return stage.visual.bodyYaw();
    }

    private static void updateCamera(Minecraft mc, Stage active) {
        if (active.visual == null) return;
        if (mc.getCameraEntity() != actor || actor.isInvisible()) {
            active.camera.release(mc.options.getCameraType(), type -> Rac1GoldBoltCamera.perspective(mc, type));
            return;
        }
        boolean canEnter = mc.isWindowActive() && mc.screen == null
                && active.clock.age(world.getGameTime(), 0) < active.visual.rig().endSeconds() * 20;
        active.camera.enter(mc.options.getCameraType(), canEnter, type -> Rac1GoldBoltCamera.perspective(mc, type));
    }

    private static void acknowledge(Stage active, long now) {
        if (active.acknowledged) return;
        active.acknowledged = true;
        PLAYBACK.showBanner(now);
    }

    private static void advance(long now) {
        var playing = stage;
        if (playing == null) return;
        float age = playing.clock.age(world.getGameTime(), 0);
        if (playing.clock.timedOut()) {
            retireStage(true, now);
            return;
        }
        if (!loaded(playing.accepted.pos())) retirePresentation(playing, true, now);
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
        if (liveConnection != connection) {
            retireStage(false, 0);
            PLAYBACK.disconnect();
            OBSERVERS.clear();
            connection = liveConnection;
        }
        if (world != mc.level || actor != mc.player) {
            retireStage(false, 0);
            PLAYBACK.clearBanner();
            OBSERVERS.clear();
            world = mc.level;
            actor = mc.player;
        }
        if (stage != null && (!validActor() || actor.isPassenger() || actor.isSleeping())) {
            retireStage(false, 0);
            PLAYBACK.clearBanner();
        }
    }

    private static boolean validActor() {
        return connection != null && world != null && actor != null && actor.level() == world
                && actor.isAlive() && !actor.isRemoved() && !actor.isSpectator();
    }

    private static void removeGlint() {
        if (glint != null) glint.remove();
        glint = null;
    }

    private static void retireStage(boolean acknowledge, long now) {
        var retired = stage;
        stage = null;
        if (retired != null) retirePresentation(retired, acknowledge, now);
    }

    private static void retirePresentation(Stage active, boolean acknowledge, long now) {
        var mc = Minecraft.getInstance();
        active.camera.release(mc.options.getCameraType(), type -> Rac1GoldBoltCamera.perspective(mc, type));
        Rac1GoldBoltAudio.stopForScene(active.localToken);
        active.visual = null;
        active.sample = null;
        active.media = null;
        if (acknowledge) acknowledge(active, now);
        removeGlint();
    }

    public static void reload() {
        resources++;
        if (stage != null) retirePresentation(stage, validActor(), System.nanoTime());
        ready = null;
        Rac1GoldBoltRendering.releaseTextures();
        Rac1GoldBoltPlayerRendering.reload();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        updateContext(mc);
        if (mc.level != null) pollArt();
        if (world != null) {
            OBSERVERS.tick(Rac1GoldBoltClient::liveRemote, world.getGameTime(),
                    !mc.isPaused() && world.tickRateManager().runsNormally());
        }
        if (stage != null && !mc.isPaused() && world.tickRateManager().runsNormally()) stage.clock.tick();
        advance(System.nanoTime());
        if (stage != null) updateCamera(mc, stage);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        retireStage(false, 0);
        PLAYBACK.disconnect();
        GoldBoltClientSync.clear();
        OBSERVERS.clear();
        actor = null;
        world = null;
        connection = null;
        reload();
    }

    @SubscribeEvent
    public static void shutdown(GameShuttingDownEvent event) {
        retireStage(false, 0);
        OBSERVERS.clear();
        reload();
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel() == world && event.getEntity() instanceof RemotePlayer remote) {
            OBSERVERS.remove(remote.getId(), remote);
        }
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
