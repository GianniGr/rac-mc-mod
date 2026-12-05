package com.github.giannigr.racmc.gameplay.weapons.doom;

import com.github.giannigr.racmc.gameplay.weapons.FireService;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DoomGameplayTest {
    @Test void throwHasHandedReleaseGravityAndDampedSolidContact() {
        var root = DoomRules.palmRoot(Vec3.ZERO, 1.62);
        var right = DoomRules.palm(Vec3.ZERO, 1.62, 0, HumanoidArm.RIGHT);
        var left = DoomRules.palm(Vec3.ZERO, 1.62, 0, HumanoidArm.LEFT);
        assertTrue(root.add(0, 0, .64).distanceTo(right.lerp(left, .5)) < .00001);
        assertEquals(.66, right.distanceTo(left), .00001);
        assertTrue(DoomRules.launch(0, -80).y > DoomRules.launch(0, 0).y);
        assertTrue(DoomRules.launch(0, 0).y > DoomRules.launch(0, 34).y);
        var velocity = new Vec3(.22, -.11, .13);
        var clip = new Vec3(.22, -.02, .13);
        assertEquals(new Vec3(.11, .055, .065), DoomCanister.bounce(velocity, clip, velocity, .5));
        assertTrue(new Vec3(-.132, -.066, .078).distanceTo(
                DoomCanister.bounce(velocity, new Vec3(.01, -.11, .13), velocity, .6)) < 1e-8);
    }

    @Test void proximityChecksTheSweepAndBlastChecksTheNearestPointOfTheCrate() {
        var direct = new AABB(.78, -.15, .12, 1.12, .15, .4);
        var a = Vec3.ZERO;
        var b = new Vec3(2, 0, .2);
        assertTrue(DoomRules.crossesContact(a, b, direct, .08));
        assertFalse(DoomRules.crossesContact(a, new Vec3(.1, 0, 0), direct, .08));
        var diagonal = new AABB(1.7, -.1, .1, 2, .1, .2);
        assertFalse(DoomRules.crossesContact(a, new Vec3(2, 0, 2), diagonal, .21),
                "A broad-phase corner must not detonate an agent");
        assertTrue(DoomRules.withinBlast(a, new AABB(1, -.5, -.5, 2, .5, .5)));
        assertFalse(DoomRules.withinBlast(a, new AABB(1.001, -.5, -.5, 2, .5, .5)));
    }

    @Test void staggeredReleaseLifetimeAndLeashHaveExactEdges() {
        List<Long> schedule = new ArrayList<>();
        for (int i = 0; i < DoomRules.AGENTS; i++) schedule.add(DoomRules.nextAgentAt(20, i));
        assertEquals(List.of(23L, 26L, 28L, 31L), schedule);
        assertFalse(DoomRules.expired(1_249, 50, DoomRules.AGENT_LIFE));
        assertTrue(DoomRules.expired(1_250, 50, DoomRules.AGENT_LIFE));
        assertTrue(DoomRules.expired(49, 50, DoomRules.AGENT_LIFE));
        assertTrue(DoomRules.withinLeash(Vec3.ZERO, new Vec3(0, 0, 48)));
        assertFalse(DoomRules.withinLeash(Vec3.ZERO, new Vec3(0, 0, 48.01)));
    }

    @Test void capsAreIndependentAndOwnerCleanupClearsOnlyItsOwnObjects() {
        var permits = new DoomDeployments.Ledger<Object, Object, Object>();
        Object world = new Object(), otherWorld = new Object(), owner = new Object(), other = new Object();
        Object first = new Object(), otherAgent = new Object(), otherWorldAgent = new Object();
        assertTrue(permits.admit(world, owner, first, true));
        assertFalse(permits.admit(world, other, first, true));
        for (int i = 1; i < DoomRules.OWNER_AGENT_CAP; i++) assertTrue(permits.admit(world, owner, new Object(), true));
        assertFalse(permits.admit(world, owner, new Object(), true));
        assertTrue(permits.admit(world, other, otherAgent, true));
        assertTrue(permits.admit(otherWorld, owner, otherWorldAgent, true));
        assertTrue(permits.admit(world, owner, new Object(), false));
        assertTrue(permits.admit(world, owner, new Object(), false));
        assertFalse(permits.admit(world, owner, new Object(), false));
        assertEquals(11, permits.forget(owner).size());
        assertNull(permits.owner(world, first));
        assertNull(permits.owner(otherWorld, otherWorldAgent));
        assertSame(other, permits.owner(world, otherAgent));
        assertTrue(permits.admit(world, owner, first, true));
        permits.release(world, first);
        assertNull(permits.owner(world, first));
        permits.unload(world);
        assertNull(permits.owner(world, otherAgent));
    }

    @Test void dimensionCapStopsNewBotsBeforeAdmissionAndReopensOnRemoval() {
        var permits = new DoomDeployments.Ledger<Object, Object, Object>();
        var world = new Object();
        var first = new Object();
        assertTrue(permits.admit(world, new Object(), first, true));
        for (int i = 1; i < DoomRules.LEVEL_AGENT_CAP; i++)
            assertTrue(permits.admit(world, new Object(), new Object(), true));
        assertFalse(permits.admit(world, new Object(), new Object(), true));
        permits.release(world, first);
        assertTrue(permits.admit(world, new Object(), new Object(), true));
    }

    @Test void refusedSpawnReleasesPaymentAndNeverPublishesAcceptedCue() {
        List<String> actions = new ArrayList<>();
        FireService.ProjectileFactory<String> factory = new FireService.ProjectileFactory<>() {
            public String prepare() { actions.add("prepare"); return "capsule"; }
            public boolean admit(String capsule) { actions.add("veto"); return false; }
            public void discard(String capsule) { actions.add("discard"); }
        };
        assertFalse(FireService.fire(() -> new FireService.AmmoReservation() {
            public void commit() { fail("Rejected launch committed ammo"); }
            public void refund() { actions.add("refund"); }
        }, factory, capsule -> fail("Rejected launch emitted accepted cue")));
        assertEquals(List.of("prepare", "veto", "discard", "refund"), actions);
    }

    @Test void presentationWireCarriesOnlyBoundedCueCoordinates() {
        var dimension = ResourceLocation.parse("minecraft:overworld");
        var owner = UUID.randomUUID();
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var kind : DoomCue.Kind.values()) {
                var accepted = new DoomCue(3, owner, dimension, kind, new Vec3(-6, 62, 15), kind == DoomCue.Kind.BLAST);
                DoomCue.CODEC.encode(buffer, accepted);
                assertTrue(buffer.readableBytes() < 80);
                assertEquals(accepted, DoomCue.CODEC.decode(buffer));
                assertEquals(0, buffer.readableBytes());
                buffer.clear();
            }
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new DoomCue(3, owner, dimension,
                DoomCue.Kind.BLAST, new Vec3(Double.NaN, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> new DoomCue(3, owner, dimension,
                DoomCue.Kind.BLAST, new Vec3(0, 0, 33_000_000)));
    }
}
