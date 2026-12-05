package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Class 729's placed triangle section, isolated from production activation and scene rendering. */
class NovalisCaveWallPrototypeTest {
    private static final int PRIMITIVE_BYTES = 5 * 32;
    private static final int VERTEX_BYTES = 224 * 8;
    private static final int FACE_BYTES = 332 * 4;
    private static final int HEADER_BYTES = 16;
    private static final int VERTICES_AT = HEADER_BYTES + PRIMITIVE_BYTES;
    private static final int FACES_AT = VERTICES_AT + VERTEX_BYTES;
    private static final Rac1CollisionProfile.Transform EXTERIOR = NovalisLevel.EXTERIOR_COLLISION.transform();
    @TempDir Path temp;

    @Test void appendsOnlyOwnedFacesAndKeepsBakedObstructions() throws Exception {
        var collision = synthetic();
        var pose = Rac1LevelMobys.affine(162.5303192138672, 136.3934783935547, 60, 0, 0, 0, 1, 1);
        var wall = NovalisCaveWallMedia.decodeTriangles(collision, 1, pose);
        assertEquals(1, wall.size());
        var pivot = place(pose, 0, 0, 0);
        var behind = new TriangleMesh.Triangle(pivot.add(2, 0, 0), pivot.add(2, 0, -.75),
                pivot.add(2, .75, 0));
        var baked = new TriangleMesh(List.of(behind));
        var intact = baked.withAdditionalTriangles(wall);
        var from = pivot.add(-1, .2, -.2);
        var to = from.add(4, 0, 0);
        assertEquals(1, intact.clip(from, to).orElseThrow().triangleId());
        assertEquals(0, baked.clip(from, to).orElseThrow().triangleId());
        assertEquals(0, intact.clip(to, from).orElseThrow().triangleId());
        var body = new AABB(from.add(0, -.05, -.05), from.add(.10, .05, .05));
        assertEquals(1, intact.sweep(body, to.subtract(from)).contact().orElseThrow().triangleId());
        assertEquals(0, baked.sweep(body, to.subtract(from)).contact().orElseThrow().triangleId());
    }

    @Test void rejectsTruncatedAndOutOfRangeFaceData() {
        var pose = Rac1LevelMobys.affine(0, 0, 0, 0, 0, 0, 1, 1);
        var collision = synthetic();
        collision.limit(collision.limit() - 1);
        assertThrows(AssetFormatException.class, () -> NovalisCaveWallMedia.decodeTriangles(collision, 1, pose));
        collision.limit(collision.capacity());
        collision.put(FACES_AT + 2, (byte) 224);
        assertThrows(AssetFormatException.class, () -> NovalisCaveWallMedia.decodeTriangles(collision, 1, pose));
    }

    @Test void rejectsInvalidClassScale() {
        var pose = Rac1LevelMobys.affine(0, 0, 0, 0, 0, 0, 1, 1);
        var collision = synthetic();
        assertThrows(AssetFormatException.class, () -> NovalisCaveWallMedia.decodeTriangles(collision, 0, pose));
        assertThrows(AssetFormatException.class, () -> NovalisCaveWallMedia.decodeTriangles(collision, Double.NaN, pose));
        assertThrows(AssetFormatException.class,
                () -> NovalisCaveWallMedia.decodeTriangles(collision, Double.MAX_VALUE, pose));
    }

    @Test void ntsc() throws Exception {
        verify("RACMC_COLLISION_NTSC_ISO", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test void pal() throws Exception {
        verify("RACMC_COLLISION_PAL_ISO", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String variable, Rac1DiscRevision revision) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), variable + " not supplied");
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused"))) {
            media.verifyTemporarily(Path.of(selection)).get(3, TimeUnit.MINUTES);
            try (var lease = media.leaseCurrent()) {
                assertEquals(revision, lease.revision());
                var geometry = NovalisCaveWallMedia.read(lease);
                var baked = Rac1StaticCollision.load(lease, NovalisLevel.SOURCE_LEVEL_ID,
                        NovalisLevel.EXTERIOR_COLLISION).mesh();
                var intact = baked.withAdditionalTriangles(geometry);
                assertEquals(baked.size() + geometry.size(), intact.size());

                var from = new Vec3(-48.296058, 63.840689, 27.732470);
                var to = new Vec3(-45.110705, 64.343504, 31.553557);
                var point = new Vec3(-46.144171, 64.180369, 30.313831);
                checkSegment(baked, intact, from, to, point);
                checkSegment(baked, intact, to, from, point);
                lease.checkValid();
            }
        }
    }

    private static void checkSegment(TriangleMesh baked, TriangleMesh intact, Vec3 from, Vec3 to, Vec3 expected) {
        assertTrue(baked.clip(from, to).isEmpty());
        var hit = intact.clip(from, to).orElseThrow();
        assertTrue(hit.triangleId() >= baked.size());
        assertEquals(0, hit.point().distanceTo(expected), 2e-6);
    }

    private static Vec3 place(Rac1LevelArt.Transform pose, double x, double y, double z) {
        return EXTERIOR.sourceToWorld(pose.worldX(x, y, z), pose.worldY(x, y, z), pose.worldZ(x, y, z));
    }

    private static ByteBuffer synthetic() {
        var collision = Rac1LevelBytes.view(new byte[FACES_AT + FACE_BYTES]);
        collision.putInt(4, PRIMITIVE_BYTES).putInt(8, FACE_BYTES).putInt(12, VERTEX_BYTES);
        collision.putShort(VERTICES_AT + 8 + 2, (short) 1024);
        collision.putShort(VERTICES_AT + 16 + 4, (short) 1024);
        collision.put(FACES_AT + 1, (byte) 1).put(FACES_AT + 2, (byte) 2);
        return collision;
    }
}
