package com.github.giannigr.racmc.novalis.platform;

import java.util.ArrayDeque;
import net.minecraft.world.phys.Vec3;

/** The server rebases input sent before the client saw a carry. ACKs never supply a pose or motion. */
public final class PlatformCarryFrames {
    private static final int CAPACITY = 16;
    private record Step(long sequence, Vec3 displacement) {}

    private final ArrayDeque<Step> pending = new ArrayDeque<>();
    private long sequence;
    private Vec3 offset = Vec3.ZERO;

    public boolean hasCapacity() {
        return pending.size() < CAPACITY;
    }

    public boolean hasPending() {
        return !pending.isEmpty();
    }

    public long add(Vec3 displacement) {
        pending.addLast(new Step(++sequence, displacement));
        offset = offset.add(displacement);
        return sequence;
    }

    public void acknowledge(long received) {
        // Ordered within the same connection as movement packets. Do not remove unsent steps.
        if (!pending.isEmpty() && received == pending.getFirst().sequence()) {
            offset = offset.subtract(pending.removeFirst().displacement());
            if (pending.isEmpty()) offset = Vec3.ZERO;
        }
    }

    public Vec3 offset() {
        return offset;
    }

    public boolean contains(long sequence) {
        return pending.stream().anyMatch(step -> step.sequence() == sequence);
    }

    public void clear() {
        pending.clear();
        offset = Vec3.ZERO;
    }
}
