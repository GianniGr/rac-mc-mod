package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.ChairmanBridgeTriangleFixture;
import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class ChairmanBridgeDeploymentTest {
    private static final Triangle BAKED = new Triangle(new Vec3(8, 50, -30),
            new Vec3(9, 50, -30), new Vec3(8, 50, -31));
    private static final Triangle CAVE = new Triangle(new Vec3(40, 50, 40),
            new Vec3(41, 50, 40), new Vec3(40, 50, 41));

    @Test
    void onePublicationUsesTheSamePairForArtAndCollisionAndKeepsEveryReceiverFace() throws Exception {
        var baked = new TriangleMesh(List.of(BAKED));
        var cave = Rac1ExplosiveHits.Geometry.prepare(baked, List.of(CAVE));
        var endpoint = ChairmanBridgeTriangleFixture.endpoint(cave);
        var profile = NovalisExteriorProfile.CHAIRMAN_BRIDGE;
        var identity = new NovalisCollisionIdentity(profile.version(), profile.digests().iterator().next());
        var installed = new NovalisChairmanBridge.Installation(identity, endpoint);
        assertNull(installed.frame(cave.intact()));
        assertSame(cave.intact(), installed.compose(cave.intact()));

        installed.publish();
        assertSame(endpoint.frame(), installed.frame(cave.intact()));
        assertSame(endpoint.frame(), installed.frame(baked));
        var closedCave = installed.compose(cave.intact());
        var openCave = installed.compose(baked);
        assertEquals(122, closedCave.size());
        assertEquals(121, openCave.size());
        assertEquals(BAKED, closedCave.triangle(0));
        assertEquals(CAVE, closedCave.triangle(1));
        for (int i = 0; i < 120; i++) {
            assertEquals(closedCave.triangle(i + 2), openCave.triangle(i + 1));
        }
        var unknown = cave.intact().withAdditionalTriangles(List.of(CAVE));
        assertNull(installed.frame(unknown));
        assertSame(unknown, installed.compose(unknown));
        installed.publish();
        assertSame(closedCave, installed.compose(cave.intact()));
    }

    @Test
    void refusesToCertifyACaveAdditionThatCanChangeEndpointSupport() {
        var baked = new TriangleMesh(List.of(BAKED));
        var crossing = new Triangle(new Vec3(6, 50, -30),
                new Vec3(6.5, 50, -30), new Vec3(6, 50, -31));
        assertThrows(AssetFormatException.class, () -> ChairmanBridgeTriangleFixture.endpoint(
                Rac1ExplosiveHits.Geometry.prepare(baked, List.of(crossing))));
    }

    @Test
    void boundedNativeViewsCoverBothBanksAndOverlapTheirSeam() {
        var area = new AABB(5, 49.9, -38, 12, 55, -18);
        var views = ChairmanBridgeSweep.blockViews(area);
        assertEquals(2, views.size());
        assertEquals(area, views.getFirst().minmax(views.getLast()));
        assertTrue(views.getFirst().intersects(views.getLast()));
        for (var view : views) assertTrue(view.getZsize() <= 16);
    }
}
