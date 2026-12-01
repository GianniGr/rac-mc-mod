package com.github.giannigr.racmc.ship;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.clank.Rac1HydroHeldKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

final class ShipClient {
    private static final KeyMapping FREE_LOOK =
            ShipPilotInput.freeLookMapping(() -> activeShip(Minecraft.getInstance()) != null);
    private static Rac1TravelShip viewShip;
    private static float viewHullYaw, viewHullPitch;
    private static boolean followAttitude;

    private static Rac1TravelShip activeShip(Minecraft mc) {
        if (mc.player == null || !mc.player.isAlive() || !mc.isWindowActive()
                || mc.screen != null || mc.getOverlay() != null
                || !(mc.player.getVehicle() instanceof Rac1TravelShip ship) || ship.seatSession() == 0
                || ship.accessPhase() != Rac1TravelShip.AccessPhase.PILOTING) return null;
        return ship;
    }

    private static boolean updateMouseMode(Rac1TravelShip ship) {
        boolean vanillaLook = ship != null && (!ship.engineState().inFlight() || Rac1HydroHeldKeys.down(FREE_LOOK, true));
        if (ShipPilotInput.MOUSE.mode(ship, ship == null ? 0 : ship.seatSession(), vanillaLook)) followAttitude = false;
        return ship != null && !vanillaLook;
    }

    static boolean steerMouse(double horizontal, double vertical) {
        updateMouseMode(activeShip(Minecraft.getInstance()));
        return ShipPilotInput.MOUSE.capture(horizontal, vertical);
    }

    private static void sampleControlEvent() {
        var mc = Minecraft.getInstance();
        var ship = activeShip(mc);
        updateMouseMode(ship);
        if (ship != null) {
            var options = mc.options;
            ShipPilotInput.FRAMES.sampleBoost(options.keySprint, Rac1HydroHeldKeys.down(options.keySprint, true),
                    !Rac1HydroHeldKeys.down(options.keyDown, true) && !Rac1HydroHeldKeys.down(options.keyShift, true));
        }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    @SuppressWarnings("removal")
    public static final class Registration {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) {
            event.register(FREE_LOOK);
        }
        @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Rac1Ships.SHIP.get(), TravelShipPlaceholderRenderer::new);
        }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
    public static final class Controls {
        @SubscribeEvent
        public static void traceView(RenderLevelStageEvent event) {
            if (!ShipMotionTrace.ENABLED || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
            var mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) return;
            float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            var camera = event.getCamera().getPosition();
            for (var entity : mc.level.entitiesForRendering()) {
                if (!(entity instanceof Rac1TravelShip ship) || !ship.takeMotionViewSample(mc.level.getGameTime())) continue;
                var hull = ship.getPosition(partial);
                var rider = ship.getFirstPassenger();
                var feet = rider == null ? null : rider.getPosition(partial);
                double metres = camera.distanceTo(hull);
                String view = rider == mc.player ? "pilot" : metres <= 16 ? "near_observer" : "far_observer";
                ShipMotionTrace.log(ship, "render_view", "view", view, "camera_type", mc.options.getCameraType(),
                        "distance", metres, "partial", partial, "hull", hull, "rider_feet", feet,
                        "rider_minus_hull", feet == null ? null : feet.subtract(hull), "camera", camera);
            }
        }

        @SubscribeEvent
        public static void suppressNativeSeatInput(MovementInputUpdateEvent event) {
            if (event.getEntity().getVehicle() instanceof Rac1TravelShip) {
                // The physical Sneak mapping is still sampled below, including in Toggle mode.
                event.getInput().shiftKeyDown = false;
            }
        }

        @SubscribeEvent
        public static void interruptInMenu(ScreenEvent.Opening event) {
            if (ShipPilotInput.isSeated(Minecraft.getInstance())) ShipPilotInput.interrupt();
        }

        @SubscribeEvent
        public static void keyChanged(InputEvent.Key event) {
            sampleControlEvent();
        }

        @SubscribeEvent
        public static void mouseButtonChanged(InputEvent.MouseButton.Post event) {
            sampleControlEvent();
        }

        @SubscribeEvent
        public static void tick(ClientTickEvent.Post event) {
            var mc = Minecraft.getInstance();
            if (mc.player == null || mc.getConnection() == null
                    || !(mc.player.getVehicle() instanceof Rac1TravelShip ship) || ship.seatSession() == 0) {
                ShipPilotInput.interrupt();
                viewShip = null;
                followAttitude = false;
                return;
            }
            var options = mc.options;
            boolean active = activeShip(mc) == ship;
            boolean following = updateMouseMode(active ? ship : null);
            float yaw = ship.getYRot();
            float pitch = ship.visualPitch(1);
            if (following && followAttitude && ship == viewShip) {
                // After native passenger tick history has been captured; keep the local eye
                // and free-look offset, and add only the tracked attitude change.
                mc.player.setYRot(mc.player.getYRot() + Mth.wrapDegrees(yaw - viewHullYaw));
                mc.player.setXRot(Mth.clamp(mc.player.getXRot() + pitch - viewHullPitch, -90F, 90F));
            }
            viewShip = ship;
            viewHullYaw = yaw;
            viewHullPitch = pitch;
            followAttitude = following;
            var keys = new ShipPilotInput.Keys(options.keyUp, options.keyDown, options.keyLeft,
                    options.keyRight, options.keyJump, options.keyShift, options.keySprint);
            PacketDistributor.sendToServer(ShipPilotInput.FRAMES.frame(ship.getId(), ship.seatSession(),
                    ship.groundSerial(), active, keys, key -> Rac1HydroHeldKeys.down(key, true),
                    ShipPilotInput.MOUSE.drain()));
        }

        @SubscribeEvent
        public static void hud(RenderGuiEvent.Post event) {
            var mc = Minecraft.getInstance();
            if (mc.player == null || mc.options.hideGui || mc.screen != null
                    || !(mc.player.getVehicle() instanceof Rac1TravelShip ship)
                    || ship.engineThrust() != ShipThrust.BOOST) return;
            var graphics = event.getGuiGraphics();
            var label = Component.translatable("hud.racmc.travel_ship.boost");
            int x = Math.min(graphics.guiWidth() - mc.font.width(label) - 6, graphics.guiWidth() / 2 + 98);
            graphics.drawString(mc.font, label, Math.max(4, x), graphics.guiHeight() - 26, 0xE2BA65, true);
        }
    }

    private ShipClient() {}
}
