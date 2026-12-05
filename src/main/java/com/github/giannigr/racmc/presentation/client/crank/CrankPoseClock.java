package com.github.giannigr.racmc.presentation.client.crank;

import static com.github.giannigr.racmc.games.rac1.asset.Rac1CrankRig.Motion.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1CrankRig.Motion;

/** Source pose selection, using accepted motion and never an input or a render frame counter. */
final class CrankPoseClock {
    private Motion motion = LATCH;
    private Motion outgoing = LATCH;
    private float cursor;
    private float outgoingCursor;
    private float blendSeconds;

    record Sample(Motion motion, float seconds, Motion outgoing, float outgoingSeconds, float weight) {}

    Sample advance(boolean latching, float acceptedSpeed, float seconds) {
        Motion next = select(latching, acceptedSpeed);
        if (next != motion) {
            outgoing = motion;
            outgoingCursor = cursor;
            motion = next;
            cursor = 0;
            blendSeconds = 0;
        }
        // A stationary accepted frame is refreshed by the server's five-tick heartbeat.
        float delta = Float.isFinite(seconds) ? Math.clamp(seconds, 0, .25f) : 0;
        cursor += delta;
        blendSeconds += delta;
        float duration = motion == HOLD && outgoing == LATCH ? 7 / 60f
                : outgoing == FAST_TURN && motion == TURN ? 16 / 60f : 14 / 60f;
        float weight = motion == outgoing ? 1 : Math.clamp(blendSeconds / duration, 0, 1);
        return new Sample(motion, cursor, outgoing, outgoingCursor, weight);
    }

    private Motion select(boolean latching, float speed) {
        if (latching) return LATCH;
        if (!(speed > 0) || !Float.isFinite(speed)) return HOLD;
        if (motion == FAST_TURN) return speed < .4f ? TURN : FAST_TURN;
        return speed > .6f ? FAST_TURN : TURN;
    }
}
