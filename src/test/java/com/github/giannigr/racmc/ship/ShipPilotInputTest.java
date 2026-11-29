package com.github.giannigr.racmc.ship;

import static com.github.giannigr.racmc.ship.ShipFlight.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

import com.github.giannigr.racmc.client.clank.Rac1HydroHeldKeys;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.ToggleKeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.junit.jupiter.api.Test;

class ShipPilotInputTest {
    @Test
    void sneakAndForwardNeedFreshEdgesAfterFocusOrSeatChange() {
        var keys = new Harness();
        keys.press(GLFW_KEY_LEFT_SHIFT);
        keys.press(GLFW_KEY_LEFT_CONTROL);
        keys.press(GLFW_KEY_W);
        int gated = SNEAK | BOOST_HELD | EXIT_PRESS | RESET_CRUISE;
        assertEquals(SNEAK | RESET_CRUISE, keys.flags(1, 0, true) & gated);
        assertEquals(SNEAK | RESET_CRUISE, keys.flags(1, 5, true) & gated);
        assertEquals(0, keys.flags(1, 5, false));
        assertEquals(RESET_CRUISE, keys.flags(1, 5, true) & (EXIT_PRESS | RESET_CRUISE));
        assertEquals(RESET_CRUISE, keys.flags(2, 6, true) & (EXIT_PRESS | RESET_CRUISE));
        keys.held.clear();
        keys.flags(2, 6, true);
        keys.press(GLFW_KEY_LEFT_SHIFT);
        keys.press(GLFW_KEY_W);
        assertEquals(EXIT_PRESS, keys.flags(2, 6, true) & (EXIT_PRESS | RESET_CRUISE));
        assertEquals(0, keys.flags(2, 6, true) & (EXIT_PRESS | RESET_CRUISE));
        keys.state.interrupt(); // blur/refocus without any inactive tick being sent
        assertEquals(RESET_CRUISE, keys.flags(2, 6, true) & (EXIT_PRESS | RESET_CRUISE));

        // Saved Toggle Sneak remains set; it is not sampled by flight.
        keys.sneak.setDown(true);
        keys.held.clear();
        assertEquals(0, keys.flags(2, 6, true) & SNEAK);
        assertTrue(keys.sneak.isDown());
    }

    @Test
    void sharedSprintBindingUsesVanillaOnFootAndIsNotRemapped() {
        var keys = new Harness();
        var sprint = keys.sprint;
        var freeLook = ShipPilotInput.freeLookMapping(() -> true);
        assertFalse(freeLook.getKeyConflictContext().conflicts(KeyConflictContext.IN_GAME));
        assertEquals(key(GLFW_KEY_LEFT_ALT), freeLook.getKey());
        assertFalse(ShipPilotInput.blocksSprint(false, sprint, sprint));
        assertTrue(ShipPilotInput.blocksSprint(true, sprint, sprint));
        assertFalse(ShipPilotInput.blocksSprint(true, freeLook, sprint));
        assertEquals(key(GLFW_KEY_LEFT_CONTROL), sprint.getKey());
        keys.press(GLFW_KEY_LEFT_CONTROL);
        assertEquals(BOOST_HELD, keys.flags(1, 0, true) & BOOST_HELD);
        sprint.setDown(true);
        keys.held.clear();
        assertEquals(0, keys.flags(1, 0, true) & BOOST_HELD);
        assertTrue(sprint.isDown());
        sprint.setKeyModifierAndCode(KeyModifier.NONE, key(GLFW_KEY_K));
        keys.press(GLFW_KEY_LEFT_CONTROL);
        assertEquals(0, keys.flags(1, 0, true) & BOOST_HELD);
        keys.press(GLFW_KEY_K);
        assertEquals(BOOST_HELD, keys.flags(1, 0, true) & BOOST_HELD);
        keys.press(GLFW_KEY_LEFT_SHIFT);
        assertEquals(0, keys.flags(1, 0, true) & BOOST_HELD);
    }

    @Test
    void mouseTotalsAreFrameRateIndependentBelowCapAndDiscardedAcrossModeChanges() {
        var mouse = new ShipPilotInput.MouseSteering();
        var ship = new Object();
        assertEquals(4, mouse.capture(4));
        mouse.mode(ship, 1, false);
        assertEquals(0, mouse.capture(400));
        mouse.capture(20);
        assertEquals(300, mouse.drain());
        for (int i = 0; i < 10; i++) mouse.capture(2);
        assertEquals(300, mouse.drain());
        mouse.capture(400);
        assertEquals(MAX_MOUSE_YAW, mouse.drain());
        mouse.capture(20);
        mouse.mode(ship, 1, true);
        assertEquals(0, mouse.drain());
        assertEquals(0, mouse.capture(400));
        assertEquals(20, mouse.capture(20));
        assertEquals(0, mouse.drain());
        mouse.mode(ship, 1, false);
        mouse.capture(400);
        assertEquals(0, mouse.drain());
        mouse.capture(-400);
        assertEquals(-MAX_MOUSE_YAW, mouse.drain());
        mouse.capture(20);
        mouse.mode(ship, 2, false);
        assertEquals(0, mouse.drain());
        mouse.capture(400);
        assertEquals(0, mouse.drain());
    }

    private static InputConstants.Key key(int key) { return InputConstants.Type.KEYSYM.getOrCreate(key); }

    private static final class Harness {
        final Set<InputConstants.Key> held = new HashSet<>();
        final ShipPilotInput.FrameState state = new ShipPilotInput.FrameState();
        final KeyMapping sneak = new ToggleKeyMapping("ship-test-sneak", GLFW_KEY_LEFT_SHIFT, "test", () -> true);
        final ToggleKeyMapping sprint = new ToggleKeyMapping("ship-test-sprint", GLFW_KEY_LEFT_CONTROL, "test", () -> true);
        final KeyMapping forward = new KeyMapping("ship-test-forward", GLFW_KEY_W, "test");
        final KeyMapping unused = new KeyMapping("ship-test-unassigned", -1, "test");
        final ShipPilotInput.Keys keys = new ShipPilotInput.Keys(forward, unused, unused, unused, unused, sneak, sprint);

        void press(int value) { held.add(key(value)); }
        int flags(int seat, int ground, boolean active) {
            return state.frame(34, seat, ground, active, keys,
                    mapping -> Rac1HydroHeldKeys.down(mapping, true, held::contains), 0).flags();
        }
    }
}
