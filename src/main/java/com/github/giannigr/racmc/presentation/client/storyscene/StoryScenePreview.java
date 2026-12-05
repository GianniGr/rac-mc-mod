package com.github.giannigr.racmc.presentation.client.storyscene;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.NovalisArrivalScene;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.presentation.level.NovalisLevelDisplay;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.lwjgl.glfw.GLFW;

/** Developer-only deliberate F9 preview, with no server packet or story trigger. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class StoryScenePreview {
    public enum OpenResult { OPENED, DISABLED, NO_LOCAL_VIEW, MEDIA_UNAVAILABLE }
    public record View(Vec3 eye, float yaw, float pitch, float roll, double verticalFov) {}
    private static final double LANDING_RADIUS = 12;
    private static StorySceneScreen owned;

    private StoryScenePreview() {}

    public static OpenResult openNovalis() {
        if (FMLEnvironment.production || !Boolean.getBoolean("racmc.storyScenePreview")) return OpenResult.DISABLED;
        var client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (!client.isSameThread() || client.screen != null || client.getOverlay() != null
                || !client.isWindowActive() || client.level == null || client.getConnection() == null
                || !hasControl(client, player) || !client.level.dimension().equals(NovalisLevel.LEVEL)
                || player.distanceToSqr(NovalisLevel.WORLD_ORIGIN) > LANDING_RADIUS * LANDING_RADIUS) {
            return OpenResult.NO_LOCAL_VIEW;
        }
        var media = RacMcClient.media();
        long generation = media.generation();
        if (!RacMcClient.allowsWorldEntry() || !media.isReady() || media.isChecking()
                || NovalisLevelDisplay.status(client.level, generation) != NovalisLevelDisplay.Status.READY) {
            return OpenResult.MEDIA_UNAVAILABLE;
        }
        var screen = new StorySceneScreen(client, media, generation, NovalisArrivalScene::forRevision);
        client.setScreen(screen);
        if (client.screen != screen) return OpenResult.NO_LOCAL_VIEW;
        owned = screen;
        return OpenResult.OPENED;
    }

    static boolean hasControl(Minecraft client, LocalPlayer player) {
        return player != null && client.getCameraEntity() == player && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && !player.isPassenger() && !player.isSleeping()
                && !Rac1GoldBoltClient.movementLocked(player);
    }

    private static StorySceneScreen active() {
        return owned != null && owned.current() ? owned : null;
    }

    /** Read solely from the main camera's frame; this never changes the camera entity or player. */
    public static View view(Camera camera) {
        var screen = active();
        return screen != null && camera == Minecraft.getInstance().gameRenderer.getMainCamera() ? screen.view() : null;
    }

    /** Freeze immediately on loss; advance resumes on the first frame that can show the frozen tick. */
    public static void focusChanged(Minecraft client, boolean focused) {
        var screen = owned;
        if (focused || screen == null) return;
        long now = System.nanoTime();
        if (client.isSameThread()) {
            screen.focus(false, now);
        } else {
            client.execute(() -> screen.focus(false, now));
        }
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (event.getKey() == GLFW.GLFW_KEY_F9 && event.getAction() == GLFW.GLFW_PRESS) openNovalis();
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        var screen = previewScreen();
        if (screen != null) screen.advance();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var screen = previewScreen();
        if (screen != null) screen.maintain();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void movement(MovementInputUpdateEvent event) {
        if (active() == null || event.getEntity() != Minecraft.getInstance().player) return;
        var input = event.getInput();
        input.leftImpulse = input.forwardImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interaction(InputEvent.InteractionKeyMappingTriggered event) {
        if (active() == null) return;
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void hud(RenderGuiEvent.Pre event) {
        if (active() != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void fov(ViewportEvent.ComputeFov event) {
        View view = view(event.getCamera());
        if (view != null) event.setFOV(view.verticalFov());
    }

    @SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var screen = active();
        if (screen != null) screen.drawActors(event);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { close(); }

    @SubscribeEvent
    public static void shutdown(GameShuttingDownEvent event) { close(); }

    private static void close() {
        var screen = previewScreen();
        if (screen != null) screen.removed();
    }

    static void released(StorySceneScreen screen) {
        if (owned == screen) owned = null;
    }

    private static StorySceneScreen previewScreen() {
        // A NeoForge GUI layer can cover a screen without calling removed(), and can uncover it later.
        if (owned != null) return owned;
        return Minecraft.getInstance().screen instanceof StorySceneScreen screen ? screen : null;
    }
}
