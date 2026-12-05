package com.github.giannigr.racmc.presentation.client.shipmap;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyModifier;

final class GalacticMapInput {
    record Binding(InputConstants.Key key, KeyModifier modifier) {}

    static final class OpenPress {
        private Object owner;
        private Binding binding;
        private boolean conflict;
        private boolean armed;

        boolean sample(Object nextOwner, Binding nextBinding, boolean down, boolean modifierActive,
                       boolean nextConflict) {
            if (!Objects.equals(owner, nextOwner) || !Objects.equals(binding, nextBinding)
                    || conflict != nextConflict) {
                armed = false;
            }
            owner = nextOwner;
            binding = nextBinding;
            conflict = nextConflict;
            boolean eligible = owner != null && binding != null && !conflict;
            boolean pressed = eligible && modifierActive && down && armed;
            // A held base key never becomes a new press when its modifiers change.
            armed = eligible && !down;
            return pressed;
        }

        void reset() {
            owner = null;
            binding = null;
            conflict = false;
            armed = false;
        }
    }

    static final class FlightRelease {
        private final Set<KeyMapping> heldThroughMap = new HashSet<>();
        private boolean awaitingResume;

        void interrupt() {
            awaitingResume = true;
        }

        void sample(Iterable<KeyMapping> controls, Predicate<InputConstants.Key> physicalDown) {
            if (awaitingResume) {
                awaitingResume = false;
                heldThroughMap.clear();
                for (var control : controls) {
                    if (physicalDown.test(control.getKey())) heldThroughMap.add(control);
                }
            } else {
                heldThroughMap.removeIf(control -> !physicalDown.test(control.getKey()));
            }
        }

        boolean blocks(KeyMapping control) {
            return heldThroughMap.contains(control);
        }

        boolean awaitingResume() { return awaitingResume; }
        boolean pending() { return awaitingResume || !heldThroughMap.isEmpty(); }
    }

    static final class ScreenPress {
        private final Set<Integer> down = new HashSet<>();

        boolean press(int key) {
            return down.add(key);
        }

        void release(int key) {
            down.remove(key);
        }
    }

    static int step(int selected, int delta, int size) {
        return Math.clamp(selected + delta, 0, size - 1);
    }

    private GalacticMapInput() {}
}
