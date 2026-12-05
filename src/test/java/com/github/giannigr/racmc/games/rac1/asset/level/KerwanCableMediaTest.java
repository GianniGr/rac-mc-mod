package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSourceTest.gameplay;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSourceTest.Rail;
import com.github.giannigr.racmc.games.rac1.iso.DiscProfile;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KerwanCableMediaTest {
    @TempDir Path temp;

    @Test
    void fitsAllThreeInSourceOrderWithOriginalReleaseConditions() throws Exception {
        var rails = cables();
        var mesh = mesh(rails, true);
        var profile = KerwanLevel.ORIGINAL_COLLISION;
        var fitted = KerwanCableMedia.fit(profile, mesh, gameplay(rails), "synthetic edition");
        assertEquals(3, fitted.size());
        for (int id = 0; id < rails.length; id++) {
            var rail = rails[id];
            var expected = KerwanCableLayout.fit(profile, mesh, id, world(rail.points().getFirst()),
                    world(rail.points().getLast()), world(rail.centre()), rail.radius() * KerwanLevel.BLOCKS_PER_SOURCE_UNIT);
            assertEquals(expected, fitted.get(id));
            assertEquals(5, fitted.get(id).exit().size());
            assertEquals(id == 2 ? 1 : 0, fitted.get(id).exit().stream()
                    .filter(step -> !TriangleMovement.reaches(step.accepted(), step.request())).count());
        }
        var missingReturnClip = assertThrows(IOException.class,
                () -> KerwanCableMedia.fit(profile, mesh(rails, false), gameplay(rails), "synthetic edition"));
        assertTrue(missingReturnClip.getMessage().contains("2 lacks its verified release clip"));
    }

    @Test
    void keepsCableCountOpenTwoPointDownhillAndSphereAdmission() {
        var rails = cables();
        var mesh = mesh(rails, true);
        var profile = KerwanLevel.ORIGINAL_COLLISION;
        assertThrows(AssetFormatException.class,
                () -> KerwanCableMedia.fit(profile, mesh, gameplay(rails[0], rails[1]), "synthetic edition"));
        var first = rails[0];
        rails[0] = new Rail(first.centre(), first.radius(), true, first.points());
        assertThrows(AssetFormatException.class,
                () -> KerwanCableMedia.fit(profile, mesh, gameplay(rails), "synthetic edition"));
        rails[0] = new Rail(first.centre(), first.radius(), false,
                List.of(first.points().getFirst(), first.centre(), first.points().getLast()));
        assertThrows(AssetFormatException.class,
                () -> KerwanCableMedia.fit(profile, mesh, gameplay(rails), "synthetic edition"));
        rails[0] = new Rail(first.centre(), 180, false, first.points());
        assertThrows(AssetFormatException.class,
                () -> KerwanCableMedia.fit(profile, mesh, gameplay(rails), "synthetic edition"));
        rails[0] = new Rail(first.centre(), first.radius(), false, first.points().reversed());
        var uphill = assertThrows(IOException.class,
                () -> KerwanCableMedia.fit(profile, mesh, gameplay(rails), "synthetic edition"));
        assertTrue(uphill.getMessage().contains("0 lacks its verified bounds"));
    }

    @Test
    void nonOriginalProfileStillSkipsBeforeMediaAccess() throws Exception {
        assertEquals(List.of(), KerwanCableMedia.prepare(KerwanLevel.BAKED_COLLISION, null, null));
        assertEquals(List.of(), KerwanCableMedia.prepareFromSource(KerwanLevel.BAKED_COLLISION, null, null));
    }

    @Test
    void sharesTheMandatoryVerifiedCableTableWithTheCensusWithoutDependingOnMobys() throws Exception {
        var rails = cables();
        var mesh = mesh(rails, true);
        var collision = collision(mesh);
        var level = LevelId.rac1(Rac1ArtLevel.KERWAN);
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            var image = archive(disc, gameplay(rails));
            var live = new AtomicBoolean(true);
            try (var lease = image.lease(52, live::get)) {
                var match = new MediaMatch(Optional.of(lease.discKey()), 52);
                var loaded = loadLevel(level, Game.RAC1, Slice.SERVER_COLLISION, lease, match, live::get, source -> {
                    var routes = KerwanCableMedia.prepareFromSource(KerwanLevel.ORIGINAL_COLLISION, collision, source);
                    var census = source.grindPaths().orElseThrow();
                    assertEquals(level, census.archive().level());
                    assertEquals(lease.discKey(), census.archive().verifiedEdition());
                    assertEquals(3, census.paths().size());
                    assertSame(census, source.grindPaths().orElseThrow());
                    assertThrows(AssetFormatException.class, source::gameplay);
                    return Data.of(routes);
                });
                assertEquals(KerwanCableMedia.fit(KerwanLevel.ORIGINAL_COLLISION, mesh, gameplay(rails), lease.discKey()),
                        loaded.data().value());
                assertEquals(1, image.gameplayReads);
                assertEquals(1, image.indexReads);
                assertEquals(1, image.bootReads);
            }
        }
    }

    @Test
    void missingCableTableBootFailureReleaseFailureAndRevocationStayMandatory() throws Exception {
        var rails = cables();
        var collision = collision(mesh(rails, true));
        var profile = KerwanLevel.ORIGINAL_COLLISION;
        var level = LevelId.rac1(Rac1ArtLevel.KERWAN);
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            for (var bytes : List.of(ByteBuffer.allocate(0), gameplay(), gameplay(rails[0], rails[1]))) {
                var image = archive(disc, bytes);
                try (var lease = image.lease(52, () -> true)) {
                    assertThrows(AssetFormatException.class, () -> KerwanCableMedia.prepare(profile, collision, lease));
                }
            }
            var image = archive(disc, gameplay(rails));
            image.invalidBoot = true;
            try (var lease = image.lease(52, () -> true)) {
                assertThrows(AssetFormatException.class, () -> KerwanCableMedia.prepare(profile, collision, lease));
                assertEquals(1, image.bootReads);
            }
            image.invalidBoot = false;
            var live = new AtomicBoolean(true);
            try (var lease = image.lease(52, live::get)) {
                var noClip = collision(mesh(rails, false));
                assertThrows(IOException.class, () -> KerwanCableMedia.prepare(profile, noClip, lease));
                assertThrows(IOException.class, () -> loadLevel(level, Game.RAC1, Slice.CLIENT_COLLISION, lease,
                        new MediaMatch(Optional.empty(), 52), () -> true, source -> {
                            KerwanCableMedia.prepareFromSource(profile, collision, source);
                            try {
                                Thread.currentThread().interrupt();
                                assertThrows(InterruptedIOException.class, source::grindPaths);
                            } finally {
                                Thread.interrupted();
                            }
                            live.set(false);
                            assertThrows(IOException.class, source::grindPaths);
                            return Data.of(Boolean.TRUE);
                        }));
            }
        }
    }

    private SyntheticGameplayArchive archive(DiscProfile disc, ByteBuffer rails) throws Exception {
        return new SyntheticGameplayArchive(Files.createTempFile(temp, "kerwan", ".stamp"), disc, rails, false);
    }

    private static Rac1StaticCollision.Result collision(TriangleMesh mesh) {
        return new Rac1StaticCollision.Result(mesh, java.util.Collections.nCopies(mesh.size(), 0), List.of(), List.of(),
                Optional.empty(), KerwanLevel.ORIGINAL_COLLISION.digests().iterator().next(),
                new Rac1StaticCollision.Census(0, 0, 0, 0, 0, 0, Map.of()), mesh.size(), KerwanLevel.BLOCKS_PER_SOURCE_UNIT);
    }

    private static Rail[] cables() {
        return new Rail[] { cable(102, 62, 56, 32), cable(122, 64, 59, 35), cable(142, 60, 53, 38) };
    }

    private static Rail cable(float y, float top, float bottom, float radius) {
        return new Rail(new Point(230, y, (top + bottom) / 2), radius, false,
                List.of(new Point(200, y, top), new Point(260, y, bottom)));
    }

    private static TriangleMesh mesh(Rail[] rails, boolean returnClip) {
        var triangles = new ArrayList<Triangle>();
        for (int i = 0; i < rails.length; i++) {
            var start = world(rails[i].points().getFirst());
            var end = world(rails[i].points().getLast());
            double entryY = start.y - KerwanCableLayout.HAND_RISE - .34;
            floor(triangles, start.x - 1, start.x + 1.8, entryY, start.z);
            double landingY = end.y - KerwanCableLayout.HAND_RISE - 1;
            floor(triangles, end.x - 2, end.x + 8, landingY, end.z);
            if (i == 2 && returnClip) {
                // Clear the swept endpoint, but stop the first horizontal release step.
                double wallX = end.x - KerwanCableLayout.HAND_FORWARD + .3000004;
                var a = new Vec3(wallX, landingY, end.z - 2);
                var b = new Vec3(wallX, landingY + 4, end.z - 2);
                var c = new Vec3(wallX, landingY + 4, end.z + 2);
                var d = new Vec3(wallX, landingY, end.z + 2);
                triangles.add(new Triangle(a, b, c));
                triangles.add(new Triangle(a, c, d));
            }
        }
        return new TriangleMesh(triangles);
    }

    private static void floor(List<Triangle> triangles, double left, double right, double y, double z) {
        var a = new Vec3(left, y, z - 2);
        var b = new Vec3(right, y, z - 2);
        var c = new Vec3(right, y, z + 2);
        var d = new Vec3(left, y, z + 2);
        triangles.add(new Triangle(a, b, c));
        triangles.add(new Triangle(a, c, d));
    }

    private static Vec3 world(Point point) {
        return KerwanLevel.sourceToWorld(point.x(), point.y(), point.z());
    }
}
