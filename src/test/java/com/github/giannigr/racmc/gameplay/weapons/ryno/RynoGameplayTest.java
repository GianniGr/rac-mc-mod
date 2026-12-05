package com.github.giannigr.racmc.gameplay.weapons.ryno;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RynoGameplayTest {
    @Test void firstThreatSearchAndPaidRedistributionHaveDifferentCones() {
        var aim = new Vec3(0, 0, 1);
        assertEquals(.6, RynoAim.score(new Vec3(0, 0, 3), aim, 80, RynoAim.INITIAL_CONE), 1e-8);
        assertEquals(80, RynoAim.score(new Vec3(0, 0, 80), aim, 81, RynoAim.INITIAL_CONE), 0);
        assertEquals(Double.POSITIVE_INFINITY, RynoAim.score(new Vec3(0, 0, 80), aim, 80, RynoAim.INITIAL_CONE));
        var rear = new Vec3(7, 0, -30);
        assertEquals(Double.POSITIVE_INFINITY, RynoAim.score(rear, aim, 80, RynoAim.INITIAL_CONE));
        assertTrue(Double.isFinite(RynoAim.score(rear, aim, 100, Math.PI)));
        assertTrue(RynoAim.score(new Vec3(8, 10, 10), aim, 80, RynoAim.INITIAL_CONE)
                > RynoAim.score(new Vec3(8, 0, 10), aim, 80, RynoAim.INITIAL_CONE));
    }

    @Test void class457AcceleratesStartsStraightAndTurnsTowardAnIntercept() {
        var flight = new RynoBallistics.Flight(Vec3.ZERO, new Vec3(0, 0, 1), 0, 0, .009, .024);
        var target = new Vec3(5, 0, 10);
        for (int age = 0; age <= 5; age++) flight.advance(age, target, Vec3.ZERO);
        assertEquals(0, flight.center.x, 0);
        assertEquals(0, flight.wobble, 0);
        assertEquals((20d / 60) * (1 - Math.pow(.9, 6)), flight.speed, 1e-9);
        flight.advance(6, target, Vec3.ZERO);
        assertTrue(flight.center.x > 0);
        assertEquals(.1, flight.wobble, 1e-9);
        assertEquals(3 / .3, RynoBallistics.intercept(.3, Vec3.ZERO, new Vec3(3, 0, 0)), 1e-9);
        assertEquals(0, RynoBallistics.intercept(.3, new Vec3(.4, 0, 0), new Vec3(3, 0, 0)), 1e-9);
        assertEquals(.45, RynoBallistics.wobble(.9, 3), 1e-9);
        assertEquals(.25f, RynoBallistics.modelScale(0));
        assertEquals(1f, RynoBallistics.modelScale(84), 1e-5f);
    }

    @Test void codecPreservesTypedEdgeAndRejectsAnInvalidBarrelOrNaN() {
        var id = ResourceLocation.parse("minecraft:overworld");
        var owner = new UUID(11, 12);
        var missile = new UUID(21, 22);
        var point = new Vec3(-2, 67, 3);
        var bearing = new Vec3(1, 0, 0);
        var edge = new RynoPayload(RynoPayload.Kind.IMPACT, id, owner, 90, 7, missile, point, bearing, bearing);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            RynoPayload.STREAM_CODEC.encode(buffer, edge);
            assertEquals(edge, RynoPayload.STREAM_CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
            buffer.clear().writeByte(255);
            assertThrows(DecoderException.class, () -> RynoPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class,
                () -> new RynoPayload(RynoPayload.Kind.LAUNCH, id, owner, 90, 8, missile, point, bearing, Vec3.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new RynoPayload(RynoPayload.Kind.LOCK, id, owner, 90, 0, RynoPayload.NO_MISSILE,
                        new Vec3(Double.NaN, 0, 0), Vec3.ZERO, Vec3.ZERO));
    }
}
