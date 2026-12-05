package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStoneSupport;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class WaterworksStoneSupportTest {
    @Test
    void admitsOnlyTheTwoEditionReviewedStoneDigest() {
        assertDoesNotThrow(() -> NovalisWaterworksMedia.requireReviewedStoneSupport(
                "562fada6e095692cdab4408e7c85849a2cfd73ae38b3f787f4f88d026f64eb8c"));
        assertThrows(AssetFormatException.class, () -> NovalisWaterworksMedia.requireReviewedStoneSupport("0".repeat(64)));
    }

    @Test
    void decodesRigidScaleWindingAndTypeAndRejectsBadBounds() throws Exception {
        var packed = Rac1LevelBytes.view(new byte[0x64]);
        packed.putInt(0x10, 0x38).putFloat(0x24, .5f);
        packed.putInt(0x40, 4).putInt(0x44, 24);
        packed.putShort(0x50, (short) 2048).putShort(0x5a, (short) 2048);
        packed.put(0x61, (byte) 2).put(0x62, (byte) 1).put(0x63, (byte) 31);
        var face = Rac1RigidMobyCollision.decode(packed, 3, 1).getFirst();
        assertEquals(new Triangle(Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(0, 1, 0)), face.triangle());
        assertEquals(31, face.surfaceType());

        var shortBuffer = Rac1LevelBytes.slice(packed, 0, 0x63);
        assertThrows(AssetFormatException.class, () -> Rac1RigidMobyCollision.decode(shortBuffer, 3, 1));
        packed.put(0x62, (byte) 3);
        assertThrows(AssetFormatException.class, () -> Rac1RigidMobyCollision.decode(packed, 3, 1));
        packed.put(0x62, (byte) 1).putInt(0x3c, 32);
        assertThrows(AssetFormatException.class, () -> Rac1RigidMobyCollision.decode(packed, 3, 1));
    }

    @Test
    void completeHullAddsChecksWithoutChangingWaterworksMeshDecode() throws Exception {
        var packed = Rac1LevelBytes.view(new byte[0x64]);
        packed.putInt(0x10, 0x38).putFloat(0x24, .5f);
        packed.putInt(0x40, 4).putInt(0x44, 24);
        packed.putShort(0x50, (short) 2048).putShort(0x5a, (short) 2048);
        packed.put(0x61, (byte) 2).put(0x62, (byte) 1).put(0x63, (byte) 31);
        assertEquals(Rac1RigidMobyCollision.decode(packed, 3, 1),
                Rac1RigidMobyCollision.decodeComplete(packed, 3, 1, 31));
        packed.put(0x63, (byte) 0x9f);
        assertEquals(0x9f, Rac1RigidMobyCollision.decode(packed, 3, 1).getFirst().surfaceType());
        assertThrows(AssetFormatException.class, () -> Rac1RigidMobyCollision.decodeComplete(packed, 3, 1, 31));
        packed.put(0x63, (byte) 31).putInt(0x38, 1);
        assertEquals(1, Rac1RigidMobyCollision.decode(packed, 3, 1).size());
        assertThrows(AssetFormatException.class, () -> Rac1RigidMobyCollision.decodeComplete(packed, 3, 1, 31));
        packed.putInt(0x38, 0).putInt(0x3c, 32);
        assertThrows(AssetFormatException.class, () -> Rac1RigidMobyCollision.decodeComplete(packed, 3, 1, 31));
    }

    @Test
    void keepsConnectedTopAndMovesFullBodyContactWithThePivot() throws Exception {
        var faces = new ArrayList<Rac1RigidMobyCollision.Face>();
        patch(faces, -2, 2, -2, 1.4, .005, 31); // asymmetric source-space top
        patch(faces, 2.4, 3, -1, 1, .005, 31); // disconnected face
        patch(faces, -2, 2, -2, 1.4, -.4, 31); // lower shell
        patch(faces, -3, -2, -2, 1.4, .005, 0); // touching but non-solid
        var pose = Rac1LevelMobys.affine(40, 20, 85, 0, 0, 0, 1, 1);
        var top = NovalisWaterworksMedia.supportTop(faces, pose);
        assertEquals(2, top.size());
        var support = new WaterworksStoneSupport(top);

        for (double drop : new double[]{0, 7.5, 15}) {
            var pivot = new Vec3(26.7, 83.75 - drop, 8.4);
            assertEquals(pivot.x + 1.5, support.boundsAt(pivot).maxX, 1e-8);
            var inside = pivot.add(1.25, 1, 0);
            var sweep = support.sweep(pivot, body(inside), new Vec3(0, -2, 0));
            assertFalse(sweep.embedded());
            var hit = sweep.contact().orElseThrow();
            assertEquals(pivot.y + .00375, inside.y - 2 * hit.fraction(), 1e-8);
            assertEquals(1, hit.normal().y, 1e-8);
            assertTrue(support.sweep(pivot, body(pivot.add(1.801, 1, 0)), new Vec3(0, -2, 0)).contact().isEmpty());
            var walk = support.sweep(pivot, body(pivot.add(1.25, .00375, 0)), new Vec3(.8, 0, 0));
            assertFalse(walk.embedded());
            assertTrue(walk.contact().isEmpty(), "walking off a top cannot hit an invented edge wall");
            assertTrue(support.clip(pivot, pivot.add(2, .03, 0), pivot.add(2, -.03, 0)).isEmpty());
        }
    }

    static AABB body(Vec3 feet) {
        return new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3);
    }

    private static void patch(List<Rac1RigidMobyCollision.Face> faces, double x1, double x2, double y1, double y2,
                              double z, int type) {
        var a = new Vec3(x1, y1, z);
        var b = new Vec3(x2, y1, z);
        var c = new Vec3(x2, y2, z);
        var d = new Vec3(x1, y2, z);
        faces.add(new Rac1RigidMobyCollision.Face(new Triangle(a, b, c), type));
        faces.add(new Rac1RigidMobyCollision.Face(new Triangle(a, c, d), type));
    }
}
