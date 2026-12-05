package com.github.giannigr.racmc.gameplay.weapons.drone;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DroneGeometryTest {
    @Test void sixOrbitSlotsStaySeparatedAndPursuitCannotOutrunItsCap() {
        var feet = new Vec3(31, 12, 72);
        for (long tick = 0; tick < DroneGeometry.LIFETIME; tick += 17) {
            for (int i = 0; i < DroneGeometry.CAPACITY; i++) {
                var point = DroneGeometry.orbit(feet, tick, i);
                var next = DroneGeometry.orbit(feet, tick, (i + 1) % DroneGeometry.CAPACITY);
                assertEquals(1, point.subtract(feet).horizontalDistance(), 1e-8);
                assertEquals(1, point.subtract(next).horizontalDistance(), 1e-8);
                assertTrue(point.y > feet.y && point.y < feet.y + 1.5);
            }
        }
        var step = DroneGeometry.chase(feet, new Vec3(32, 18, 72), new Vec3(200, 300, 400), 3.1);
        assertEquals(DroneGeometry.ATTACK_SPEED, step.length(), 1e-8);
        assertEquals(7.5f, DroneEntity.CONTACT_HP);
    }

    @Test void crossingProjectileNeedsRelativeMotionAndCannotBeHitFromBeyondTheStep() {
        var from = new Vec3(-.4, .5, .5);
        var to = new Vec3(.4, .5, .5);
        var projectile = new AABB(-.05, .45, 1.05, .05, .55, 1.15);
        assertNull(DroneGeometry.contact(from, to, projectile, DroneGeometry.CONTACT_RADIUS));
        var intercepted = DroneGeometry.movingContact(from, to, projectile, new Vec3(0, 0, -1.2));
        assertNotNull(intercepted);
        assertEquals(.5, intercepted.z, 1e-8);
        assertTrue(intercepted.x > -.25 && intercepted.x < .25);
        assertNull(DroneGeometry.movingContact(from, to, projectile, new Vec3(0, 0, 1.2)));
        assertNull(DroneGeometry.movingContact(from, to, projectile.move(0, 0, 3), new Vec3(0, 0, -10)));
    }

    @Test void contactIsBoundedToContinuousSegmentAndRadius() {
        var bounds = new AABB(1, 0, 0, 2, 1, 1);
        assertEquals(new Vec3(.75, .5, .5), DroneGeometry.contact(
                new Vec3(0, .5, .5), new Vec3(3, .5, .5), bounds, DroneGeometry.CONTACT_RADIUS));
        assertNull(DroneGeometry.contact(new Vec3(0, .5, -1), new Vec3(3, .5, -1), bounds,
                DroneGeometry.CONTACT_RADIUS));
        assertNull(DroneGeometry.contact(new Vec3(0, .5, .5), new Vec3(.7, .5, .5), bounds,
                DroneGeometry.CONTACT_RADIUS));
        var inside = new Vec3(1.2, .5, .5);
        assertEquals(inside, DroneGeometry.contact(inside, inside, bounds, DroneGeometry.CONTACT_RADIUS));
    }

    @Test void cueRoundTripsAndRejectsInvalidOwnerAndCoordinates() {
        var dimension = ResourceLocation.withDefaultNamespace("overworld");
        var owner = UUID.randomUUID();
        for (var kind : DroneCue.Kind.values()) {
            var cue = new DroneCue(15, owner, dimension, kind, new Vec3(39.1, 65.2, -93.8));
            var bytes = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
            try {
                DroneCue.CODEC.encode(bytes, cue);
                assertEquals(cue, DroneCue.CODEC.decode(bytes));
                assertEquals(0, bytes.readableBytes());
            } finally {
                bytes.release();
            }
        }
        assertThrows(IllegalArgumentException.class,
                () -> new DroneCue(0, owner, dimension, DroneCue.Kind.DEPLOY, Vec3.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new DroneCue(1, owner, dimension, DroneCue.Kind.STRIKE, new Vec3(Double.NaN, 0, 0)));
    }
}
