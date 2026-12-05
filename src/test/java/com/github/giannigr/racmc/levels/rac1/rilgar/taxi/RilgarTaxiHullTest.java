package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.TriangleSweep;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Segment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RilgarTaxiHullTest {
    private static final int HEADER = 0x2a0;
    private static final int FACES = HEADER + 16 + 30 * 8;
    private static final AABB PLAYER = new AABB(-.3, 0, -.3, .3, 1.8, .3);

    @Test
    void oneTransformSuppliesBothDeckSupportAndEntireSolidInFaceOrder() throws Exception {
        var source = fixture();
        var hull = RilgarTaxiHull.decode(source.array(), digest(source));
        var pivot = new Vec3(62, 56, 122);
        var pose = new Pose(pivot, RilgarCourseTransform.sourceToWorldYaw(0));
        var frame = hull.pose(pose);
        assertEquals(48, frame.solid().size());

        var feet = pivot.add(-.45, 0, .45);
        assertTrue(frame.supports(PLAYER.move(feet)));
        assertFalse(frame.supports(PLAYER.move(feet.add(0, .1, 0))));
        assertEquals(24, frame.solid().clip(feet.add(0, 1, 0), feet.add(0, -1, 0)).orElseThrow().triangleId());
        var beside = PLAYER.move(pivot.add(-.6, 0, -1.5));
        var sideHit = frame.solid().sweep(beside, new Vec3(0, 0, 1)).contact().orElseThrow();
        assertEquals(42, sideHit.triangleId());
        assertFalse(frame.supports(beside));

        var next = new Pose(pivot.add(2, 1, 3), 0);
        var nextFeet = pose.carryTo(next, feet);
        var moved = hull.pose(next);
        assertTrue(moved.supports(PLAYER.move(nextFeet)));
        assertFalse(moved.supports(PLAYER.move(feet)));
        assertEquals(24, moved.solid().clip(nextFeet.add(0, 1, 0), nextFeet.add(0, -1, 0))
                .orElseThrow().triangleId());
    }

    @Test
    void rejectsWrongIdentityAndUnadmittedCollisionLayouts() throws Exception {
        var source = fixture();
        assertThrows(AssetFormatException.class, () -> RilgarTaxiHull.decode(source.array(), "wrong"));
        assertThrows(AssetFormatException.class, () -> RilgarTaxiHull.decode(new byte[8], digest(source)));
        var joints = fixture().putShort(HEADER + 2, (short) 1);
        var primitives = fixture().putInt(HEADER + 4, 32);
        var index = fixture().put(FACES, (byte) 30);
        var type = fixture().put(FACES + 3, (byte) 30);
        var degenerate = fixture().put(FACES + 1, (byte) 6);
        var scale = fixture().putFloat(0x24, 1);
        for (var invalid : new ByteBuffer[]{joints, primitives, index, type, degenerate, scale}) {
            assertThrows(AssetFormatException.class, () -> RilgarTaxiHull.decode(invalid.array(), digest(invalid)));
        }
    }

    @Test
    void hullSweepKeepsTheAuthoredSolidFaceDistinctFromDeckSupport() throws Exception {
        var source = fixture();
        var hull = RilgarTaxiHull.decode(source.array(), digest(source));
        var from = new Pose(new Vec3(-.25, 0, 0), 0);
        var to = new Pose(new Vec3(.25, 0, 0), 0);
        // A horizontal triangle crosses synthetic face 42 within the translation, above the deck.
        var terrain = new TriangleMesh(List.of(new Triangle(new Vec3(.87, .3, .3),
                new Vec3(1.13, .3, .3), new Vec3(1, .3, .65))));
        var result = hull.sweep(new TriangleSweep(terrain), new Segment(from, to, 0));
        assertEquals(42, result.cabFace());
        assertEquals(0, result.baked().face());
        assertEquals(TriangleSweep.Status.CONTACT, result.baked().status());
    }

    @Test
    void actorWithinTheCabEnvelopeOnlyBlocksWhenTheMovingHullReachesIt() throws Exception {
        var source = fixture();
        var hull = RilgarTaxiHull.decode(source.array(), digest(source));
        var from = new Pose(new Vec3(-.25, 0, 0), 0);
        var to = new Pose(new Vec3(.25, 0, 0), 0);
        var step = new Segment(from, to, 0);
        var besideDeck = new AABB(-.2, .15, -.2, .2, .85, .2);
        var inFrontOfFace = new AABB(1, .2, -.2, 1.1, .8, .2);
        assertTrue(hull.sweptEnvelope(step).intersects(besideDeck));
        assertFalse(hull.hitsActor(step, besideDeck));
        assertTrue(hull.hitsActor(step, inFrontOfFace));
        assertFalse(hull.hitsActor(new Segment(from, from, 0), inFrontOfFace));
    }

    @Test
    void rotatingCabStillChecksContactBetweenItsAcceptedEndpoints() throws Exception {
        var source = fixture();
        var hull = RilgarTaxiHull.decode(source.array(), digest(source));
        var from = new Pose(Vec3.ZERO, 0);
        var to = new Pose(Vec3.ZERO, 90);
        var body = new AABB(.67, .2, .67, .73, .8, .73);
        assertFalse(hull.pose(from).solid().overlaps(body));
        assertFalse(hull.pose(to).solid().overlaps(body));
        assertTrue(hull.pose(new Pose(Vec3.ZERO, 45)).solid().overlaps(body));
        assertTrue(hull.hitsActor(new Segment(from, to, 90), body));
    }

    /** Synthetic triangles only. IDs 24/42 mimic a distinct walkable face and non-deck blocker. */
    private static ByteBuffer fixture() {
        var buffer = ByteBuffer.allocate(FACES + 48 * 4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(0x10, HEADER).putFloat(0x24, 1.0F / 6);
        buffer.putInt(HEADER + 8, 48 * 4).putInt(HEADER + 12, 30 * 8);
        vertex(buffer, 0, -8192, -8192, 0);
        vertex(buffer, 1, 8192, -8192, 0);
        vertex(buffer, 2, -8192, 8192, 0);
        vertex(buffer, 3, 8192, 8192, 0);
        vertex(buffer, 4, -8192, 8192, 8192);
        vertex(buffer, 5, 8192, 8192, 8192);
        vertex(buffer, 6, 16384, 16384, 0);
        vertex(buffer, 7, 24576, 16384, 0);
        vertex(buffer, 8, 16384, 24576, 0);
        for (int id = 0; id < 48; id++) face(buffer, id, 6, 7, 8);
        face(buffer, 24, 0, 1, 2);
        face(buffer, 42, 2, 3, 5);
        face(buffer, 43, 2, 5, 4);
        return buffer;
    }

    private static void vertex(ByteBuffer buffer, int vertex, int x, int y, int z) {
        int at = HEADER + 16 + vertex * 8;
        buffer.putShort(at, (short) x).putShort(at + 2, (short) y).putShort(at + 4, (short) z);
    }

    private static void face(ByteBuffer buffer, int id, int a, int b, int c) {
        int at = FACES + id * 4;
        buffer.put(at, (byte) a).put(at + 1, (byte) b).put(at + 2, (byte) c).put(at + 3, (byte) 31);
    }

    private static String digest(ByteBuffer buffer) throws Exception {
        var sha = MessageDigest.getInstance("SHA-256");
        sha.update(buffer.array(), HEADER, buffer.capacity() - HEADER);
        return HexFormat.of().formatHex(sha.digest());
    }
}
