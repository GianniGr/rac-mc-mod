package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.collision.YawClearance.Arc;
import com.github.giannigr.racmc.gameplay.collision.YawClearance.Hull;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class YawClearanceTest {
    @Test
    void detectsAnObstructionBetweenClearEndpoints() {
        var closed = box(2, 0, .1);
        var open = box(0, -2, .1);
        var obstacle = Arc.fixed(box(Math.sqrt(2), -Math.sqrt(2), .1));
        assertTrue(YawClearance.disjoint(Arc.fixed(closed), obstacle));
        assertTrue(YawClearance.disjoint(Arc.fixed(open), obstacle));
        assertFalse(YawClearance.disjoint(new Arc(closed, Vec3.ZERO, Math.PI / 2), obstacle));
    }

    @Test
    void distinguishesAFlushSeamAndAnEnclosedObstacle() {
        var leaf = Arc.fixed(Hull.ofBox(new AABB(-1, 0, -1, 1, 2, 1)));
        assertTrue(YawClearance.disjoint(leaf, Arc.fixed(Hull.ofBox(new AABB(1, 0, -1, 3, 2, 1)))));
        assertFalse(YawClearance.disjoint(leaf, Arc.fixed(Hull.ofBox(new AABB(-.1, .9, -.1, .1, 1.1, .1)))));
    }

    @Test
    void movingHullPairsMayCrossWithoutEitherHittingTheOthersRestPose() {
        var first = new Arc(box(2, 0, .1), Vec3.ZERO, Math.PI / 2);
        var second = new Arc(box(0, -2, .1), Vec3.ZERO, -Math.PI / 2);
        assertTrue(YawClearance.disjoint(Arc.fixed(first.hull()), Arc.fixed(second.hull())));
        assertFalse(YawClearance.disjoint(first, second));
        assertTrue(YawClearance.disjoint(first, new Arc(box(3, 0, .1), Vec3.ZERO, Math.PI / 2)));
    }

    private static Hull box(double x, double z, double radius) {
        return Hull.ofBox(new AABB(x - radius, 0, z - radius, x + radius, 1, z + radius));
    }
}
