package com.github.giannigr.racmc.levels.rac1.aridia;

import static com.github.giannigr.racmc.levels.rac1.aridia.AridiaTowerLift.LOWER_Z;
import static com.github.giannigr.racmc.levels.rac1.aridia.AridiaTowerLift.MAX_SOURCE_UNITS_PER_SECOND;
import static com.github.giannigr.racmc.levels.rac1.aridia.AridiaTowerLift.PLACEMENT;
import static com.github.giannigr.racmc.levels.rac1.aridia.AridiaTowerLift.SOURCE_ACCELERATION;
import static com.github.giannigr.racmc.levels.rac1.aridia.AridiaTowerLift.UPPER_Z;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;

/** Source-clock proposal for one admitted row-564 deck, independent of any story or door state. */
public record AridiaTowerLiftMotion(Phase phase, double sourceHeight, double speedPerSecond) {
    private static final int NTSC_SOURCE_FRAMES_PER_SECOND = 60;

    public enum Phase { WAITING_AT_TOP, DESCENDING, LOWER_DOCK, ASCENDING, UPPER_DOCK }

    public AridiaTowerLiftMotion {
        Objects.requireNonNull(phase);
        if (!(sourceHeight >= LOWER_Z && sourceHeight <= UPPER_Z)
                || !(Math.abs(speedPerSecond) <= MAX_SOURCE_UNITS_PER_SECOND)
                || switch (phase) {
                    case WAITING_AT_TOP, UPPER_DOCK -> sourceHeight != UPPER_Z || speedPerSecond != 0;
                    case LOWER_DOCK -> sourceHeight != LOWER_Z || speedPerSecond != 0;
                    case DESCENDING -> speedPerSecond > 0 || sourceHeight == LOWER_Z && speedPerSecond != 0;
                    case ASCENDING -> speedPerSecond < 0 || sourceHeight == UPPER_Z && speedPerSecond != 0;
                }) {
            throw new IllegalArgumentException("Invalid Aridia tower lift state");
        }
    }

    public static AridiaTowerLiftMotion initial() {
        return new AridiaTowerLiftMotion(Phase.WAITING_AT_TOP, UPPER_Z, 0);
    }

    public Vec3 top() {
        return AridiaTowerLift.center(sourceHeight);
    }

    /**
     * Offer for one source frame. The platform authority must keep the previous state
     * unless it accepts the deck and every loaded rider, then publish the same accepted pivot.
     * Grounded contact on the exact accepted deck starts the first descent. An airborne visitor
     * has no grounded deck, and an opposite-dock call applies only after the first trip.
     * {@code brakeBelow} is the native below-deck body/cylinder observation, not a dock call.
     */
    AridiaTowerLiftMotion propose(OptionalInt groundedDeck, boolean oppositeDockRequested, boolean brakeBelow) {
        boolean onDeck = groundedDeck.orElse(-1) == PLACEMENT;
        return switch (phase) {
            case WAITING_AT_TOP -> onDeck ? start(Phase.DESCENDING) : this;
            case LOWER_DOCK -> onDeck || oppositeDockRequested ? start(Phase.ASCENDING) : this;
            case UPPER_DOCK -> onDeck || oppositeDockRequested ? start(Phase.DESCENDING) : this;
            case DESCENDING -> move(LOWER_Z, Phase.LOWER_DOCK, onDeck, brakeBelow);
            case ASCENDING -> move(UPPER_Z, Phase.UPPER_DOCK, onDeck, false);
        };
    }

    private AridiaTowerLiftMotion start(Phase movement) {
        return new AridiaTowerLiftMotion(movement, sourceHeight, 0);
    }

    private AridiaTowerLiftMotion move(double dock, Phase idle, boolean onDeck, boolean brakeBelow) {
        if (sourceHeight == dock) return onDeck ? this : start(idle);
        int rate = NTSC_SOURCE_FRAMES_PER_SECOND;
        double delta = brakeBelow ? 0 : dock - sourceHeight;
        double velocity = speedPerSecond / rate;
        double acceleration = SOURCE_ACCELERATION / (rate * rate) * (brakeBelow ? 4 : 1);
        double distance = Math.abs(delta);
        if (delta == 0) {
            velocity = toward(velocity, 0, acceleration);
        } else {
            double brakingDistance = velocity * velocity / (2 * acceleration);
            if (distance < brakingDistance) {
                double deceleration = brakingDistance < distance + Math.abs(velocity) ? acceleration : 1.1 * acceleration;
                velocity = toward(velocity, 0, deceleration);
            } else {
                double limit = Math.min(Math.sqrt(2 * acceleration * distance), MAX_SOURCE_UNITS_PER_SECOND / rate);
                velocity = toward(velocity, Math.copySign(limit, delta), acceleration);
            }
        }
        double remaining = dock - sourceHeight;
        if (Math.abs(velocity) >= Math.abs(remaining)) {
            return new AridiaTowerLiftMotion(onDeck ? phase : idle, dock, 0);
        }
        return new AridiaTowerLiftMotion(phase, sourceHeight + velocity, velocity * rate);
    }

    private static double toward(double value, double target, double step) {
        return value + Math.clamp(target - value, -step, step);
    }

    public CompoundTag save() {
        var data = new CompoundTag();
        data.putInt("Version", 1);
        data.putString("Phase", phase.name());
        data.putDouble("SourceHeight", sourceHeight);
        data.putDouble("SpeedPerSecond", speedPerSecond);
        return data;
    }

    /** Missing or malformed saved data never implies a fresh, callable platform. */
    public static Optional<AridiaTowerLiftMotion> restore(CompoundTag data) {
        if (data == null || !data.contains("Version", Tag.TAG_INT) || data.getInt("Version") != 1
                || !data.contains("Phase", Tag.TAG_STRING) || !data.contains("SourceHeight", Tag.TAG_DOUBLE)
                || !data.contains("SpeedPerSecond", Tag.TAG_DOUBLE)) return Optional.empty();
        try {
            return Optional.of(new AridiaTowerLiftMotion(Phase.valueOf(data.getString("Phase")),
                    data.getDouble("SourceHeight"), data.getDouble("SpeedPerSecond")));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
