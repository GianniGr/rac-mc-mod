package com.github.giannigr.racmc.gameplay.movers.platform;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The server rebases input sent before the client saw a carry. ACKs never supply a pose or motion. */
public final class PlatformCarryFrames {
    private static final int CAPACITY = 16;
    public enum Source { LIFT, TAXI, FLOAT }

    /** One admitted watch in this connection's level. Old scopes are retired across a baseline. */
    public record Scope(ResourceKey<Level> level, Source source, long generation, long watch) {
        public Scope {
            Objects.requireNonNull(level);
            Objects.requireNonNull(source);
            if (generation < 0 || watch <= 0) throw new IllegalArgumentException("Invalid carry scope");
        }
    }

    private record Step(long sequence, Vec3 displacement, Scope scope) {}
    private record Receipt(long sequence, Scope scope) {}

    private final ArrayDeque<Step> pending = new ArrayDeque<>();
    private final ArrayDeque<Receipt> vanillaRetired = new ArrayDeque<>();
    private int retirementTeleport;
    private boolean retirementAbsolutePosition;
    private long sequence;
    private Vec3 offset = Vec3.ZERO;

    public boolean hasCapacity() {
        return pending.size() < CAPACITY;
    }

    public boolean hasPending() {
        return !pending.isEmpty();
    }

    public long add(Vec3 displacement) {
        return append(displacement, null);
    }

    public long add(Scope scope, Vec3 displacement) {
        return append(displacement, Objects.requireNonNull(scope));
    }

    private long append(Vec3 displacement, Scope scope) {
        vanillaRetired.clear();
        pending.addLast(new Step(++sequence, displacement, scope));
        offset = offset.add(displacement);
        return sequence;
    }

    public void acknowledge(long received) {
        acknowledgeHead(null, received);
    }

    public boolean acknowledge(Scope scope, long received) {
        return acknowledgeHead(Objects.requireNonNull(scope), received);
    }

    private boolean acknowledgeHead(Scope scope, long received) {
        // Ordered within the same connection as movement packets. Do not remove unsent steps.
        if (!isHead(scope, received)) return false;
        offset = offset.subtract(pending.removeFirst().displacement());
        if (pending.isEmpty()) offset = Vec3.ZERO;
        return true;
    }

    public boolean canCorrect(Scope scope, long received) {
        return isHead(Objects.requireNonNull(scope), received);
    }

    public long lastSequence() {
        return sequence;
    }

    public boolean hasPending(Scope scope) {
        Objects.requireNonNull(scope);
        return pending.stream().anyMatch(step -> scope.equals(step.scope()));
    }

    public boolean contains(Scope scope, long sequence) {
        Objects.requireNonNull(scope);
        return pending.stream().anyMatch(step -> scope.equals(step.scope()) && sequence == step.sequence());
    }

    private boolean isHead(Scope scope, long received) {
        var first = pending.peekFirst();
        return first != null && received == first.sequence() && Objects.equals(scope, first.scope());
    }

    public Vec3 offset() {
        return offset;
    }

    public Vec3 offset(boolean includeLegacy, Predicate<Scope> current) {
        if (includeLegacy && pending.stream().allMatch(step -> step.scope() == null)) return offset;
        var result = Vec3.ZERO;
        for (var step : pending) {
            if (step.scope() == null ? includeLegacy : current.test(step.scope())) {
                result = result.add(step.displacement());
            }
        }
        return result;
    }

    /** A retired scope stops affecting input immediately, but cannot be skipped in the FIFO. */
    public boolean hasRetiredScope(Predicate<Scope> current) {
        return pending.stream().anyMatch(step -> step.scope() != null && !current.test(step.scope()));
    }

    public boolean contains(long sequence) {
        return pending.stream().anyMatch(step -> step.scope() == null && step.sequence() == sequence);
    }

    public void retireForVanillaTeleport(Predicate<Scope> current) {
        // Scoped admission caps pending carries at CAPACITY. Keep only receipt identities,
        // never the offsets, and only for the still-admitted lift watcher.
        vanillaRetired.removeIf(receipt -> !current.test(receipt.scope()));
        for (var step : pending) {
            var scope = step.scope();
            if (scope != null && scope.source() == Source.LIFT && current.test(scope)) {
                vanillaRetired.addLast(new Receipt(step.sequence(), scope));
            }
        }
        clearPending();
    }

    public void bindVanillaRetirement(int teleportId, boolean absolutePosition) {
        retirementTeleport = teleportId;
        retirementAbsolutePosition = absolutePosition;
    }

    public boolean retirementHasAbsolutePosition() {
        return retirementAbsolutePosition;
    }

    public boolean hasVanillaRetirement(Scope scope) {
        return vanillaRetired.stream().anyMatch(receipt -> receipt.scope().equals(scope));
    }

    public boolean isVanillaRetiredHead(Scope scope, long sequence, int teleportId) {
        var head = vanillaRetired.peekFirst();
        return pending.isEmpty() && head != null && retirementTeleport == teleportId
                && head.sequence() == sequence && head.scope().equals(scope);
    }

    public boolean acknowledgeVanillaRetirement(Scope scope, long sequence, int teleportId) {
        if (!isVanillaRetiredHead(scope, sequence, teleportId)) return false;
        vanillaRetired.removeFirst();
        return true;
    }

    public void clear() {
        vanillaRetired.clear();
        clearPending();
    }

    private void clearPending() {
        pending.clear();
        offset = Vec3.ZERO;
    }
}
