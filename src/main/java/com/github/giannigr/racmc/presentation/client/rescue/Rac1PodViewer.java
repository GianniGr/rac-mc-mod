package com.github.giannigr.racmc.presentation.client.rescue;

/** All viewers draw the same occupant; personal Gear state is not consulted. */
final class Rac1PodViewer {
    private Rac1PodViewer() {}

    static boolean canShowOriginalHull(boolean natural, boolean decorative) {
        return natural || decorative;
    }

    static boolean showOccupant(boolean naturalSite, boolean claimed) {
        return naturalSite && !claimed;
    }
}
