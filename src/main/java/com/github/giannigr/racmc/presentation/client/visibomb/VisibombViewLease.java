package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombMotion;
import java.util.UUID;

/** START is one-shot. VIEW only extends the same lease and can never recreate it. */
final class VisibombViewLease {
    private long newestStart = -1;
    private long latestFrame;
    private long expires;
    private UUID token;

    boolean start(UUID requestedToken, long serverTick, long now) {
        if (token != null || serverTick <= newestStart) return false;
        token = requestedToken;
        newestStart = latestFrame = serverTick;
        expires = now + VisibombMotion.LEASE_TICKS;
        return true;
    }

    void refresh(UUID id, long serverTick, long now) {
        if (id.equals(token) && serverTick > latestFrame && now <= expires) {
            latestFrame = serverTick;
            expires = now + VisibombMotion.LEASE_TICKS;
        }
    }

    boolean ends(UUID id, long serverTick) { return id.equals(token) && serverTick >= latestFrame; }

    boolean live(long now) { return token != null && now <= expires; }

    UUID token() { return token; }

    void close() { token = null; }
}
