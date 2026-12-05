package com.github.giannigr.racmc.gameplay.hoverboard;

import net.minecraft.server.level.ServerPlayer;

/** Sends only ordinary mount-scoped controls through the shipped hoverboard handler. */
public final class RaceFixtureInput {
    private RaceFixtureInput() {}

    public static boolean send(ServerPlayer rider, long epoch, long sequence, boolean forward, boolean brake,
                               boolean left, boolean right, boolean jump, boolean exit) {
        return new HoverboardPayload(epoch, sequence,
                HoverboardPayload.keys(forward, brake, left, right, jump, false, exit)).apply(rider);
    }
}
