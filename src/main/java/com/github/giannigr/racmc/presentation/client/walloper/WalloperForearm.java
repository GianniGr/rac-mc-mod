package com.github.giannigr.racmc.presentation.client.walloper;

import com.github.giannigr.racmc.presentation.client.bomb.GloveSkinCuff;

/** Seats the third-person forearm at the moving glove's stationary cuff. */
public final class WalloperForearm {
    private WalloperForearm() {}

    public static GloveSkinCuff.Profile skinCuff(boolean slim) {
        return WalloperMedia.get() == null ? null : cuffProfile(slim);
    }

    static GloveSkinCuff.Profile cuffProfile(boolean slim) {
        return new GloveSkinCuff.Profile(slim ? 8.0f : 8.32f, 0, -.24f, slim ? .48f : .39f, .41f);
    }
}
