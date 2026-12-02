package com.github.giannigr.racmc.novalis.collision;

import java.util.Objects;
import java.util.regex.Pattern;

/** Network and save identity. The profile includes the native terrain adaptation revision. */
public record NovalisCollisionIdentity(int profile, String digest) {
    public static final int ORIGINAL = 1;
    public static final NovalisCollisionIdentity NATIVE = new NovalisCollisionIdentity(0, "");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public NovalisCollisionIdentity {
        Objects.requireNonNull(digest);
        if (profile == 0 ? !digest.isEmpty() : profile != ORIGINAL || !SHA256.matcher(digest).matches()) {
            throw new IllegalArgumentException("Invalid Novalis collision identity");
        }
    }

    public boolean original() {
        return profile == ORIGINAL;
    }
}
