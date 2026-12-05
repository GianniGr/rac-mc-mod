package com.github.giannigr.racmc.presentation.client.crank;

import java.util.function.Consumer;
import net.minecraft.client.CameraType;

/** One local operator may borrow third-person presentation from their current viewpoint. */
final class CrankCameraLease {
    private CameraType previous;
    private boolean owned;
    private boolean closed;

    boolean enter(boolean localOperator, boolean authoredViewReady, CameraType current,
            Consumer<CameraType> set) {
        if (closed || owned || !localOperator || !authoredViewReady) return false;
        previous = current;
        owned = true;
        if (current != CameraType.THIRD_PERSON_BACK) set.accept(CameraType.THIRD_PERSON_BACK);
        return true;
    }

    boolean owns(CameraType current) {
        return owned && current == CameraType.THIRD_PERSON_BACK;
    }

    /** F5 or another feature may consume the view; leave its selected perspective alone. */
    void perspectiveChanged(CameraType next) {
        if (owned && next != CameraType.THIRD_PERSON_BACK) {
            owned = false;
            closed = true;
        }
    }

    /** Release even before a scripted return starts; input follows the normal view immediately. */
    void close(CameraType current, Consumer<CameraType> set) {
        boolean restore = owns(current) && previous != current;
        owned = false;
        closed = true;
        if (restore) set.accept(previous);
    }
}
