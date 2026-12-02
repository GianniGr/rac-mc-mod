package com.github.giannigr.racmc.client.race;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.race.RaceNetwork;
import com.github.giannigr.racmc.race.RaceScene;
import com.github.giannigr.racmc.race.RaceView;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class RaceClient {
    private static ClientLevel world;
    private static LocalPlayer owner;
    private static RaceView view;
    private static int age;
    private static RaceScene previousScene;
    private static RaceScene scene;
    private static long sceneSequence;
    private static int sceneAge;

    private RaceClient() {}

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {}

        @SubscribeEvent
        public static void initialize(FMLClientSetupEvent event) {
            RaceNetwork.installClient(RaceClient::accept, RaceClient::observe);
        }

        @SubscribeEvent
        public static void reload(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) resources -> RivalPresentation.reset());
        }

        @SubscribeEvent
        public static void registerHud(RegisterGuiLayersEvent event) {
            event.registerAboveAll(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "race"),
                    (graphics, delta) -> drawHud(graphics));
        }
    }

    private static void accept(Player recipient, RaceView frame) {
        var client = Minecraft.getInstance();
        sync(client);
        if (recipient != owner || world == null || !world.dimension().location().equals(frame.dimension())) return;
        if (frame.phase() == RaceView.Phase.CLOSED) {
            if (view != null && view.raceId().equals(frame.raceId())) view = null;
            return;
        }
        view = frame;
        age = 0;
    }

    private static void observe(Player recipient, RaceScene frame) {
        sync(Minecraft.getInstance());
        if (recipient != owner || world == null || !world.dimension().location().equals(frame.dimension())
                || frame.sequence() <= sceneSequence) return;
        sceneSequence = frame.sequence();
        previousScene = scene != null && scene.raceId().equals(frame.raceId())
                && scene.gameTick() + 1 == frame.gameTick() ? scene : null;
        scene = frame.racers().isEmpty() ? null : frame;
        sceneAge = 0;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        sync(client);
        if (view != null && ++age > (view.phase() == RaceView.Phase.RESULT ? 240 : 20)) view = null;
        if (scene != null && ++sceneAge > 20) scene = previousScene = null;
        RivalPresentation.tick(scene != null && scene.racers().stream().anyMatch(RaceScene.Racer::rival));
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        var client = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || client.level != world || client.player != owner || world == null || scene == null) return;
        RivalPresentation.render(event, world, previousScene, scene);
    }

    private static void sync(Minecraft client) {
        if (client.level != world || client.player != owner) {
            view = null;
            scene = previousScene = null;
            sceneSequence = 0;
            RivalPresentation.reset();
            world = client.level;
            owner = client.player;
        }
    }

    private static void drawHud(GuiGraphics graphics) {
        var client = Minecraft.getInstance();
        sync(client);
        if (view == null || client.options.hideGui || client.screen != null) return;
        var font = client.font;
        int center = graphics.guiWidth() / 2;
        if (view.phase() == RaceView.Phase.COUNTDOWN || (view.milliseconds() < 750 && view.phase() == RaceView.Phase.RACING)) {
            Component cue = view.countdown() > 0 ? Component.literal(Integer.toString(view.countdown()))
                    : Component.translatable("hud.racmc.race.go");
            graphics.drawCenteredString(font, cue, center, graphics.guiHeight() / 3, 0xffe78e);
        }

        int y = 8;
        var time = Component.translatable("hud.racmc.race.time", time(view.milliseconds()));
        var place = Component.translatable("hud.racmc.race.place", view.place(), view.field());
        var lap = Component.translatable("hud.racmc.race.lap", view.lap(), view.laps());
        int width = Math.max(font.width(time), Math.max(font.width(place), font.width(lap)));
        graphics.fill(4, y - 3, 12 + width, y + 3 * font.lineHeight, 0x9b13191d);
        graphics.drawString(font, place, 8, y, 0xffe78e);
        graphics.drawString(font, lap, 8, y + font.lineHeight, 0xffffff);
        graphics.drawString(font, time, 8, y + 2 * font.lineHeight, 0xffffff);

        if (view.phase() == RaceView.Phase.RESULT) {
            int summit = graphics.guiHeight() / 3;
            var result = Component.translatable("hud.racmc.race.result", view.place(), view.field(),
                    time(view.milliseconds()));
            graphics.drawCenteredString(font, result, center, summit, 0xffe78e);
            int detail = summit + font.lineHeight + 4;
            if (view.prize() != RaceView.Prize.NONE) {
                var prize = Component.translatable(view.prize() == RaceView.Prize.PAID
                        ? "hud.racmc.race.prize" : "hud.racmc.race.prize_pending", view.bolts());
                graphics.drawCenteredString(font, prize, center, detail, 0xffe78e);
                detail += font.lineHeight + 4;
            }
            graphics.drawCenteredString(font, Component.translatable(view.hostOrigin()
                            ? "hud.racmc.race.retry_host" : "hud.racmc.race.retry"),
                    center, detail, 0xffffff);
        } else if (view.phase() == RaceView.Phase.RECOVERING || view.warning() != RaceView.Warning.NONE) {
            String warning = view.phase() == RaceView.Phase.RECOVERING ? "recovering"
                    : view.warning().name().toLowerCase(Locale.ROOT);
            graphics.drawCenteredString(font, Component.translatable("hud.racmc.race." + warning),
                    center, graphics.guiHeight() / 3, 0xff7c63);
        }
    }

    private static String time(int milliseconds) {
        return String.format(Locale.ROOT, "%d:%02d.%02d", milliseconds / 60000,
                milliseconds / 1000 % 60, milliseconds / 10 % 100);
    }
}
