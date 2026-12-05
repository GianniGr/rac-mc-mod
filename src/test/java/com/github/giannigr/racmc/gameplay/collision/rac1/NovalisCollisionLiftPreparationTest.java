package com.github.giannigr.racmc.gameplay.collision.rac1;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.movers.platform.ControlledLiftInstall;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class NovalisCollisionLiftPreparationTest {
    @Test
    void missingOrMalformedLiftSourceHasOneSanitizedReport() throws Exception {
        var checks = new AtomicInteger();
        var data = NovalisCollisionMedia.prepareLiftData(
                () -> { throw new AssetFormatException("private media detail"); }, checks::incrementAndGet);
        assertSame(ControlledLiftInstall.Staged.EMPTY, data.value());
        assertEquals(List.of(new Coverage("lifts/source", Support.UNRESOLVED, "AUTHORED_LIFT_SOURCE_UNAVAILABLE")),
                data.coverage());
        assertEquals(2, checks.get());
    }

    @Test
    void cancellationAndRevocationEscapePreparationBeforePublication() {
        var cancelled = new InterruptedIOException("cancelled");
        assertSame(cancelled, assertThrows(InterruptedIOException.class,
                () -> NovalisCollisionMedia.prepareLiftData(() -> { throw cancelled; }, () -> {})));
        var revoked = new IOException("revoked");
        assertSame(revoked, assertThrows(IOException.class, () -> NovalisCollisionMedia.prepareLiftData(
                () -> fail("An invalid lease must not read gameplay"), () -> { throw revoked; })));
        var checks = new AtomicInteger();
        assertSame(revoked, assertThrows(IOException.class, () -> NovalisCollisionMedia.prepareLiftData(
                () -> { throw new IOException("media read error"); }, () -> {
                    if (checks.incrementAndGet() == 2) throw revoked;
                })));
    }
}
