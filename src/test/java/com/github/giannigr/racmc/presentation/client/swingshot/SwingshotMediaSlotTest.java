package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.games.rac1.asset.SwingshotMedia;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotMediaSlotTest {
    @Test void noMediaStartsNothingAndObsoleteImportsNeverPublish() {
        var slot = new SwingshotMediaSlot();
        var old = new SwingshotMediaSlot.Key(Path.of("disc.iso"), "verified", 1, 1);
        var current = new SwingshotMediaSlot.Key(old.path(), old.disc(), 2, 1);
        var first = new CompletableFuture<SwingshotMedia>();
        var second = new CompletableFuture<SwingshotMedia>();
        var result = new SwingshotMedia(null, null, null, null, null, List.of(), List.of());
        assertNull(slot.request(null, () -> fail("without a lease key")));
        assertNull(slot.request(old, () -> first));
        assertNull(slot.request(current, () -> fail("worker slot already occupied")));
        first.complete(result);
        slot.publish(current);
        assertNull(slot.request(current, () -> second));
        second.complete(result);
        assertNull(slot.request(current, () -> fail("publish only at a tick boundary")));
        slot.publish(current);
        assertSame(result, slot.request(current, () -> fail("already loaded")));
        assertNull(slot.request(null, () -> fail("revoked")));
    }

    @Test void aMissingRoleDoesNotScheduleAnotherImportForTheSameGeneration() {
        var slot = new SwingshotMediaSlot();
        var key = new SwingshotMediaSlot.Key(Path.of("disc.iso"), "verified", 1, 1);
        var fallback = new SwingshotMedia(null, null, null, null, null, List.of(), List.of("item unavailable"));
        assertNull(slot.request(key, () -> CompletableFuture.completedFuture(fallback)));
        slot.publish(key);
        assertSame(fallback, slot.request(key, () -> fail("no automatic retry")));
    }

    @Test void mediaRecoveryDoesNotReauthorizeAnEdgeReceivedWhileSilent() {
        var history = new SwingshotFrameHistory();
        var slot = new SwingshotMediaSlot();
        var fire = new SwingshotPresentationFrame(new UUID(0, 7), 12, 14, 14,
                SwingshotPresentationFrame.Phase.FIRE, InteractionHand.MAIN_HAND, false, Vec3.ZERO,
                Vec3.ZERO, new Vec3(4, 1, 0), true);
        assertNull(slot.request(null, () -> fail("no verified media")));
        assertEquals(SwingshotFrameHistory.Cue.LAUNCH, history.accept(fire, 14, 14));
        var key = new SwingshotMediaSlot.Key(Path.of("disc.iso"), "verified", 1, 1);
        var result = new SwingshotMedia(null, null, null, null, null, List.of(), List.of());
        assertNull(slot.request(key, () -> CompletableFuture.completedFuture(result)));
        slot.publish(key);
        assertSame(result, slot.request(key, () -> fail("already loaded")));
        assertNull(history.accept(fire, 15, 15));
    }
}
