package com.github.giannigr.racmc.gameplay.swingshot;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class SwingshotMovementTest {
    private static final Vec3 EYE = new Vec3(0, 1.62, 0);

    @Test
    void checkpointVelocityMatchesVanillasStrictSignedAxisBoundary() {
        double boundary = LivingEntity.MIN_MOVEMENT_DISTANCE;
        double below = Math.nextDown(boundary);
        double above = Math.nextUp(boundary);

        assertEquals(new Vec3(0, boundary, -above),
                SwingshotMotion.checkpointVelocity(new Vec3(-below, boundary, -above)));
        assertEquals(new Vec3(-boundary, 0, above),
                SwingshotMotion.checkpointVelocity(new Vec3(-boundary, below, above)));
        assertEquals(Vec3.ZERO, SwingshotMotion.checkpointVelocity(new Vec3(-.00218848, .0011, -.0029)));
    }

    @Test
    void pullHandoffAppliesNativeCutoffAfterSpeedCap() {
        var pull = new SwingshotMotion(Kind.PULL, Vec3.ZERO, new Vec3(8, 0, 0), Vec3.ZERO, -90);
        Vec3 released = pull.releaseVelocity(new Vec3(.8, 0, -.004));
        assertTrue(released.x > .34 && released.x <= .35);
        assertEquals(0, released.z);
    }

    @Test
    void geometryUsesRangePullClearanceAndSwingFallCones() {
        assertTrue(Double.isFinite(score(Kind.PULL, new Vec3(0, 0, 30), 0, -89, false)));
        assertEquals(Double.POSITIVE_INFINITY, score(Kind.PULL, new Vec3(0, 0, 30.001), 0, 0, false));
        assertEquals(Double.POSITIVE_INFINITY, score(Kind.PULL, new Vec3(0, 8, 3.999), 0, 0, false));
        assertEquals(Double.POSITIVE_INFINITY, score(Kind.PULL, new Vec3(0, 0, 10), 30.01f, 0, false));
        assertTrue(Double.isFinite(score(Kind.SWING, new Vec3(0, 0, 16), 0, 0, false)));
        assertEquals(Double.POSITIVE_INFINITY, score(Kind.SWING, new Vec3(0, 0, 16.001), 0, 0, false));
        assertEquals(Double.POSITIVE_INFINITY, score(Kind.SWING, new Vec3(0, -3.001, 10), 0, 0, true));
        assertEquals(Double.POSITIVE_INFINITY, score(Kind.SWING, new Vec3(0, 5, 10), 46, 0, false));
        assertTrue(Double.isFinite(score(Kind.SWING, new Vec3(0, 5, 10), 46, 0, true)));
        assertEquals(Double.POSITIVE_INFINITY, score(Kind.SWING, new Vec3(0, 10, 4), 0, 0, false));
        assertTrue(Double.isFinite(score(Kind.SWING, new Vec3(0, 10, 4), 0, -30, false)));
        assertEquals(score(Kind.PULL, new Vec3(0, 5, 10), 0, -80, false),
                score(Kind.PULL, new Vec3(0, 5, 10), 0, 80, false));
    }

    @Test
    void ranksPerKindBeforeLosAndCrossKindTieFavorsPull() {
        var pull = target(Kind.PULL, new Vec3(0, 2, 8));
        var secondPull = target(Kind.PULL, new Vec3(0, 2, 10));
        var swing = target(Kind.SWING, pull.anchor());
        var tested = new ArrayList<SwingshotTarget>();
        assertSame(swing, SwingshotAim.select(Vec3.ZERO, EYE, 0, 0, false, List.of(secondPull, swing, pull), target -> {
            tested.add(target);
            return target != pull;
        }));
        assertEquals(List.of(pull, swing), tested);
        assertNull(SwingshotAim.select(Vec3.ZERO, EYE, 0, 0, false,
                List.of(pull, secondPull), target -> target != pull));
        assertSame(pull, SwingshotAim.select(Vec3.ZERO, EYE, 0, 0, false, List.of(swing, pull), target -> true));
    }

    @Test
    void pullAcceleratesBrakesAndRespectsStandoff() {
        Vec3 feet = Vec3.ZERO;
        var anchor = new Vec3(19, 0, 0);
        var motion = new SwingshotMotion(Kind.PULL, feet, anchor, Vec3.ZERO, -90);
        double best = 0;
        boolean arrived = false;
        int ticks = 0;
        for (; ticks < 130; ticks++) {
            var step = motion.next(feet, -90, 0);
            assertTrue(SwingshotMotion.bounded(step));
            feet = feet.add(step);
            motion.resolved(step);
            best = Math.max(best, step.x);
            assertTrue(feet.distanceTo(anchor) >= 1.9 - 1e-8);
            if (motion.arrived(feet)) {
                assertTrue(step.x < best / 4);
                arrived = true;
                break;
            }
        }
        assertTrue(arrived, "The braking approach never finished");
        assertTrue(ticks > 38 && ticks < 90);
        assertTrue(feet.distanceTo(anchor) < 3.5);
        assertEquals(.45, best, 1e-8);
        assertEquals(new Vec3(.35, 0, 0), motion.releaseVelocity(new Vec3(1, 0, 0)));
    }

    @Test
    void swingCrossesItsAnchorAndReleaseKeepsResolvedMomentum() {
        var anchor = new Vec3(6, 6.5, 0);
        var motion = new SwingshotMotion(Kind.SWING, Vec3.ZERO, anchor, Vec3.ZERO, -90);
        Vec3 feet = Vec3.ZERO;
        boolean passed = false;
        for (int step = 0; step < 100; step++) {
            var move = motion.next(feet, -90, SwingshotNetwork.FORWARD);
            assertTrue(SwingshotMotion.bounded(move));
            motion.resolved(move);
            feet = feet.add(move);
            assertTrue(feet.distanceTo(anchor) <= Math.sqrt(78.25) + 1e-8);
            if (feet.x > anchor.x + 1.5 && move.y > 0) {
                Vec3 velocity = move.scale(3);
                assertEquals(velocity, motion.releaseVelocity(velocity));
                passed = true;
                break;
            }
        }
        assertTrue(passed, "No forward ascending release window");
        assertEquals(14, SwingshotMotion.SWING_LOCKOUT);
        assertEquals(4, SwingshotMotion.SWING_MIN_RELEASE);
        assertEquals(4, SwingshotMotion.RETRACT_PER_TICK);
        assertEquals(2, SwingshotMotion.latchTicks(Kind.PULL));
        assertEquals(1, SwingshotMotion.latchTicks(Kind.SWING));
        assertEquals(.4, SwingshotMotion.hookSpeed(Kind.PULL, 10, false, 0));
        assertEquals(.8, SwingshotMotion.hookSpeed(Kind.PULL, 10, true, 0));
        assertEquals(2, SwingshotMotion.hookSpeed(Kind.SWING, 10, false, 9));
        assertEquals(10.0 / 7, SwingshotMotion.hookSpeed(Kind.SWING, 10, false, 10));
    }

    @Test
    void semanticWireRejectsInvalidDirectionsAndTerminalCues() {
        assertThrows(IllegalArgumentException.class,
                () -> new SwingshotNetwork.Held(InteractionHand.MAIN_HAND, 16, false));
        assertThrows(IllegalArgumentException.class,
                () -> new SwingshotNetwork.Held(InteractionHand.MAIN_HAND, SwingshotNetwork.FORWARD, true));
        assertThrows(IllegalArgumentException.class,
                () -> new SwingshotFrame(UUID.randomUUID(), 1, Level.OVERWORLD.location(), 1, 10, 10,
                        InteractionHand.MAIN_HAND, SwingshotFrame.Phase.RETRACT, Kind.PULL, true,
                        Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, false, true, Vec3.ZERO, Vec3.ZERO, false));
    }

    private static double score(Kind kind, Vec3 anchor, float yaw, float pitch, boolean swingFall) {
        return SwingshotAim.score(Vec3.ZERO, EYE, yaw, pitch, swingFall, target(kind, anchor));
    }

    private static SwingshotTarget target(Kind kind, Vec3 anchor) {
        return new SwingshotTarget(new SwingshotTarget.Identity(Level.OVERWORLD, BlockPos.containing(anchor),
                UUID.randomUUID()), kind, anchor);
    }
}
