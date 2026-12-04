package com.github.giannigr.racmc.asset.level;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.aridia.AridiaLevel;
import com.github.giannigr.racmc.aridia.AridiaLiftRoutes;
import com.github.giannigr.racmc.aridia.AridiaVersaTargets;
import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatforms;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AridiaNativeLevelTest {
    @Test
    void aridiaLiquidRejectsAnUnpinnedOverlayOfTheCorrectSize() {
        assertThrows(AssetFormatException.class, () -> AridiaLiquidMedia.decode(ByteBuffer.allocate(1_706_252)));
    }

    @Test
    void productionReadersFitTheLandingAndSeparateTheQuicksand(@TempDir Path temp) throws Exception {
        String path = System.getProperty("racmc.isoImage");
        assumeTrue(path != null, "Requires a locally verified RaC1 disc");
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused.path"))) {
            long start = System.nanoTime();
            media.verifyTemporarily(Path.of(path)).get(90, TimeUnit.SECONDS);
            try (var lease = media.leaseCurrent()) {
                var art = Rac1LevelImporter.load(lease, Rac1ArtLevel.ARIDIA);
                assertTrue(art.waters().isEmpty());
                if (lease.revision() == Rac1DiscRevision.NTSC_U_V1_00) {
                    assertEquals(new AridiaLiquidMedia.Controller(0x2ea198, 0x2a4058, 0x24f748, 0x24fa80),
                            art.aridiaLiquid().orElseThrow());
                } else {
                    assertTrue(art.aridiaLiquid().isEmpty());
                }
                var collision = Rac1StaticCollision.load(lease, AridiaLevel.SOURCE_LEVEL_ID, AridiaLevel.COLLISION);
                System.out.printf("%s art=%s/%s/%s collision=%s bounds=%s elapsed=%.3fs%n",
                        lease.revision(), art.terrain().size(), art.instances().size(), art.textures().size(),
                        collision.geometrySha256(), collision.solidBounds(),
                        (System.nanoTime() - start) / 1e9);
                assertEquals(695, art.terrain().size());
                assertEquals(4987, art.instances().size());
                assertEquals(255, art.textures().size());
                assertTrue(art.waters().isEmpty());
                assertEquals(44_131, collision.mesh().size());
                assertTrue(AridiaLevel.ORIGINAL_COLLISION.digests().contains(collision.geometrySha256()));
                assertTrue(collision.solidBounds().filter(AridiaLevel.ORIGINAL_COLLISION.footprint()::contains).isPresent());
                assertFalse(collision.mesh().overlaps(new AABB(AridiaLevel.DEPARTURE_MARKER)));
                assertEquals(1026, collision.contactFaces().size());
                assertTrue(collision.waterFaces().isEmpty());
                assertTrue(collision.contactFaces().stream().allMatch(face -> (face.surfaceType() & 31) == 3));
                var mud = new TriangleMesh(collision.contactFaces().stream().map(Rac1StaticCollision.ContactFace::triangle)
                        .toList());
                var from = AridiaLevel.sourceToWorld(228.268, 154.804, 27);
                assertTrue(mud.clip(from, from.add(0, -3, 0)).isPresent());
                assertTrue(collision.mesh().clip(from, from.add(0, -3, 0)).isEmpty());

                AABB body = AridiaLevel.arrivalBody();
                var down = new Vec3(0, -.5, 0);
                var fit = collision.mesh().sweep(body.move(0, .35, 0), down).contact().orElseThrow();
                System.out.printf("arrival fit %.10f overlaps=%s supports=%s%n", 65 + .35 - .5 * fit.fraction(),
                        collision.mesh().overlaps(body), TriangleMovement.supported(collision.mesh(), body, .03));
                assertTrue(TriangleMovement.supported(collision.mesh(), body, .03));
                assertFalse(collision.mesh().overlaps(body));
                assertFalse(mud.overlaps(body));
                NovalisPlatforms.validateOriginal(collision.mesh(), AridiaLiftRoutes.ALL);

                var admitted = AridiaLevel.ORIGINAL_COLLISION.loader().load(lease);
                assertEquals(collision.mesh().size() + 8, admitted.mesh().size());
                for (var belt : new Vec3[]{new Vec3(90, 308, 39), new Vec3(172, 234, 31),
                        new Vec3(160, 268, 33), new Vec3(76, 294, 44.93988037109375)}) {
                    var above = AridiaLevel.sourceToWorld(belt.x, belt.y, belt.z + .8);
                    var cast = above.add(0, -1, 0);
                    assertTrue(collision.mesh().clip(above, cast).isEmpty());
                    var hit = admitted.mesh().clip(above, cast).orElseThrow();
                    assertEquals(.3357, hit.point().y - above.y + .8, 1e-7);
                    assertTrue(hit.normal().y > .99);
                }
                for (var target : AridiaVersaTargets.ALL) {
                    int row = (int) target.identity().placement().getLeastSignificantBits();
                    var artTarget = art.instances().stream()
                            .filter(instance -> instance.key().kind() == Rac1LevelArt.SceneryKind.MOBY)
                            .filter(instance -> instance.id() == row).findFirst().orElseThrow();
                    assertEquals(target.kind().classId(), artTarget.key().id());
                    var pivot = artTarget.transform();
                    assertTrue(target.anchor().distanceTo(AridiaLevel.sourceToWorld(pivot.x(), pivot.y(), pivot.z()))
                            < .00004, "Target row " + row + " must align with the draw placement");
                }
            }
        }
    }
}
