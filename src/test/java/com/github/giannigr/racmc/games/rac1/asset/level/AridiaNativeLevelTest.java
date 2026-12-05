package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.view;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLiftRoutes;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaVersaTargets;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.games.rac1.disc.Rac1CoreIndex;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AridiaNativeLevelTest {
    private static final AridiaLiquidMedia.Controller NTSC =
            new AridiaLiquidMedia.Controller(0x2ea198, 0x2a4058, 0x24f748, 0x24fa80);
    private static final AridiaLiquidMedia.Controller PAL =
            new AridiaLiquidMedia.Controller(0x2eb5d0, 0x2a5238, 0x250720, 0x250a58);

    @Test
    void aridiaLiquidRejectsUnpinnedOverlaysAndUnknownEditions() {
        assertThrows(AssetFormatException.class, () ->
                AridiaLiquidMedia.decode(view(new byte[1_706_252]), Rac1DiscRevision.NTSC_U_V1_00));
        assertThrows(AssetFormatException.class, () ->
                AridiaLiquidMedia.decode(view(new byte[1_711_452]), Rac1DiscRevision.PAL_V2_00));
        var denied = assertThrows(AssetFormatException.class, () ->
                AridiaLiquidMedia.decode(ByteBuffer.allocate(0), null));
        assertTrue(denied.getMessage().contains("Unverified Aridia liquid edition"));
    }

    @Test
    void aridiaControllerChecksEachEditionAtItsOwnCallSites() throws Exception {
        var ntscSections = controllerSections(NTSC, 0x2a40d8, 0x2a48ac, 0x2a48b4);
        var palSections = controllerSections(PAL, 0x2a52b8, 0x2a5a8c, 0x2a5a94);
        assertEquals(NTSC, AridiaLiquidMedia.controller(ntscSections, Rac1DiscRevision.NTSC_U_V1_00));
        assertEquals(PAL, AridiaLiquidMedia.controller(palSections, Rac1DiscRevision.PAL_V2_00));
        assertThrows(AssetFormatException.class, () ->
                AridiaLiquidMedia.controller(palSections, Rac1DiscRevision.NTSC_U_V1_00));
        // A matching class table alone cannot admit PAL with an altered draw call.
        var text = palSections.get(6);
        text.data().putInt(0x2a5a94 - text.address(), 0x0c000000 | NTSC.drawBlocks() >>> 2);
        assertThrows(AssetFormatException.class, () ->
                AridiaLiquidMedia.controller(palSections, Rac1DiscRevision.PAL_V2_00));
    }

    private static List<Rac1LevelWater.Section> controllerSections(AridiaLiquidMedia.Controller controller,
            int initCall, int cullCall, int drawCall) {
        var sections = new ArrayList<Rac1LevelWater.Section>(Collections.nCopies(7, null));
        var table = view(new byte[24]);
        table.putInt(0, 854).putInt(4, controller.update()).putInt(12, -1);
        sections.set(3, new Rac1LevelWater.Section(0, table));
        var text = view(new byte[drawCall - initCall + 8]);
        text.putInt(0, 0x0c000000 | controller.initializeTable() >>> 2)
                .putInt(cullCall - initCall, 0x0c000000 | controller.cullBlocks() >>> 2)
                .putInt(drawCall - initCall, 0x0c000000 | controller.drawBlocks() >>> 2);
        sections.set(6, new Rac1LevelWater.Section(initCall, text));
        return sections;
    }

    @Test
    void aridiaMudScalesTheSourceLanesWithoutChangingTheirOrder() throws Exception {
        var source = view(new byte[Rac1LiquidGrid.ST_BYTES]);
        source.putFloat(0, 6).putFloat(4, -12).putFloat(8, 24);
        var scaled = AridiaLiquidMedia.scaledSt(source);
        assertEquals(1, scaled.getFloat(0));
        assertEquals(-2, scaled.getFloat(4));
        assertEquals(4, scaled.getFloat(8));
        assertEquals(6, source.getFloat(0));
        source.putFloat(4, Float.NaN);
        assertThrows(AssetFormatException.class, () -> AridiaLiquidMedia.scaledSt(source));
    }

    @Test
    void aridiaMudIncludesTheAuthoredCameraVolumes() throws Exception {
        int stride = Rac1LevelMobys.STRIDE;
        var placements = view(new byte[714 * stride]);
        int row = 713 * stride;
        placements.putInt(row, stride).putInt(row + 0x18, 854).putInt(row + 0x58, 655);
        int pvar = 0x100, data = pvar + 656 * 8, cuboids = data + 16;
        var gameplay = view(new byte[cuboids + 16 + 50 * 128]);
        gameplay.putInt(0x54, pvar).putInt(0x58, data).putInt(0x60, cuboids).putInt(cuboids, 50);
        gameplay.putInt(pvar + 655 * 8 + 4, 12);
        gameplay.putInt(data, 46).putInt(data + 4, 48).putInt(data + 8, 49);
        for (int id : List.of(46, 48, 49)) {
            int cube = cuboids + 16 + id * 128;
            gameplay.putFloat(cube, 1).putFloat(cube + 0x14, 1).putFloat(cube + 0x28, 1);
            gameplay.putFloat(cube + 0x30, id);
            gameplay.putFloat(cube + 0x40, 1).putFloat(cube + 0x54, 1).putFloat(cube + 0x68, 1);
        }
        var digests = List.of(
                "ac288e4efd8a251b675108c3c587cf6c5af851b67dc7a43a7955153e0ff80205",
                "f7214a19d7a85d9f3bce62d86b9ad99bbf088549a5e7e20fd04f765e2734759a",
                "0275de02d231eaf1a1f1e2618f730d7413117870ee4144bcf16d3bbacb080d33");
        var volumes = AridiaLiquidMedia.cameraVolumes(gameplay, placements, digests);
        var group = new AridiaLiquidMedia.Group(new Rac1LiquidGrid(24, 160_000, List.of()), volumes.getFirst());
        assertTrue(group.cameraAllows(47, 0, 0)); // Inclusive face on the original cuboid.
        assertFalse(group.cameraAllows(48, 0, 0));
        gameplay.putInt(data, -1);
        assertThrows(AssetFormatException.class, () -> AridiaLiquidMedia.cameraVolumes(gameplay, placements, digests));
        gameplay.putInt(data, 46);
        gameplay.putFloat(cuboids + 16 + 46 * 128 + 0x30, 45);
        var denied = assertThrows(AssetFormatException.class,
                () -> AridiaLiquidMedia.cameraVolumes(gameplay, placements, digests));
        assertTrue(denied.getMessage().contains("Unverified Aridia mud cuboid transform"));
    }

    @Test
    void aridiaMudAnimationChecksTheExactBankAndWrapsAtSixtyFourFrames() throws Exception {
        int base = 0x100, pixelsA = 0x400, pixelsB = 0x1400;
        var index = view(new byte[0x100 + 106 * 16]);
        var core = new byte[0x2500];
        index.putInt(0x58, 106).putInt(0x5c, 0x100).putInt(0x68, base).putInt(0x8c, core.length);
        for (int id = 40; id < 104; id++) {
            int row = 0x100 + id * 16;
            index.putInt(row + 4, (id & 1) == 0 ? pixelsA : pixelsB).putInt(row + 8, 64).putInt(row + 12, 64);
        }
        core[base + 4] = (byte) 200;
        core[base + 7] = (byte) 128;
        core[base + 9] = 100;
        core[base + 10] = 50;
        core[base + 11] = (byte) 128;
        Arrays.fill(core, base + pixelsA, base + pixelsA + 4096, (byte) 1);
        Arrays.fill(core, base + pixelsB, base + pixelsB + 4096, (byte) 2);
        var coreIndex = Rac1CoreIndex.parse(index.array());
        String fixtureCensus = "14f5499177fee58cf69cffb692b00883e22e98b53bebf94d0ac95750270c63de";
        var image = Rac1LevelTextures.verifiedSharedPaletteAnimation(index, coreIndex, core, 40, 64, 30, fixtureCensus);
        var rgb = new byte[Rac1LiquidGridImage.RGB_BYTES];
        image.writeRgb24(0, rgb);
        assertArrayEquals(new byte[]{(byte) 200, 0, 0}, Arrays.copyOf(rgb, 3));
        image.writeRgb24(15, rgb);
        assertArrayEquals(new byte[]{100, 50, 25}, Arrays.copyOf(rgb, 3));
        image.writeRgb24(63 * 30, rgb);
        assertArrayEquals(new byte[]{0, 100, 50}, Arrays.copyOf(rgb, 3));
        image.writeRgb24(64 * 30, rgb);
        assertArrayEquals(new byte[]{(byte) 200, 0, 0}, Arrays.copyOf(rgb, 3));

        core[base + pixelsA] = 3;
        assertThrows(AssetFormatException.class, () ->
                Rac1LevelTextures.verifiedSharedPaletteAnimation(index, coreIndex, core, 40, 64, 30, fixtureCensus));
        core[base + pixelsA] = 1;
        index.putInt(0x100 + 41 * 16, pixelsA);
        assertThrows(AssetFormatException.class, () ->
                Rac1LevelTextures.verifiedSharedPaletteAnimation(index, coreIndex, core, 40, 64, 30, fixtureCensus));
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
                assertEquals(lease.revision() == Rac1DiscRevision.PAL_V2_00 ? PAL : NTSC, art.aridiaLiquid().orElseThrow());
                var groups = art.aridiaMudGeometry().orElseThrow().groups();
                assertTrue(art.aridiaMud().orElseThrow().image().isPresent());
                assertEquals(Rac1LevelArt.WaterCoverage.AUTHORED_LIQUID_GRID, art.waterCoverage().get(854));
                assertEquals(List.of(57, 31, 20, 17, 2, 1, 8),
                        groups.stream().map(group -> group.grid().blocks().size()).toList());
                assertEquals(List.of(46, 48, 48, 48, 48, 48, 49),
                        groups.stream().map(group -> group.cameraVolume().cuboid()).toList());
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
