package com.github.giannigr.racmc.ship;

import static com.github.giannigr.racmc.ship.ShipFlight.*;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/** Raw held keys for motion, separately qualified edges for exit and cruise reacquisition. */
public final class ShipPilotInput {
    static final FrameState FRAMES = new FrameState();
    static final MouseSteering MOUSE = new MouseSteering();

    static KeyMapping freeLookMapping(BooleanSupplier active) {
        return new KeyMapping("key.racmc.travel_ship.free_look", new IKeyConflictContext() {
            @Override public boolean isActive() { return active.getAsBoolean(); }
            @Override public boolean conflicts(IKeyConflictContext other) { return this == other; }
        }, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, "key.categories.racmc.travel_ship") {
            @Override
            public boolean isConflictContextAndModifierActive() {
                // In a custom NeoForge context NONE normally rejects all held modifiers, which
                // would make bare Left Alt deactivate its own mapping. Explicit chords still apply.
                return getKeyConflictContext().isActive()
                        && (getKeyModifier() == KeyModifier.NONE
                                || getKeyModifier().isActive(getKeyConflictContext()));
            }
        };
    }

    static boolean isSeated(Minecraft mc) {
        return mc != null && mc.player != null && mc.player.getVehicle() instanceof Rac1TravelShip;
    }

    public static boolean blocksSprint(KeyMapping mapping) {
        var mc = Minecraft.getInstance();
        return isSeated(mc) && blocksSprint(true, mapping, mc.options.keySprint);
    }

    static boolean blocksSprint(boolean seated, KeyMapping mapping, KeyMapping sprint) {
        return seated && mapping == sprint;
    }

    public static void interrupt() {
        FRAMES.interrupt();
        MOUSE.mode(null, 0, false);
    }

    public static boolean steerMouse(double horizontal, double vertical) {
        return ShipClient.steerMouse(horizontal, vertical);
    }

    record Keys(KeyMapping forward, KeyMapping brake, KeyMapping left, KeyMapping right,
                KeyMapping jump, KeyMapping sneak, KeyMapping boost) {}

    static final class FrameState {
        private final PressLatch sneak = new PressLatch();
        private final PressLatch forward = new PressLatch();
        private final PressLatch boost = new PressLatch();
        private boolean pendingBoost;
        private boolean resetCruise = true;
        private int craft;
        private int seat;
        private int sequence;
        private int ground;
        private int controlEpoch;

        void interrupt() {
            sneak.clear();
            forward.clear();
            boost.clear();
            pendingBoost = false;
            resetCruise = true;
            controlEpoch++;
        }

        void sampleBoost(KeyMapping sprint, boolean down, boolean allowed) {
            boolean pressed = boost.press(sprint, down);
            pendingBoost = allowed && (pendingBoost || pressed);
        }

        ShipInputPayload frame(int craftId, int seatId, int groundSerial, boolean active,
                               Keys keys, Predicate<KeyMapping> held, MouseTurn mouse) {
            if (craft != craftId || seat != seatId) {
                interrupt();
                craft = craftId;
                seat = seatId;
                sequence = 0;
            }
            if (ground != groundSerial) {
                sneak.clear();
                ground = groundSerial;
            }
            if (!active) {
                interrupt();
                return new ShipInputPayload(craft, seat, ++sequence, 0, 0, 0, 0, controlEpoch);
            }
            boolean advancing = held.test(keys.forward);
            if (forward.press(keys.forward, advancing)) resetCruise = false;
            boolean sneaking = held.test(keys.sneak);
            boolean braking = held.test(keys.brake);
            boolean boostHeld = held.test(keys.boost);
            sampleBoost(keys.boost, boostHeld, !sneaking && !braking && !resetCruise);
            boolean boostPress = pendingBoost;
            pendingBoost = false;
            boolean exit = sneak.press(keys.sneak, sneaking) && ground != 0;
            int flags = ACTIVE | (advancing ? FORWARD : 0) | (braking ? BRAKE : 0)
                    | bit(held, keys.left, LEFT) | bit(held, keys.right, RIGHT) | bit(held, keys.jump, UP)
                    | (sneaking ? SNEAK : 0) | (exit ? EXIT_PRESS : 0)
                    | (boostHeld || boostPress ? BOOST_HELD : 0) | (boostPress ? BOOST_PRESS : 0)
                    | (resetCruise ? RESET_CRUISE : 0);
            return new ShipInputPayload(craft, seat, ++sequence, ground, flags, mouse.yaw(), mouse.pitch(),
                    controlEpoch);
        }
    }

    static final class MouseSteering {
        private Object craft;
        private int seat;
        private boolean freeLook;
        private boolean discardFirst;
        private double pendingYaw, pendingPitch;

        /** The same mode is sampled at the mouse and at send time, including transitions with no mouse sample. */
        boolean mode(Object craft, int seat, boolean freeLook) {
            if (this.craft == craft && this.seat == seat && this.freeLook == freeLook) return false;
            this.craft = craft;
            this.seat = seat;
            this.freeLook = freeLook;
            pendingYaw = pendingPitch = 0;
            discardFirst = craft != null;
            return true;
        }

        boolean capture(double horizontal, double vertical) {
            if (craft == null) return false;
            if (discardFirst) {
                discardFirst = false;
                return true;
            }
            if (freeLook) return false;
            // Same sensitivity and units as Entity.turn: 0.15 degrees per argument unit.
            if (Double.isFinite(horizontal)) pendingYaw += horizontal * 15.0;
            if (Double.isFinite(vertical)) pendingPitch += vertical * 15.0;
            return true;
        }

        MouseTurn drain() {
            var turn = new MouseTurn(bounded(pendingYaw), bounded(pendingPitch));
            pendingYaw = pendingPitch = 0;
            return turn;
        }

        private static int bounded(double delta) {
            return (int) Math.round(Math.clamp(delta, -MAX_MOUSE_TURN, MAX_MOUSE_TURN));
        }
    }

    private static final class PressLatch {
        private InputConstants.Key key;
        private KeyModifier modifier;
        private boolean armed;

        boolean press(KeyMapping binding, boolean down) {
            if (!binding.isConflictContextAndModifierActive()) {
                clear();
                return false;
            }
            if (!binding.getKey().equals(key) || binding.getKeyModifier() != modifier) {
                clear();
                key = binding.getKey();
                modifier = binding.getKeyModifier();
            }
            boolean pressed = down && armed;
            armed = !down;
            return pressed;
        }

        void clear() {
            key = null;
            modifier = null;
            armed = false;
        }
    }

    private static int bit(Predicate<KeyMapping> held, KeyMapping mapping, int flag) {
        return held.test(mapping) ? flag : 0;
    }

    private ShipPilotInput() {}
}
