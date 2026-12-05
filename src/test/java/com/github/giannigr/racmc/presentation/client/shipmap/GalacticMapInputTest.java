package com.github.giannigr.racmc.presentation.client.shipmap;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.ToggleKeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.junit.jupiter.api.Test;

class GalacticMapInputTest {
    private final GalacticMapInput.OpenPress press = new GalacticMapInput.OpenPress();
    private final Object pilot = new Object();
    private final GalacticMapInput.Binding m = new GalacticMapInput.Binding(key(GLFW_KEY_M), KeyModifier.NONE);

    @Test
    void onlyAFreshPressOpensForTheCurrentPilotAfterABoundary() {
        assertFalse(sample(null, m, true));
        assertFalse(sample(pilot, m, true));   // Carried through boarding.
        assertFalse(sample(pilot, m, false));
        assertTrue(sample(pilot, m, true));
        assertFalse(sample(pilot, m, true));   // Held / repeat.
        assertFalse(sample(pilot, m, false));
        press.reset();                       // Screen or focus changed between samples.
        assertFalse(sample(pilot, m, true));
        assertFalse(sample(pilot, m, false));
        assertFalse(sample(new Object(), m, true));  // Different owner, even if the old owner was armed.
        assertFalse(sample(pilot, null, false));
        assertFalse(sample(pilot, null, true));
    }

    @Test
    void heldRemapsModifiersAndConflictChangesCannotManufactureAPress() {
        var remap = new GalacticMapInput.Binding(InputConstants.Type.MOUSE.getOrCreate(GLFW_MOUSE_BUTTON_4),
                KeyModifier.SHIFT);
        assertFalse(sample(pilot, m, false));
        assertFalse(sample(pilot, remap, true));
        assertFalse(press.sample(pilot, remap, false, false, false));
        assertFalse(press.sample(pilot, remap, true, false, false));
        assertFalse(press.sample(pilot, remap, true, true, false)); // Modifier added to held base.
        assertFalse(sample(pilot, remap, false));
        assertTrue(sample(pilot, remap, true));
        assertFalse(sample(pilot, remap, false));
        assertFalse(press.sample(pilot, remap, true, true, true));
        assertFalse(press.sample(pilot, remap, true, true, false)); // Conflict clears while held.
        assertFalse(sample(pilot, remap, false));
        assertTrue(sample(pilot, remap, true));
    }

    @Test
    void flightControlsCarriedThroughTheMapResumeIndependentlyAfterPhysicalRelease() {
        var forward = new KeyMapping("ship-map-test-forward", GLFW_KEY_W, "test");
        var jump = new KeyMapping("ship-map-test-jump", GLFW_KEY_SPACE, "test");
        var sneak = new ToggleKeyMapping("ship-map-test-sneak", GLFW_KEY_LEFT_SHIFT, "test", () -> true);
        sneak.setDown(true);
        var controls = List.of(forward, jump, sneak);
        Set<InputConstants.Key> down = new HashSet<>(Set.of(forward.getKey(), sneak.getKey()));
        var release = new GalacticMapInput.FlightRelease();
        release.sample(controls, down::contains);
        assertFalse(release.blocks(forward)); // Ordinary flight has no map latch.
        release.interrupt();
        release.sample(controls, down::contains);
        assertTrue(release.blocks(forward));
        assertTrue(release.blocks(sneak));
        assertFalse(release.blocks(jump));
        down.remove(sneak.getKey());
        release.sample(controls, down::contains);
        down.add(sneak.getKey());
        release.sample(controls, down::contains);
        assertFalse(release.blocks(sneak));
        assertTrue(release.blocks(forward));
        assertTrue(sneak.isDown());           // The vanilla toggle was never modified.
    }

    @Test
    void browsingStopsAtBothEndsAndASingleRowCannotMove() {
        assertEquals(0, GalacticMapInput.step(0, -1, 4));
        assertEquals(1, GalacticMapInput.step(0, 1, 4));
        assertEquals(2, GalacticMapInput.step(3, -1, 4));
        assertEquals(3, GalacticMapInput.step(3, 1, 4));
        assertEquals(0, GalacticMapInput.step(0, 1, 1));
    }

    @Test
    void heldBrowseAndBackKeysCannotTriggerOnOpenOrRepeat() {
        var screen = new GalacticMapInput.ScreenPress();
        screen.press(GLFW_KEY_UP); // Keys already held when the screen opened.
        screen.press(GLFW_KEY_SPACE);
        assertFalse(screen.press(GLFW_KEY_UP));
        assertFalse(screen.press(GLFW_KEY_SPACE));
        assertTrue(screen.press(GLFW_KEY_DOWN));
        assertFalse(screen.press(GLFW_KEY_DOWN));
        screen.release(GLFW_KEY_UP);
        assertTrue(screen.press(GLFW_KEY_UP));
    }

    @Test
    void runtimeConflictChecksOtherMappingsWithoutJoiningNativeClickDispatch() {
        var binding = new GalacticMapBinding();
        var available = new KeyMapping("ship-map-test-matching", GLFW_KEY_M, "test");
        var inactive = new KeyMapping("ship-map-test-inactive", GLFW_KEY_M, "test") {
            @Override public boolean isConflictContextAndModifierActive() { return false; }
        };
        var different = new KeyMapping("ship-map-test-different", GLFW_KEY_F8, "test");
        assertEquals(KeyConflictContext.IN_GAME, binding.getKeyConflictContext());
        assertFalse(binding.isActiveAndMatches(binding.getKey()));
        assertFalse(binding.conflictsNow(List.of(binding, different, inactive), InputConstants.Key::equals));
        assertTrue(binding.conflictsNow(List.of(binding, available), InputConstants.Key::equals));
        assertEquals(key(GLFW_KEY_M), available.getKey());
    }

    private boolean sample(Object owner, GalacticMapInput.Binding binding, boolean down) {
        return press.sample(owner, binding, down, true, false);
    }

    private static InputConstants.Key key(int value) {
        return InputConstants.Type.KEYSYM.getOrCreate(value);
    }
}
