package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.nio.ByteBuffer;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class NovalisChairmanBridgePoseTest {
    @Test
    void endpointReceiverDigestBindsOrderedGeometryAndSurfaceTypes() throws Exception {
        var a = new Triangle(new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
        var b = new Triangle(a.a(), a.c(), a.b());
        var first = new TriangleMesh(List.of(a, b));
        var reversed = new TriangleMesh(List.of(b, a));
        var types = List.of(0x1f);
        var digest = NovalisChairmanBridgeMedia.receiverDigest(first, types);
        assertNotEquals(digest, NovalisChairmanBridgeMedia.receiverDigest(reversed, types));
        assertNotEquals(digest, NovalisChairmanBridgeMedia.receiverDigest(first, List.of(0x0a)));
    }

    @Test
    void exactRowsShareOneSourcePoseAcrossArtAndContactCoordinates() throws Exception {
        var halves = NovalisChairmanBridgePose.readPair(rows());
        var raised = new Vec3[] {
                new Vec3(10.517862, 49.013889, -32.833016), new Vec3(7.317655, 49.013889, -23.677758)
        };
        var midway = new Vec3[] {
                new Vec3(9.758983, 50.185716, -30.661989), new Vec3(8.076535, 50.185716, -25.848785)
        };
        for (int i = 0; i < halves.size(); i++) {
            var half = halves.get(i);
            assertEquals(869 + i, half.row());
            assertEquals(0, world(half.sample(1), Vec3.ZERO).distanceTo(raised[i]), 1e-5);
            assertEquals(0, world(half.sample(.5), Vec3.ZERO).distanceTo(midway[i]), 1e-5);
            assertEquals(0, world(half.sample(0), Vec3.ZERO).distanceTo(
                    new Vec3(8.917759, 50.589499, -28.255387)), 1e-5);
            var localPivot = new Vec3(0, 0, -11);
            assertEquals(0, world(half.sample(1), localPivot).distanceTo(world(half.sample(0), localPivot)), 1e-10);
            assertThrows(IllegalArgumentException.class, () -> half.sample(Double.NaN));
        }
    }

    @Test
    void mismatchedUidOrScaleCannotBindEitherHalf() {
        var rows = rows();
        rows.putInt(870 * Rac1LevelMobys.STRIDE + 0x0c, 508);
        assertThrows(AssetFormatException.class, () -> NovalisChairmanBridgePose.readPair(rows));
        rows.putInt(870 * Rac1LevelMobys.STRIDE + 0x0c, 518);
        rows.putFloat(869 * Rac1LevelMobys.STRIDE + 0x1c, 2);
        assertThrows(AssetFormatException.class, () -> NovalisChairmanBridgePose.readPair(rows));
    }

    @Test
    void colliderFacesAndArtUseOneSourcePlacementAtEveryFrame() throws Exception {
        var point = new Vec3(2, 1, 0);
        var local = new Triangle(point, point.add(1, 0, 0), point.add(0, 1, 0));
        var geometry = new NovalisChairmanBridgeMedia.Geometry(NovalisChairmanBridgePose.readPair(rows()), List.of(local));
        for (double raise : new double[] {1, .5, 0}) {
            var frame = geometry.frame(raise);
            assertEquals(world(frame.poses().get(869), point), frame.faces().get(0).a());
            assertEquals(world(frame.poses().get(870), point), frame.faces().get(1).a());
        }
    }

    private static Vec3 world(Rac1LevelArt.Transform source, Vec3 point) {
        return NovalisLevel.sourceToWorld(source.worldX(point.x, point.y, point.z),
                source.worldY(point.x, point.y, point.z), source.worldZ(point.x, point.y, point.z));
    }

    private static ByteBuffer rows() {
        var data = Rac1LevelBytes.view(new byte[871 * Rac1LevelMobys.STRIDE]);
        row(data, 869, 508, 1.234524f);
        row(data, 870, 518, -1.907069f);
        return data;
    }

    private static void row(ByteBuffer rows, int row, int uid, float yaw) {
        int at = row * Rac1LevelMobys.STRIDE;
        rows.putInt(at, Rac1LevelMobys.STRIDE);
        rows.putInt(at + 0x0c, uid);
        rows.putInt(at + 0x18, NovalisChairmanBridgePose.MOBY_CLASS);
        rows.putFloat(at + 0x1c, 1);
        rows.putFloat(at + 0x30, 173.753998f);
        rows.putFloat(at + 0x34, 174.733994f);
        rows.putFloat(at + 0x38, 40.785999f);
        rows.putFloat(at + 0x44, yaw);
    }
}
