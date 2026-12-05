package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorPresentationSignal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/** Freshness and deduplication for accepted edges. Late entity tracking is a separate path. */
final class DevastatorPresentationGate {
    private static final long AGE = 5, CLOCK_LEAD = 2, TOMBSTONE = 24;
    private static final int CAPACITY = 512;
    private record Edge(UUID identity, DevastatorPresentationSignal.Kind kind, int blastIndex) {}
    private record Seen(long tick, boolean continuing) {}
    private final Map<Edge, Seen> seen = new HashMap<>();
    private long fence = Long.MIN_VALUE;

    void reset(long tick) {
        seen.clear();
        fence = tick;
    }

    boolean accept(DevastatorPresentationSignal signal, ResourceLocation dimension, UUID local, long now) {
        long tick = signal.serverTick();
        if (now < 0 || tick <= fence || tick < now - AGE || tick - now > CLOCK_LEAD
                || !signal.dimension().equals(dimension)
                || signal.kind().ownerOnly() && !signal.owner().equals(local)) return false;
        seen.entrySet().removeIf(entry -> entry.getValue().tick() < now - TOMBSTONE);
        if (signal.kind() == DevastatorPresentationSignal.Kind.LAUNCH && ended(signal.missile())) return false;
        if ((signal.kind().ownerOnly() || signal.kind() == DevastatorPresentationSignal.Kind.EQUIP_START)
                && unequipped(signal.equip())) return false;
        UUID id = signal.missile() == null ? signal.equip() : signal.missile();
        if (signal.kind() == DevastatorPresentationSignal.Kind.BLAST) {
            if (ended(id)) return false;
            for (int index = signal.blastIndex() + 1; index <= 3; index++) {
                if (seen.containsKey(new Edge(id, signal.kind(), index))) return false;
            }
        }
        var edge = new Edge(id, signal.kind(), signal.blastIndex());
        var previous = seen.get(edge);
        if (previous != null) {
            if (signal.kind() != DevastatorPresentationSignal.Kind.DRY || tick <= previous.tick()) return false;
        } else if (seen.size() >= CAPACITY) {
            // A pathological one-shot flood must not evict tombstones and admit a replay.
            return false;
        }
        seen.put(edge, new Seen(tick, signal.continuing()));
        return true;
    }

    boolean ended(UUID missile) {
        for (int index = 1; index <= 3; index++) {
            var blast = seen.get(new Edge(missile, DevastatorPresentationSignal.Kind.BLAST, index));
            if (blast != null && !blast.continuing()) return true;
        }
        return false;
    }

    boolean unequipped(UUID equip) {
        return seen.containsKey(new Edge(equip, DevastatorPresentationSignal.Kind.UNEQUIP, 0));
    }
}
