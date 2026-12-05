package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal.Kind;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PyrocitorPresentationTest {
    private static final UUID OWNER = new UUID(1, 1);
    private static final UUID OTHER = new UUID(2, 2);
    private static final ResourceLocation WORLD = ResourceLocation.withDefaultNamespace("overworld");

    private static PyrocitorSignal edge(Kind kind, UUID owner, long tick, long revision, long session) {
        return new PyrocitorSignal(kind, owner, WORLD, tick, revision, session, Vec3.ZERO, Vec3.ZERO);
    }

    @Test void refreshAndDedupDoNotReplayTheIntroButNewPullCanStartImmediately() {
        var view = new PyrocitorPresentation();
        var first = edge(Kind.SAMPLE, OWNER, 50, 1, 1);
        var refresh = edge(Kind.SAMPLE, OWNER, 51, 2, 1);
        assertTrue(view.accept(first, 50));
        assertTrue(view.claimVoice(first, 50));
        assertFalse(view.accept(first, 50));
        assertTrue(view.accept(refresh, 51));
        assertFalse(view.claimVoice(refresh, 51));
        assertTrue(view.accept(edge(Kind.STOP, OWNER, 51, 3, 1), 51));
        assertNull(view.active(OWNER, 51));
        assertFalse(view.accept(edge(Kind.SAMPLE, OWNER, 52, 4, 1), 52));
        var next = edge(Kind.SAMPLE, OWNER, 52, 5, 5);
        assertTrue(view.accept(next, 52));
        assertFalse(view.accept(edge(Kind.STOP, OWNER, 52, 6, 1), 52));
        assertTrue(view.claimVoice(next, 52));
    }

    @Test void lateObserverUsesCurrentSampleAndStopsIfTransportOrTrackingIsLost() {
        var view = new PyrocitorPresentation();
        var late = edge(Kind.SAMPLE, OWNER, 90, 12, 4);
        var other = edge(Kind.SAMPLE, OTHER, 90, 13, 8);
        assertTrue(view.accept(late, 90));
        assertTrue(view.accept(other, 90));
        assertTrue(view.claimVoice(late, 90));
        assertTrue(view.claimVoice(other, 90));
        assertSame(late, view.active(OWNER, 93));
        assertNull(view.active(OWNER, 94));
        view.voiceLost(OWNER, 4, 94);
        assertFalse(view.claimVoice(late, 97));
        var subsequent = edge(Kind.SAMPLE, OWNER, 97, 14, 4);
        assertTrue(view.accept(subsequent, 97));
        assertTrue(view.claimVoice(subsequent, 97));
        assertNull(view.active(OTHER, 97));
    }

    @Test void sameBatchStopBeatsStartAndReloadFencesEarlierAcceptedSamples() {
        var view = new PyrocitorPresentation();
        var sample = edge(Kind.SAMPLE, OWNER, 100, 1, 1);
        assertTrue(view.accept(sample, 100));
        assertTrue(view.accept(edge(Kind.STOP, OWNER, 100, 2, 1), 100));
        assertTrue(view.active(100).isEmpty());
        assertFalse(view.claimVoice(sample, 100));
        assertTrue(view.accept(edge(Kind.DRY, OWNER, 100, 3, 0), 100));
        assertNull(view.active(OWNER, 100));
        view.clear(103);
        assertFalse(view.accept(edge(Kind.SAMPLE, OWNER, 103, 4, 4), 103));
        assertTrue(view.accept(edge(Kind.SAMPLE, OWNER, 104, 5, 4), 104));
        assertFalse(view.accept(edge(Kind.SAMPLE, OTHER, 90, 6, 6), 104));
    }

    @Test void equipFinishUsesEachDistinctRevisionAndDoesNotStartFiring() {
        var view = new PyrocitorPresentation();
        assertTrue(view.accept(edge(Kind.DRAW_START, OWNER, 100, 1, 0), 100));
        var finish = edge(Kind.DRAW_FINISH, OWNER, 104, 2, 0);
        assertTrue(view.accept(finish, 104));
        assertFalse(view.accept(finish, 104));
        assertTrue(view.accept(edge(Kind.DRAW_FINISH, OWNER, 105, 3, 0), 105));
        assertNull(view.active(OWNER, 105));
    }
}
