package com.github.giannigr.racmc.presentation.level;

import static com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform.sourceToWorld;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Fragment;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Vertex;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelImporter;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarFloorButtonMedia;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTrackBlock;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Both-disc probe through verified import and shared CPU scene packing; requires no graphics context. */
class RilgarCourseRetailFitTest {
    private static final Matrix4f PROJECTION = new Matrix4f()
            .perspective((float) Math.toRadians(70), 16f / 9, .05f, 512);

    @TempDir Path temp;

    @Test
    void ntscFullLevel() throws Exception {
        verify("RACMC_RILGAR_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    void palFullLevel() throws Exception {
        verify("RACMC_RILGAR_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String setting, Rac1DiscRevision revision) throws Exception {
        String path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place Rilgar fixture specified");
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(Path.of(path));
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Retail source failed complete validation");
            assertEquals(revision, media.attemptResult().orElseThrow().revision());

            var profile = RilgarLevelPresentation.PROFILE;
            assertEquals(RilgarRaceCourse.LEVEL, profile.dimension());
            var selected = media.configuredPath().orElseThrow();
            long generation = media.generation();
            var disc = Rac1DiscCatalog.supported().profiles().stream()
                    .filter(candidate -> candidate.revision() == revision).findFirst().orElseThrow();
            Rac1LevelArt raw;
            try (var lease = media.lease(selected, Rac1DiscIdentity.key(revision, disc))) {
                raw = Rac1LevelImporter.load(lease, Rac1ArtLevel.RILGAR_RACE_COURSE);
                var pairs = RilgarFloorButtonMedia.read(lease);
                assertEquals(List.of(1071, 1072), pairs.stream().map(pair -> pair.button().row()).toList());
                assertEquals(List.of(1333, 1335), pairs.stream().map(pair -> pair.mirroredLeaf().row()).toList());
                assertEquals(List.of(1334, 1336), pairs.stream().map(pair -> pair.plainLeaf().row()).toList());
            }
            assertEquals(847, raw.terrain().size());
            assertEquals(1855, raw.instances().stream().filter(i -> i.key().kind() == Rac1LevelArt.SceneryKind.TIE).count());
            assertEquals(1216, raw.instances().stream().filter(i -> i.key().kind() == Rac1LevelArt.SceneryKind.SHRUB).count());
            assertEquals(7, raw.instances().stream().filter(i -> i.key().kind() == Rac1LevelArt.SceneryKind.MOBY
                    && i.key().id() == 1139).count());
            assertEquals(15, raw.instances().stream().filter(i -> i.key().kind() == Rac1LevelArt.SceneryKind.MOBY
                    && i.key().id() == 1140).count());
            assertEquals(3731, raw.visibility().maskCount());
            assertEquals(15929, raw.visibility().cellCount());
            assertSame(raw, profile.hooks().selectArt(raw));
            assertTrue(raw.instances().stream().allMatch(profile.hooks()::includes));
            var boost = raw.instances().stream().filter(i -> i.key().id() == 1139).findFirst().orElseThrow();
            for (int id : new int[] {439, 717, 877, 918, 998}) {
                var scoped = new Rac1LevelArt.Instance(boost.id(),
                        new Rac1LevelArt.ClassKey(Rac1LevelArt.SceneryKind.MOBY, id), boost.visibilityBit(),
                        boost.drawDistance(), boost.transform(), boost.bounds(), boost.lightArgb());
                assertFalse(profile.hooks().includes(scoped), "Dynamic actor submitted to the static city: " + id);
            }
            assertSame(raw, NovalisLevelDisplay.PRESENTATION.hooks().selectArt(raw));
            assertSame(raw, KerwanLevelPresentation.PROFILE.hooks().selectArt(raw));

            verifyFit(raw);
            var scene = Rac1LevelDisplay.prepare(profile, media, selected, generation);
            assertSameShape(scene, raw);
            verifyViews(scene, raw);
            media.invalidateLeases();
            assertThrows(IOException.class, () -> Rac1LevelDisplay.prepare(profile, media, selected, generation));
            System.out.printf("P124 %s LEVEL ART PASS: %,d terrain, %,d scenery, %,d pages, %,d textures, %d water strips%n",
                    revision, raw.terrain().size(), raw.instances().size(), scene.pages().size(),
                    scene.textures().size(), scene.waterSurfaces().size());
        }
    }

    private static void assertSameShape(NovalisLevelScene scene, Rac1LevelArt art) {
        assertEquals(art.terrain().size() + art.instances().size(), scene.parts().size());
        assertEquals(art.waters().size(), scene.waterSurfaces().size());
        assertTrue(scene.pages().stream().allMatch(page -> page.bytes() <= NovalisLevelScene.PAGE_BYTES));
    }

    private static void verifyFit(Rac1LevelArt art) {
        // Independent downward samples on terrain triangles retained for the actual client scene.
        // Inclined lane edges and stacked decks are witnessed independently of their centers.
        var points = List.of(
                new Site("staging", 247, 287, 76, 723),
                new Site("staging right", 241.82, 290.03, 76, 512),
                new Site("staging left", 252.18, 283.97, 76, 716),
                new Site("finish", 240.04, 274.41, 76, 723),
                new Site("first road ramp", 225, 247.5, 77.01, 813),
                new Site("descending narrow turn", 155.9, 247.94, 71.84, 573),
                new Site("descending right edge", 157.72, 250.32, 71.93, 573),
                new Site("descending left edge", 154.08, 245.56, 71.74, 573),
                new Site("west narrow road", 109.44, 275.46, 68, 156),
                new Site("west right", 110.94, 278.06, 68, 156),
                new Site("west left", 107.94, 272.86, 68, 156),
                new Site("west turn is visibly flat", 72.54, 298.68, 68, 0),
                new Site("west first jump ramp", 87, 289.5, 68.686, 119),
                new Site("west second jump ramp", 69, 323.5, 68.851, 757),
                new Site("west third jump ramp", 68, 350.8, 68.855, 194),
                new Site("west bridge above same column", 97.85, 418.15, 76, 240),
                new Site("west tunnel floor", 97.85, 418.15, 68, 469),
                new Site("north covered turn", 114.11, 458.74, 68, 249),
                new Site("interior elevated ramp", 223.4, 431, 72.512, 604),
                new Site("interior floor below ramp", 223.4, 431, 67.8, 604),
                new Site("interior side kicker", 247.8, 443.7, 67.361, 628),
                new Site("lowest bank dip", 286.4, 446.1, 62.48, 626),
                new Site("bank right rises", 297.12, 444.46, 64.43, -1),
                new Site("bank left falls", 291.70, 454.6, 63.48, -1),
                new Site("rail is below the visible deck", 310.29, 455.83, 70.18, 625),
                new Site("east raised deck", 320.89, 457.21, 71.5, 618),
                new Site("east asymmetric corner", 343.33, 400.52, 74, 409),
                new Site("return lower deck", 272.23, 328.59, 73, 586),
                new Site("return incline", 255.64, 300.66, 75.08, 612));
        for (var site : points) {
            double renderedZ = art.terrain().stream()
                    .filter(fragment -> site.fragment < 0 || fragment.id() == site.fragment)
                    .filter(fragment -> containsColumn(fragment, site))
                    .map(fragment -> visibleHeight(fragment, site.x, site.y, site.z))
                    .filter(Double::isFinite)
                    .min(Comparator.comparingDouble(height -> Math.abs(height - site.z))).orElse(Double.NaN);
            assertTrue(Double.isFinite(renderedZ), "No opaque draw triangle at " + site);
            assertEquals(site.z, renderedZ, .64, "Fit witness resolved to the wrong visible layer");
            var position = sourceToWorld(site.x, site.y, renderedZ);
            double nativeY = nativeHeight(position, .8);
            assertEquals(position.y, nativeY, .32,
                    () -> "Native top diverges from original visible " + site + " contact, " + position);
        }

        var drop = sourceToWorld(139.75, 248.5, 77);
        assertEquals(drop.y - 1.5, nativeHeight(drop, 1.5), 1.0E-8, "An invisible bridge spans the upper road gap");
        var outside = sourceToWorld(106.44, 270.26, 68);
        assertEquals(outside.y - .8, nativeHeight(outside, .8), 1.0E-8, "A barrier extends outside the narrow road");
    }

    private static boolean containsColumn(Fragment fragment, Site site) {
        var limits = fragment.mesh().bounds();
        return site.x >= limits.minX() && site.x <= limits.maxX()
                && site.y >= limits.minY() && site.y <= limits.maxY()
                && site.z >= limits.minZ() - .64 && site.z <= limits.maxZ() + .64;
    }

    private static double visibleHeight(Fragment fragment, double x, double y, double near) {
        double closest = Double.NaN;
        var mesh = fragment.mesh();
        for (var face : mesh.faces()) {
            if (face.material().alpha() == Alpha.BLEND) continue;
            var a = mesh.vertices().get(face.a());
            var b = mesh.vertices().get(face.b());
            var c = mesh.vertices().get(face.c());
            double total = area(a, b, c.x(), c.y());
            if (Math.abs(total) < 1E-8) continue;
            double u = area(b, c, x, y) / total;
            double v = area(c, a, x, y) / total;
            double w = 1 - u - v;
            if (u < -1E-8 || v < -1E-8 || w < -1E-8) continue;
            double height = u * a.z() + v * b.z() + w * c.z();
            if (Double.isNaN(closest) || Math.abs(height - near) < Math.abs(closest - near)) {
                closest = height;
            }
        }
        return closest;
    }

    private static double area(Vertex a, Vertex b, double x, double y) {
        return (b.x() - a.x()) * (y - a.y()) - (b.y() - a.y()) * (x - a.x());
    }

    private static double nativeHeight(Vec3 point, double range) {
        var start = point.add(0, range, 0);
        var end = point.add(0, -range, 0);
        var probe = new AABB(start.x - .01, start.y, start.z - .01, start.x + .01, start.y + .1, start.z + .01);
        var shapes = new ArrayList<VoxelShape>();
        for (BlockPos block : BlockPos.betweenClosed(BlockPos.containing(end), BlockPos.containing(start))) {
            shapes.add(RilgarTrackBlock.authoredShape(block).move(block.getX(), block.getY(), block.getZ()));
        }
        return start.y + Shapes.collide(Direction.Axis.Y, probe, shapes, -range * 2);
    }

    private static void verifyViews(NovalisLevelScene scene, Rac1LevelArt art) {
        var fragments = art.terrain().stream().sorted(Comparator.comparingInt(Fragment::id)).toList();
        assertVisible(scene, fragments, 723, sourceToWorld(247, 287, 78.2), 2851);
        assertVisible(scene, fragments, 469, sourceToWorld(99.02, 418.15, 70.2), 2026);
        assertVisible(scene, fragments, 240, sourceToWorld(97.82, 418.11, 78.2), 2987);
        assertVisible(scene, fragments, 625, sourceToWorld(310.29, 455.83, 72.38), 2155);
        assertAnchorView(scene, sourceToWorld(338.320007, 110.800003, 62.700001),
                sourceToWorld(332.5, 116.5, 62.0));
        assertAnchorView(scene, sourceToWorld(305.5, 208.5, 99.843),
                sourceToWorld(294.543213, 225.427826, 100.083786));
        assertAnchorView(scene, sourceToWorld(171.780, 296.250, 13.25),
                sourceToWorld(176, 296, 13.25));
        var coast = sourceToWorld(239.5, 270.5, 18);
        var belowDeck = sourceToWorld(310.29, 455.83, 67.25);
        var toward = view(scene, belowDeck, coast.subtract(belowDeck).normalize());
        assertEquals(-1, toward.mask(), "A missing L05 eye cell keeps the shared conservative viewport");
        assertTrue(fragments.stream().anyMatch(fragment -> fragment.id() == 312),
                "The staging coast's lower foreground survives the scenery selection");
    }

    private static void assertAnchorView(NovalisLevelScene scene, Vec3 feet, Vec3 toward) {
        var eye = feet.add(0, 1.62, 0);
        var view = view(scene, eye, toward.subtract(eye).normalize());
        assertTrue(scene.parts().stream().anyMatch(part -> part.bounds().distanceToSqr(feet) < 9 && view.sees(part)),
                "No nearby original geometry submitted at " + feet);
    }

    private static void assertVisible(NovalisLevelScene scene, List<Fragment> terrain,
                                      int id, Vec3 eye, int mask) {
        var fragment = terrain.stream().filter(candidate -> candidate.id() == id).findFirst().orElseThrow();
        var part = scene.parts().get(terrain.indexOf(fragment));
        var direction = part.bounds().getCenter().subtract(eye).normalize();
        var toward = view(scene, eye, direction);
        assertEquals(mask, toward.mask(), "L05 eye mask for fragment " + id);
        assertEquals(fragment.visibilityBit(), part.visibilityBit());
        assertTrue(toward.sees(part), "Viewport lost part " + id + " at its fitted elevation");
        if (!part.bounds().contains(eye)) {
            assertFalse(view(scene, eye, direction.scale(-1)).sees(part), "Viewport retained an offscreen part " + id);
        }
    }

    private static NovalisLevelView view(NovalisLevelScene scene, Vec3 eye, Vec3 forward) {
        return NovalisLevelView.from(eye, 8, scene.worldToSource(), scene.visibility(),
                new Matrix4f().lookAlong(forward.toVector3f(), new Vector3f(0, 1, 0)), PROJECTION);
    }

    private record Site(String name, double x, double y, double z, int fragment) {}
}
