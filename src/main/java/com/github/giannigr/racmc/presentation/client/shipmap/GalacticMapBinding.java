package com.github.giannigr.racmc.presentation.client.shipmap;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.BiPredicate;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

final class GalacticMapBinding extends KeyMapping {
    GalacticMapBinding() {
        super("key.racmc.travel_ship.map", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_M, "key.categories.racmc.travel_ship");
    }

    @Override
    public boolean isActiveAndMatches(InputConstants.Key key) {
        // The map samples the configured chord. Registering a native click for a modified
        // map key would keep NeoForge's lookup from dispatching unrelated bare bindings.
        return false;
    }

    boolean conflictsNow(Iterable<KeyMapping> mappings, BiPredicate<InputConstants.Key, InputConstants.Key> sameKey) {
        for (var other : mappings) {
            if (other != this && !other.isUnbound() && sameKey.test(getKey(), other.getKey())
                    && other.isConflictContextAndModifierActive()) {
                return true;
            }
        }
        return false;
    }

    static boolean samePhysicalKey(InputConstants.Key first, InputConstants.Key second) {
        if (first.equals(second)) return true;
        if (first.getType() == InputConstants.Type.KEYSYM && second.getType() == InputConstants.Type.SCANCODE) {
            return GLFW.glfwGetKeyScancode(first.getValue()) == second.getValue();
        }
        if (first.getType() == InputConstants.Type.SCANCODE && second.getType() == InputConstants.Type.KEYSYM) {
            return GLFW.glfwGetKeyScancode(second.getValue()) == first.getValue();
        }
        return false;
    }

    static boolean physicalDown(long window, InputConstants.Key key) {
        int value = key.getValue();
        return switch (key.getType()) {
            case KEYSYM -> value >= GLFW.GLFW_KEY_SPACE && value <= GLFW.GLFW_KEY_LAST
                    && InputConstants.isKeyDown(window, value);
            case MOUSE -> value >= GLFW.GLFW_MOUSE_BUTTON_1 && value <= GLFW.GLFW_MOUSE_BUTTON_LAST
                    && GLFW.glfwGetMouseButton(window, value) == GLFW.GLFW_PRESS;
            case SCANCODE -> value >= 0 && scanDown(window, value);
        };
    }

    private static boolean scanDown(long window, int scanCode) {
        for (int key = GLFW.GLFW_KEY_SPACE; key <= GLFW.GLFW_KEY_LAST; key++) {
            if (GLFW.glfwGetKeyScancode(key) == scanCode && InputConstants.isKeyDown(window, key)) return true;
        }
        return false;
    }
}
