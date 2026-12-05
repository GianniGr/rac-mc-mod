package com.github.giannigr.racmc.presentation.client.pda;

import com.github.giannigr.racmc.games.rac1.asset.pda.Rac1PdaRemoteAudio.Role;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Status;

/** Original remote cues at the screen's client-tick and authoritative receipt boundaries. */
public final class Rac1PdaOriginalCuePolicy {
    private static final int REFERENCE_FRAMES_PER_TICK=3;
    private static final int ACCELERATED_REPEAT_FRAME=48;
    private static final int CURSOR_REPEAT_INTERVAL=4;
    private Rac1PdaOriginalCuePolicy() {}

    static boolean quantityCursor(int heldTicks) {
        long frame=(long)heldTicks*REFERENCE_FRAMES_PER_TICK;
        // Before acceleration, native repeat lands on 8-frame boundaries and every change sounds.
        // At 20 Hz, play at most once if this tick crosses a native 4-frame cue boundary.
        return frame<ACCELERATED_REPEAT_FRAME
                || frame/CURSOR_REPEAT_INTERVAL!=(frame-REFERENCE_FRAMES_PER_TICK)/CURSOR_REPEAT_INTERVAL;
    }

    /** Call after accepting a matching reply; the previous mode and pending action precede receive(). */
    static Role receipt(Rac1PdaClientFlow.Mode previous,boolean awaitingBuy,Status outcome,
                        boolean initialBuy,boolean replay) {
        if (replay) return null;
        if (awaitingBuy && outcome==Status.PURCHASED) return Role.PURCHASE;
        if (outcome==Status.INSUFFICIENT || outcome==Status.STOCK_CAP) {
            if (awaitingBuy) return Role.SELECT;
            if (initialBuy && previous==Rac1PdaClientFlow.Mode.WAIT_QUOTE) return Role.DENIED;
        }
        return null;
    }
}
