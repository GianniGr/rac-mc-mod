package com.github.giannigr.racmc.gameplay.weapons;

import com.github.giannigr.racmc.content.block.Rac1ExplosiveFuse;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RangedFuseTest {
    @Test void bombFuseAttributionPersistsAndCannotBeReplacedOrShortened() {
        var owner=java.util.UUID.randomUUID();
        var fuse=new Rac1ExplosiveFuse();
        assertTrue(fuse.armFromBomb(owner,100));
        assertEquals(60,fuse.remaining());
        assertFalse(fuse.arm(true,101));
        assertFalse(fuse.armFromBomb(java.util.UUID.randomUUID(),101));
        assertFalse(fuse.blasterHit(() -> { fail("Attributed fuse must not draw RNG"); return 5; },101));
        assertFalse(fuse.wrenchHit(5,101));
        var tag=new net.minecraft.nbt.CompoundTag(); fuse.save(tag);
        var transferred=new Rac1ExplosiveFuse(); transferred.load(tag);
        assertEquals(owner,transferred.bombOwner());
        assertFalse(transferred.tick(100));
        for (int tick=101;tick<160;tick++) assertFalse(transferred.tick(tick));
        assertTrue(transferred.tick(160)); assertEquals(owner,transferred.bombOwner());
        assertFalse(transferred.tick(161));
        tag.putString("RacBombFuseOwner","invalid");
        transferred.load(tag);
        assertEquals(Rac1ExplosiveFuse.TERMINAL,transferred.remaining());
        assertFalse(transferred.arm(true,161));
    }
    @Test void idleAndLongBecomeShortButShortTerminalAndChainNeverReroll() {
        var fuse = new Rac1ExplosiveFuse(); int[] random = {0};
        java.util.function.IntSupplier draw = () -> { random[0]++; return 15; };
        assertTrue(fuse.blasterHit(draw, 100));
        assertEquals(5, fuse.remaining()); assertEquals(1, random[0]);
        assertFalse(fuse.blasterHit(() -> { fail("Already short must not even draw RNG"); return 5; }, 101));
        assertEquals(5, fuse.remaining()); assertEquals(100, fuse.lastTick());
        fuse.restore(60, 99);
        assertTrue(fuse.blasterHit(draw, 100));
        assertEquals(5, fuse.remaining()); assertEquals(2, random[0]);
        for (int remaining : new int[]{-2, 0, 1, 2, 3, 4, 5}) {
            fuse.restore(remaining, 100);
            assertFalse(fuse.blasterHit(() -> { fail("Short/terminal rerolled"); return 5; }, 101));
            assertEquals(remaining, fuse.remaining());
        }
    }
    @Test void overlayTransferPreservesIncarnationClockAndNoDuplicateTickOrReroll() {
        var airborne = new Rac1ExplosiveFuse();
        assertTrue(airborne.blasterHit(() -> 9, 100));
        var tag = new net.minecraft.nbt.CompoundTag(); airborne.save(tag);
        var grounded = new Rac1ExplosiveFuse(); grounded.load(tag);
        assertFalse(grounded.tick(100));
        assertEquals(3, grounded.remaining());
        assertFalse(grounded.blasterHit(() -> { fail("Landing/contact duplicate rerolled"); return 5; }, 100));
        assertFalse(grounded.tick(101));
        assertEquals(2, grounded.remaining());
        assertFalse(grounded.tick(102));
        assertTrue(grounded.tick(103));
        assertFalse(grounded.tick(103));
        assertFalse(grounded.blasterHit(() -> 15, 104));
    }

    @Test void devastatorIdleArmsForTheNextLoadedTickWithoutDrawingRandomness() {
        var fuse = new Rac1ExplosiveFuse();
        assertTrue(fuse.devastatorHit(RangedFuseTest::unexpectedDraw, 100));
        assertEquals(1, fuse.remaining());
        assertNull(fuse.bombOwner());
        assertFalse(fuse.devastatorHit(RangedFuseTest::unexpectedDraw, 100));
        assertFalse(fuse.tick(100));

        var overlay = new net.minecraft.nbt.CompoundTag();
        fuse.save(overlay);
        var landed = new Rac1ExplosiveFuse();
        landed.load(overlay);
        assertFalse(landed.arm(false, 100));
        assertFalse(landed.tick(100));
        assertTrue(landed.tick(101));
        assertFalse(landed.tick(102));
        assertFalse(landed.devastatorHit(RangedFuseTest::unexpectedDraw, 102));
    }

    @Test void devastatorShortensLongFusesOnceAndKeepsShortChainDueAndTerminalClocks() {
        for (int sourceUpdates : new int[] {5, 15}) {
            var fuse = new Rac1ExplosiveFuse();
            assertTrue(fuse.arm(false, 90));
            int[] draws = {0};
            assertTrue(fuse.devastatorHit(() -> {
                draws[0]++;
                return sourceUpdates;
            }, 100));
            assertEquals(1, draws[0]);
            assertEquals(sourceUpdates == 5 ? 2 : 5, fuse.remaining());
            assertFalse(fuse.devastatorHit(RangedFuseTest::unexpectedDraw, 101));
            assertEquals(100, fuse.lastTick());
        }

        var fuse = new Rac1ExplosiveFuse();
        for (int remaining : new int[] {Rac1ExplosiveFuse.TERMINAL, 0, 1, 2, 3, 4, 5}) {
            fuse.restore(remaining, 100);
            assertFalse(fuse.devastatorHit(RangedFuseTest::unexpectedDraw, 101));
            assertEquals(remaining, fuse.remaining());
            assertEquals(100, fuse.lastTick());
        }
    }

    @Test void devastatorKeepsBombOwnershipAndFailsClosedOnMalformedStoredFuses() {
        var fuse = new Rac1ExplosiveFuse();
        var owner = java.util.UUID.randomUUID();
        assertTrue(fuse.armFromBomb(owner, 100));
        var overlay = new net.minecraft.nbt.CompoundTag();
        fuse.save(overlay);
        var transferred = new Rac1ExplosiveFuse();
        transferred.load(overlay);
        assertFalse(transferred.devastatorHit(RangedFuseTest::unexpectedDraw, 101));
        assertEquals(owner, transferred.bombOwner());
        assertEquals(Rac1ExplosiveFuse.FULL_TICKS, transferred.remaining());
        assertEquals(100, transferred.lastTick());

        overlay.remove("RacBombFuseOwner");
        overlay.putString("RacFuseTick", "not a tick");
        transferred.load(overlay);
        assertEquals(Rac1ExplosiveFuse.TERMINAL, transferred.remaining());
        assertFalse(transferred.devastatorHit(RangedFuseTest::unexpectedDraw, 101));
    }

    private static int unexpectedDraw() {
        return fail("This Devastator contact must not draw the short fuse RNG");
    }
}
