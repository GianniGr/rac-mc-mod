package com.github.giannigr.racmc.gameplay.weapons.taunter;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import java.util.stream.LongStream;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TaunterPolicyTest {
    @Test void regionalReferenceCadenceUsesCanonicalRemainders() {
        assertArrayEquals(new long[]{0, 2, 3, 4, 6, 7, 8, 10, 11, 12},
                LongStream.rangeClosed(0, 12).filter(n -> TaunterUse.crossing(n, 4)).toArray());
        assertArrayEquals(new long[]{0, 4, 7, 10, 14, 17, 20},
                LongStream.rangeClosed(0, 20).filter(n -> TaunterUse.crossing(n, 10)).toArray());
    }

    @Test void yawConeUsesStrictSourceAngleAndRangeWithVerticalBound() {
        var cone = new TaunterContacts.Cone(Vec3.ZERO, new Vec3(0, 1.62, 0), new Vec3(0, 0, 1));
        assertTrue(cone.admits(new Vec3(0, 0, 29.99), TaunterContacts.MOB_RANGE));
        assertFalse(cone.admits(new Vec3(0, 0, 30), TaunterContacts.MOB_RANGE));
        assertFalse(cone.admits(new Vec3(0, 20, 1), TaunterContacts.CRATE_RANGE));
        assertFalse(cone.admits(new Vec3(0, 0, -2), TaunterContacts.MOB_RANGE));
        assertFalse(cone.admits(new Vec3(0, 2, 0), TaunterContacts.MOB_RANGE));
        assertTrue(cone.admits(Vec3.directionFromRotation(0, 54).scale(5), TaunterContacts.CRATE_RANGE));
        assertFalse(cone.admits(Vec3.directionFromRotation(0, 56).scale(5), TaunterContacts.CRATE_RANGE));
    }

    @Test void onlyBoundedClientPresentationRoundTrips() {
        var owner = UUID.randomUUID();
        var world = ResourceLocation.withDefaultNamespace("overworld");
        for (int cue = TaunterFrame.STOP; cue < TaunterUse.WHISTLES; cue++) {
            var frame = new TaunterFrame(2, owner, world, 47, cue != TaunterFrame.STOP, cue);
            var bytes = new RegistryFriendlyByteBuf(Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
            try {
                TaunterFrame.CODEC.encode(bytes, frame);
                assertEquals(frame, TaunterFrame.CODEC.decode(bytes));
                assertEquals(0, bytes.readableBytes());
            } finally {
                bytes.release();
            }
        }
        assertThrows(IllegalArgumentException.class, () -> new TaunterFrame(2, owner, world, 0, true, TaunterFrame.STOP));
        assertThrows(IllegalArgumentException.class, () -> new TaunterFrame(2, owner, world, 0, true, TaunterUse.WHISTLES));
        assertThrows(IllegalArgumentException.class, () -> new TaunterFrame(2, owner, world, -1, false, 0));
        assertThrows(IllegalArgumentException.class, () -> new TaunterFrame(0, owner, world, 0, true, 0));
        assertThrows(IllegalArgumentException.class, () -> new TaunterFrame(2, owner, world, 0, false, TaunterFrame.NO_CUE));
    }
}
