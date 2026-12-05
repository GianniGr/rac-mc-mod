package com.github.giannigr.racmc.presentation.client.swingshot;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/** Client adapter from the accepted motion frame; contains no model, disc or sound data. */
public record SwingshotPresentationFrame(UUID actor, long serial, long phaseTick, long serverTick, Phase phase,
                                          InteractionHand hand, boolean swing, Vec3 origin, Vec3 hook, Vec3 anchor,
                                          boolean cue) {
    public enum Phase {
        FIRE, LATCH, PULL, SWING, RETRACT, RESET
    }

    public SwingshotPresentationFrame {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(phase);
        Objects.requireNonNull(hand);
        if (serial < 0 || phaseTick < 0 || serverTick < phaseTick
                || !finite(origin) || !finite(hook) || !finite(anchor)
                || (phase == Phase.PULL && swing) || (phase == Phase.SWING && !swing)) {
            throw new IllegalArgumentException("Invalid Swingshot presentation frame");
        }
    }

    private static boolean finite(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }
}
