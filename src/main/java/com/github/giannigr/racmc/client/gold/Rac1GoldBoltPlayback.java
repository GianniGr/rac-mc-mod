package com.github.giannigr.racmc.client.gold;

import java.util.Collection;
import java.util.HashSet;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

/** Client ownership mirror and bounded, one-scene presentation clock. All times are monotonic. */
final class Rac1GoldBoltPlayback {
    private static final long BANNER_NANOS = 2_000_000_000L;
    private final Set<UUID> owned = new HashSet<>();
    private boolean synced;
    private boolean active;
    private long started;
    private float duration;
    private long bannerAt;
    private boolean banner;

    void snapshot(Collection<UUID> ids, boolean complete) {
        owned.addAll(ids);
        synced |= complete;
    }

    OptionalLong trustedCount() {
        return synced ? OptionalLong.of(owned.size()) : OptionalLong.empty();
    }

    boolean visible(UUID id) {
        return synced && id != null && !owned.contains(id);
    }

    /** A zero duration acknowledges ownership but uses only native text. First active scene wins. */
    boolean accepted(UUID id, boolean present, float seconds, long now) {
        if (!owned.add(id) || !present) return false;
        if (active || !(seconds > 0)) {
            showBanner(now);
            return false;
        }
        duration = seconds;
        started = now;
        active = true;
        return true;
    }

    float time(long now) {
        return (now - started) / 1_000_000_000f;
    }

    boolean complete(long now) {
        if (!active || time(now) < duration) return false;
        fallback(now);
        return true;
    }

    void fallback(long now) {
        active = false;
        showBanner(now);
    }

    private void showBanner(long now) {
        banner = true;
        bannerAt = now;
    }

    boolean banner(long now) {
        return banner && now - bannerAt < BANNER_NANOS;
    }

    void cancel() {
        active = false;
        banner = false;
    }

    void disconnect() {
        cancel();
        synced = false;
        owned.clear();
    }
}
