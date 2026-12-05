package com.github.giannigr.racmc.presentation.client.shipmap;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.clank.Rac1HydroHeldKeys;
import com.github.giannigr.racmc.presentation.client.shiptravel.ShipTravelScreen;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class GalacticMapControls {
    private static final GalacticMapBinding MAPPING = new GalacticMapBinding();
    private static final GalacticMapInput.OpenPress OPEN = new GalacticMapInput.OpenPress();
    private static final GalacticMapInput.FlightRelease FLIGHT = new GalacticMapInput.FlightRelease();
    private static GalacticMapPilot owner;

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(MAPPING);
        ShipTravelNetwork.setClientSink((status, connection) -> {
            if (Minecraft.getInstance().screen instanceof GalacticMapScreen map) {
                map.receiveTravelStatus(status, connection);
            } else {
                ShipTravelScreen.receive(status, connection);
            }
        });
    }

    public static void interruptOpening() {
        OPEN.reset();
        owner = null;
    }

    @SubscribeEvent
    public static void observeFocus(RenderFrameEvent.Pre event) {
        var minecraft = Minecraft.getInstance();
        if (!minecraft.isWindowActive()) {
            interruptOpening();
            if (minecraft.screen instanceof GalacticMapScreen map) map.invalidate();
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        interruptOpening();
        if (Minecraft.getInstance().screen instanceof GalacticMapScreen map) map.logout();
    }

    public static void tick(Minecraft minecraft, KeyMapping boost) {
        if (minecraft.screen instanceof GalacticMapScreen screen) {
            screen.update();
        }
        if (minecraft.screen != null || minecraft.getOverlay() != null || !minecraft.isWindowActive()) {
            interruptOpening();
            return;
        }
        var options = minecraft.options;
        long window = minecraft.getWindow().getWindow();
        if (FLIGHT.pending()) {
            FLIGHT.sample(List.of(options.keyUp, options.keyDown, options.keyLeft,
                    options.keyRight, options.keyJump, options.keyShift, boost),
                    key -> GalacticMapBinding.physicalDown(window, key));
        }
        var pilot = GalacticMapPilot.current(minecraft);
        if (pilot == null || MAPPING.isUnbound()) {
            interruptOpening();
            return;
        }
        if (!pilot.matches(owner)) {
            OPEN.reset();
            owner = pilot;
        }
        var key = MAPPING.getKey();
        var binding = new GalacticMapInput.Binding(key, MAPPING.getKeyModifier());
        var mappings = Arrays.asList(options.keyMappings);
        boolean conflict = MAPPING.conflictsNow(mappings, GalacticMapBinding::samePhysicalKey);
        if (OPEN.sample(owner, binding, GalacticMapBinding.physicalDown(window, key),
                MAPPING.isConflictContextAndModifierActive(), conflict)) {
            var screen = new GalacticMapScreen(pilot);
            minecraft.setScreen(screen);
            if (minecraft.screen == screen) {
                FLIGHT.interrupt();
                if (screen.valid()) screen.opened();
            }
        }
    }

    public static boolean awaitingFlightResume() {
        return FLIGHT.awaitingResume();
    }

    public static boolean flightControlDown(KeyMapping mapping) {
        return !FLIGHT.blocks(mapping) && Rac1HydroHeldKeys.down(mapping, true);
    }

    private GalacticMapControls() {}
}
