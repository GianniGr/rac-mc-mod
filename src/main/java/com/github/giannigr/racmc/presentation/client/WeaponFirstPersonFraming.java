package com.github.giannigr.racmc.presentation.client;

/** Screen-space carry target for the dominant hand, in normalized device coordinates. */
public final class WeaponFirstPersonFraming {
    public static final double SIDE = .53;
    public static final double HEIGHT = -.40;

    private WeaponFirstPersonFraming() {}

    /** Bomb Glove carry depth, with an optional change in focal-length response during the cast. */
    public static double carryDepth(double focalY, double castOffset) {
        return Math.max(1.23, focalY * (.77 + castOffset) + .16);
    }
}
