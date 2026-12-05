package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.level.NovalisLevelDisplay;
import com.github.giannigr.racmc.presentation.level.Rac1LevelDisplay;
import com.github.giannigr.racmc.presentation.client.shipmap.media.GalacticMapSound;
import com.github.giannigr.racmc.presentation.client.storyscene.StorySceneAudio;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Presentation;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Non-pausing local presentation. This screen alone owns the preparation, renderer and voices. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class ShipTravelScreen extends Screen {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShipTravelScreen.class);
    private static final long LOAD_TIMEOUT = TimeUnit.SECONDS.toNanos(20);
    private static final long HANDOFF_TIMEOUT = TimeUnit.SECONDS.toNanos(40);
    private static final long REVEAL_NANOS = TimeUnit.MILLISECONDS.toNanos(200);
    private static final String TRAVEL = "screen.racmc.ship_travel.";
    private final Minecraft client;
    private final ClientLevel level;
    private final ClientPacketListener connection;
    private final ShipTravelLoad.Selection selection;
    private final int language;
    private final ShipTravelPreview.Mode mode;
    private final int shipClass;
    private final LocalPlayer departingPlayer;
    private final ShipTravelProgress trip;
    private final BooleanSupplier ownsPilot;
    private final long acceptedAt;
    private final List<ShipTravelCue> voices = new ArrayList<>(3);
    private final Consumer<GameShuttingDownEvent> shutdownListener = this::shutdown;

    private ShipTravelLoad<ShipTravelMedia> loading;
    private ShipTravelMedia media;
    private ShipTravelScene scene;
    private ShipTravelClock clock;
    private StorySceneAudio mix;
    private GalacticMapSound blastOff;
    private ClientLevel target;
    private long revealStarted;
    private long loadStarted;
    private boolean listeningForShutdown;
    private boolean closed;
    private String failure;

    ShipTravelScreen(Minecraft client, ShipTravelLoad.Selection selection, String locale,
                     ShipTravelPreview.Mode mode, int shipClass) {
        this(client, selection, locale, mode, shipClass, null, null);
    }

    private ShipTravelScreen(Minecraft client, ShipTravelLoad.Selection selection, String locale,
                             ShipTravelPreview.Mode mode, int shipClass, Status accepted,
                             BooleanSupplier ownsPilot) {
        super(accepted == null ? Component.literal("Novalis flight preview")
                : Component.translatable(TRAVEL + "to_" + accepted.route().getPath()));
        this.client = client;
        this.level = client.level;
        this.connection = client.getConnection();
        this.departingPlayer = client.player;
        this.selection = selection;
        this.language = gameLanguage(locale);
        this.mode = mode;
        this.shipClass = shipClass;
        this.trip = accepted == null ? null : new ShipTravelProgress(accepted);
        this.ownsPilot = ownsPilot;
        this.acceptedAt = System.nanoTime();
    }

    public static boolean openAccepted(Minecraft client, Status accepted, ShipTravelPreparation preparation,
                                       Rac1AudioCatalog.Clip confirmation, BooleanSupplier ownsPilot) {
        if (accepted.stage() != Stage.ACCEPTED || !ShipTravelNetwork.supportsRoute(accepted.route())
                || accepted.failure() != Failure.NONE || confirmation == null
                || !RacMcClient.allowsWorldEntry() || !ownsPilot.getAsBoolean()) return false;
        var prepared = preparation.take();
        if (prepared == null) return false;
        var screen = new ShipTravelScreen(client, preparation.selection(), client.getLanguageManager().getSelected(),
                ShipTravelPreview.Mode.ORDINARY, 531, accepted, ownsPilot);
        screen.media = prepared;
        screen.blastOff = new GalacticMapSound(confirmation);
        client.setScreen(screen);
        if (client.screen != screen) {
            screen.release();
            return false;
        }
        return true;
    }

    /** Called only by the common payload sink, with the packet's actual connection. */
    public static void receive(Status status, Connection packetConnection) {
        var client = Minecraft.getInstance();
        if (!(client.screen instanceof ShipTravelScreen screen) || screen.trip == null
                || screen.closed || !screen.connected() || screen.connection.getConnection() != packetConnection) return;
        if (status.stage() == Stage.ARRIVED && !screen.inTarget()) return;
        if (screen.trip.receive(status) && !screen.trip.arrived()) {
            screen.notifyFlight("cancelled");
            screen.onClose();
        }
    }

    /** Keep black during both native loading screens. The native level-load manager still runs. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void keepBlackAcrossHandoff(ScreenEvent.Opening event) {
        if (event.getCurrentScreen() instanceof ShipTravelScreen screen && screen.trip != null
                && screen.trip.finalBlack() && event.getNewScreen() instanceof ReceivingLevelScreen
                && screen.ownsPresentation() && screen.observeTarget()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (Minecraft.getInstance().screen instanceof ShipTravelScreen screen) screen.removed();
    }

    static int gameLanguage(String locale) {
        return switch (locale.toLowerCase(Locale.ROOT).split("[_-]", 2)[0]) {
            case "fr" -> 2;
            case "de" -> 3;
            case "es" -> 4;
            case "it" -> 5;
            default -> 0;
        };
    }

    @Override protected void init() {
        if (closed || loading != null || scene != null || failure != null) return;
        if (trip != null) {
            if (trip.finalBlack() || listeningForShutdown) return;
            NeoForge.EVENT_BUS.addListener(GameShuttingDownEvent.class, shutdownListener);
            listeningForShutdown = true;
            return;
        }
        int requestedLanguage = language;
        try {
            loadStarted = System.nanoTime();
            loading = new ShipTravelLoad<>(RacMcClient.media(), selection,
                    lease -> ShipTravelMedia.load(lease, requestedLanguage));
            NeoForge.EVENT_BUS.addListener(GameShuttingDownEvent.class, shutdownListener);
            listeningForShutdown = true;
        } catch (RejectedExecutionException busy) {
            failed("The previous flight import is still finishing.", busy);
        }
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    @Override public boolean shouldCloseOnEsc() {
        return trip == null || target == null;
    }

    private boolean connected() {
        return client.getConnection() == connection && connection.getConnection().isConnected();
    }

    private boolean observeTarget() {
        if (!connected()) return false;
        var levelOnWire = connection.getLevel();
        if (levelOnWire == null || !isArrivalDimension(trip.route(), levelOnWire.dimension())) return false;
        if (target == null) target = levelOnWire;
        return target == levelOnWire;
    }

    static boolean isArrivalDimension(ResourceLocation route, ResourceKey<Level> dimension) {
        if (ShipTravelNetwork.ARIDIA.equals(route)) return AridiaLevel.KEY.equals(dimension);
        if (ShipTravelNetwork.RILGAR.equals(route)) return RilgarRaceCourse.LEVEL.equals(dimension);
        return ShipTravelNetwork.supportsRoute(route) && route.equals(dimension.location());
    }

    private boolean inTarget() {
        return trip.finalBlack() && client.level != level && observeTarget() && client.level == target;
    }

    static boolean focusAllowsPlayback(boolean windowActive, ShipTravelProgress trip) {
        // An accepted trip keeps the non-pausing screen through playback and arrival.
        return windowActive || trip != null;
    }

    private boolean ownsPresentation() {
        if (closed || client.screen != this || !connected() || !focusAllowsPlayback(client.isWindowActive(), trip)
                || !selection.current(RacMcClient.media()) || mix != null && !mix.current()) {
            return false;
        }
        if (trip == null) return client.level == level;
        if (client.getOverlay() != null || !RacMcClient.allowsWorldEntry()) return false;
        if (client.level != level) return inTarget();
        // After the final black frame, the native mount update may precede the respawn packet.
        return client.player == departingPlayer && departingPlayer.isAlive()
                && (trip.finalBlack() || ownsPilot.getAsBoolean());
    }

    @Override public void tick() {
        if (!ownsPresentation()) onClose();
        else if (trip != null) {
            if (System.nanoTime() - acceptedAt >= HANDOFF_TIMEOUT) {
                notifyFlight("unavailable");
                onClose();
            } else if (trip.arrived()) {
                closeIfUnavailable(arrivalStatus());
            }
        } else if (loading != null && System.nanoTime() - loadStarted >= LOAD_TIMEOUT) {
            failed("The verified flight media did not finish loading.", null);
        }
    }

    @Override public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        if (!ownsPresentation()) {
            onClose();
            return;
        }
        try {
            if (mix == null && failure == null) mix = StorySceneAudio.acquire(client.getSoundManager());
            if (trip != null && trip.finalBlack()) {
                renderHandoff(gui);
                return;
            }
            if (trip != null && scene == null) {
                installScene(media);
                if (scene == null) return;
                blastOff.playCinematic(client.getSoundManager(), mix);
            } else if (loading != null) {
                publishReady();
            }
            if (closed) return;
            if (scene != null) {
                var frame = clock.advance(System.nanoTime(), this::enterTick);
                if (frame == null || !ownsPresentation()) {
                    onClose();
                    return;
                }
                gui.flush();
                scene.render(frame, gui, font);
                if (trip != null && clock.finished()) {
                    send(trip.complete());
                    release();
                }
                return;
            }
        } catch (ExecutionException unavailable) {
            failed("The selected disc flight media could not be prepared.", unavailable.getCause());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            onClose();
            return;
        } catch (IOException | RuntimeException unavailable) {
            failed("The original flight preview could not be drawn.", unavailable);
        }
        gui.fill(0, 0, width, height, 0xff000000);
        String text = failure == null ? "Preparing Novalis flight preview…" : failure + " Esc closes.";
        gui.drawCenteredString(font, text, width / 2, height / 2, 0xffffffff);
    }

    private void publishReady() throws ExecutionException, InterruptedException, IOException {
        var result = loading.takeReady();
        if (result == null) return;
        loading = null;
        if (!ownsPresentation() || result.generation() != selection.generation()) {
            onClose();
            return;
        }
        installScene(result);
        if (scene == null) return;
        LOGGER.info("Ship travel preview {}: class {}, {} Hz, Novalis caption entry {}",
                mode, shipClass, media.ticksPerSecond(), media.arrival(Rac1ArtLevel.NOVALIS).captionEntry());
        if (media.canopyGeometry(shipClass).isEmpty()) {
            LOGGER.info("Ship travel preview: original canopy geometry unavailable for class {}", shipClass);
        }
    }

    private void installScene(ShipTravelMedia result) throws IOException {
        int[] order = mode == ShipTravelPreview.Mode.APPROACH_ONLY
                ? new int[]{ShipTravelMedia.APPROACH}
                : ShipTravelClock.ordinary(ThreadLocalRandom.current());
        int[] lengths = new int[5];
        for (int i = 0; i < lengths.length; i++) lengths[i] = result.variant(i).endTickExclusive();
        var timeline = new ShipTravelClock(result.ticksPerSecond(), lengths, order);
        var destination = trip == null ? Rac1ArtLevel.NOVALIS : arrivalArtLevel(trip.route());
        var prepared = new ShipTravelScene(result, shipClass, destination);
        if (!ownsPresentation()) {
            prepared.close();
            onClose();
            return;
        }
        scene = prepared;
        media = result;
        clock = timeline;
    }

    static Rac1ArtLevel arrivalArtLevel(ResourceLocation route) {
        if (ShipTravelNetwork.NOVALIS.equals(route)) return Rac1ArtLevel.NOVALIS;
        if (ShipTravelNetwork.ARIDIA.equals(route)) return Rac1ArtLevel.ARIDIA;
        if (ShipTravelNetwork.KERWAN.equals(route)) return Rac1ArtLevel.KERWAN;
        if (ShipTravelNetwork.RILGAR.equals(route)) return Rac1ArtLevel.RILGAR_RACE_COURSE;
        throw new IllegalArgumentException("Unsupported ship travel destination: " + route);
    }

    private void renderHandoff(GuiGraphics gui) {
        long now = System.nanoTime();
        var status = trip.arrived() ? arrivalStatus() : NovalisLevelDisplay.Status.PREPARING;
        if (closeIfUnavailable(status)) {
            return;
        }
        boolean exactTarget = inTarget() && client.player != null && client.player.level() == target;
        boolean compiled = exactTarget && client.levelRenderer.isSectionCompiled(client.player.blockPosition());
        if (!canReveal(trip.arrived(), exactTarget, compiled, status)) {
            revealStarted = 0;
        } else if (revealStarted == 0) {
            revealStarted = now;
        }
        int opacity = revealStarted == 0 ? 255
                : Math.max(0, 255 - (int) (255 * (now - revealStarted) / REVEAL_NANOS));
        if (opacity == 0) {
            onClose();
        } else {
            gui.fill(0, 0, width, height, opacity << 24);
        }
    }

    private NovalisLevelDisplay.Status arrivalStatus() {
        return Rac1LevelDisplay.status(target, selection.generation());
    }

    static boolean canReveal(boolean arrived, boolean exactTarget, boolean compiled, NovalisLevelDisplay.Status status) {
        return arrived && exactTarget && compiled && status == NovalisLevelDisplay.Status.READY;
    }

    private boolean closeIfUnavailable(NovalisLevelDisplay.Status status) {
        if (status != NovalisLevelDisplay.Status.UNAVAILABLE && status != NovalisLevelDisplay.Status.STALE) {
            return false;
        }
        notifyFlight("unavailable");
        onClose();
        return true;
    }

    private void enterTick(int variant, int rawTick) {
        scene.enterTick(variant, rawTick);
        var cue = media.variant(variant).cue();
        if (rawTick != cue.rawTick() || !ownsPresentation()) return;
        var sound = new ShipTravelCue(cue.id(), pcm16le(cue.pcm()), cue.sampleRate(), 1);
        voices.add(sound);
        sound.play(client.getSoundManager(), mix);
        if (trip == null) {
            LOGGER.info("Ship travel preview variant {} raw tick {}: cue {} at {} Hz",
                    variant, rawTick, cue.id(), cue.sampleRate());
        }
    }

    static byte[] pcm16le(short[] samples) {
        byte[] pcm = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            pcm[i * 2] = (byte) samples[i];
            pcm[i * 2 + 1] = (byte) (samples[i] >>> 8);
        }
        return pcm;
    }

    private void failed(String reason, Throwable error) {
        // Read failures can include the user's local disc path.
        if (error != null) LOGGER.warn("Original flight presentation failed ({})", error.getClass().getSimpleName());
        if (trip != null) {
            notifyFlight("unavailable");
            onClose();
            return;
        }
        failure = reason;
        try {
            release();
        } finally {
            closeMix();
        }
    }

    @Override public void onClose() {
        removed();
        // Vanilla only re-grabs the mouse while focused. A closed screen no longer draws the flight or black.
        if (client.screen == this && (trip == null || (connected() && client.level != null && client.player != null
                && client.isWindowActive()))) {
            client.setScreen(null);
        }
    }

    @Override public void removed() {
        if (closed) return;
        closed = true;
        if (listeningForShutdown) {
            NeoForge.EVENT_BUS.unregister(shutdownListener);
            listeningForShutdown = false;
        }
        if (trip != null && client.level == level && target == null) send(trip.abort());
        try {
            release();
        } finally {
            closeMix();
        }
    }

    private void send(Presentation reply) {
        if (reply != null && connected() && connection.hasChannel(Presentation.TYPE)) {
            PacketDistributor.sendToServer(reply);
        }
    }

    private void notifyFlight(String message) {
        if (connected() && client.player != null) {
            client.player.displayClientMessage(flightMessage(trip.route(), message), true);
        }
    }

    public static Component flightMessage(ResourceLocation route, String message) {
        String key = ShipTravelNetwork.NOVALIS.equals(route) ? message : route.getPath() + "_" + message;
        return Component.translatable(TRAVEL + key);
    }

    private void shutdown(GameShuttingDownEvent event) {
        if (client.isSameThread()) removed();
    }

    private void closeMix() {
        if (mix != null) {
            mix.close();
            mix = null;
        }
    }

    private void release() {
        if (loading != null) {
            loading.close();
            loading = null;
        }
        if (blastOff != null) {
            var cue = blastOff;
            blastOff = null;
            cue.close();
            try {
                client.getSoundManager().stop(cue);
            } catch (RuntimeException error) {
                LOGGER.warn("Could not stop the original confirmation sound ({})", error.getClass().getSimpleName());
            }
        }
        for (var voice : voices) {
            voice.close();
            try {
                client.getSoundManager().stop(voice);
            } catch (RuntimeException error) {
                LOGGER.warn("Could not stop a ship travel preview voice ({})", error.getClass().getSimpleName());
            }
        }
        voices.clear();
        if (scene != null) {
            var renderer = scene;
            scene = null;
            renderer.close();
        }
        clock = null;
        media = null;
    }
}
