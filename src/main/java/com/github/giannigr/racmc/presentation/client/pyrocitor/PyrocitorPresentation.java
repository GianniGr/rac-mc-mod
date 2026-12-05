package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal.Kind;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Current-world presentation ledger. Native item-use state cannot start or renew a voice. */
final class PyrocitorPresentation {
    static final int TIMEOUT = 3;
    private static final int MAX_AGE = 5;
    private static final int MAX_OWNERS = 128;
    private final Map<UUID, Owner> owners = new LinkedHashMap<>();
    private long fence = Long.MIN_VALUE;

    private static final class Owner {
        long revision;
        long session;
        long stopped;
        long voice;
        long voiceFence;
        long voiceRetryAt = Long.MIN_VALUE;
        long lastSeen;
        PyrocitorSignal sample;
    }

    boolean accept(PyrocitorSignal signal, long now) {
        if (signal.tick() <= fence || signal.tick() < now - MAX_AGE || signal.tick() > now + MAX_AGE) {
            return false;
        }
        Owner owner = owners.get(signal.owner());
        if (owner == null) {
            if (owners.size() >= MAX_OWNERS) return false;
            owner = new Owner();
            owners.put(signal.owner(), owner);
        }
        if (signal.revision() <= owner.revision) return false;
        if (signal.kind() == Kind.SAMPLE) {
            if (signal.session() <= owner.stopped || signal.session() < owner.session) return false;
            owner.session = signal.session();
            owner.sample = signal;
        } else if (signal.kind() == Kind.STOP) {
            if (signal.session() < owner.session) return false; // a stale STOP cannot stop a later pull
            owner.session = signal.session();
            owner.stopped = signal.session();
            owner.sample = null;
        }
        owner.revision = signal.revision();
        owner.lastSeen = now;
        return true;
    }

    PyrocitorSignal active(UUID uuid, long now) {
        var owner = owners.get(uuid);
        var sample = owner == null ? null : owner.sample;
        return sample != null && sample.tick() >= now - TIMEOUT ? sample : null;
    }

    boolean claimVoice(PyrocitorSignal sample, long now) {
        var owner = owners.get(sample.owner());
        if (owner == null || owner.sample != sample || owner.voice >= sample.session()
                || sample.revision() <= owner.voiceFence || now < owner.voiceRetryAt) return false;
        owner.voice = sample.session();
        return true;
    }

    void voiceLost(UUID uuid, long session, long now) {
        var owner = owners.get(uuid);
        if (owner == null || owner.session != session || owner.stopped >= session) return;
        owner.voice = 0;
        owner.voiceFence = owner.revision;
        owner.voiceRetryAt = now + TIMEOUT;
    }

    List<PyrocitorSignal> active(long now) {
        owners.values().removeIf(owner -> now - owner.lastSeen > 200);
        return owners.keySet().stream().map(uuid -> active(uuid, now))
                .filter(java.util.Objects::nonNull).toList();
    }

    void clear(long fence) {
        owners.clear();
        this.fence = fence;
    }
}
