package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.ClassKey;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.SceneryKind;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Transform;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.WaterCoverage;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelFog;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiquidGrid;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiquidGridFixtures;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarSeaMedia;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.junit.jupiter.api.Test;

class RilgarLevelPresentationTest {
    @Test
    void excludesEveryDoorPartEvenWhenOnlyOnePartIsPresent() {
        var hooks = RilgarLevelPresentation.PROFILE.hooks();
        for (var door : List.of(moby(1071, 830), moby(1072, 830), moby(1333, 895), moby(1334, 895),
                moby(1335, 895), moby(1336, 895))) {
            assertFalse(hooks.includes(door), "door row " + door.id());
            assertFalse(hooks.isAcceptedRigidPart(door), "door row " + door.id());
        }
        assertTrue(hooks.isAcceptedRigidPart(moby(1327, 877)));
        assertTrue(hooks.includes(moby(1384, 1140)));
    }

    @Test
    void submitsMatchingPalAndNtscArtWithItsImageCameraGateFogAndHeight() {
        var hooks = RilgarLevelPresentation.PROFILE.hooks();
        var image = Rac1LiquidGridFixtures.image();
        var grid = new Rac1LiquidGrid(60, 160_000, List.of(block(0, 0)));
        var fog = new RilgarSeaMedia.Fog(10_000, 260_080, 255, 0, 0x14);
        var sea = new RilgarSeaMedia.Sea(grid, new RilgarSeaMedia.Animation(15, List.of()), fog, List.of(11));
        var box = new RilgarSeaMedia.CameraExclusion(11, new Vec3(0, 0, 60),
                new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
        var blocked = new NovalisLevelLiquidGridRender.Frame(new Vec3(1, 0, 60), 90, true);
        var outside = new NovalisLevelLiquidGridRender.Frame(new Vec3(1.02, 0, 60), 90, true);
        for (var revision : List.of(Rac1DiscRevision.NTSC_U_V1_00, Rac1DiscRevision.PAL_V2_00)) {
            var supplied = Optional.of(new RilgarSeaMedia.Presentation(sea, image, List.of(box), revision));
            var bay = art(Rac1ArtLevel.RILGAR_RACE_COURSE, revision, supplied);
            assertEquals(WaterCoverage.AUTHORED_LIQUID_GRID, bay.waterCoverage().get(879));
            var input = hooks.liquidGrids(bay).getFirst();
            assertSame(image, input.image());
            assertEquals(new Rac1LevelFog(0x14, 10_000 / 1024f, 260_080 / 1024f, 255, 0), input.fog());
            var group = input.groups().getFirst();
            assertSame(grid, group.grid());
            assertFalse(group.cameraAllows().test(blocked));
            assertTrue(group.cameraAllows().test(outside));
            assertEquals(revision == Rac1DiscRevision.PAL_V2_00 ? 60 : 61.25, group.height().applyAsDouble(outside), .001);

            var other = revision == Rac1DiscRevision.PAL_V2_00 ? Rac1DiscRevision.NTSC_U_V1_00 : Rac1DiscRevision.PAL_V2_00;
            var mismatch = art(Rac1ArtLevel.RILGAR_RACE_COURSE, other, supplied);
            assertTrue(mismatch.rilgarSea().isEmpty());
            assertEquals(WaterCoverage.UNSUPPORTED_LIQUID_GRID, mismatch.waterCoverage().get(879));
            assertTrue(hooks.liquidGrids(mismatch).isEmpty());
            assertTrue(hooks.liquidGrids(art(Rac1ArtLevel.ARIDIA, revision, supplied)).isEmpty());
            assertTrue(hooks.liquidGrids(art(Rac1ArtLevel.RILGAR_RACE_COURSE, revision, Optional.empty())).isEmpty());
        }
    }

    @Test
    void sharedPassRangesInSourceSpaceThenTestsCurrentWorldBoundsWithoutReordering() {
        var grid = new Rac1LiquidGrid(60, 400, List.of(block(0, 100), block(1, 3), block(2, 1), block(3, 10)));
        var sourceToWorld = new Matrix4d().translation(10, 20, 30).rotateX(-Math.PI / 2).scale(2);
        var tested = new ArrayList<Double>();
        var visible = NovalisLevelLiquidGridRender.visibleBlocks(grid, new Vec3(0, 0, 60), 61, sourceToWorld, bounds -> {
            assertEquals(142, bounds.getCenter().y, .002);
            tested.add(bounds.getCenter().x);
            return bounds.getCenter().x < 20;
        });
        assertEquals(List.of(16.0, 12.0, 30.0), tested);
        assertEquals(List.of(1, 2), visible.stream().map(Rac1LiquidGrid.Block::id).toList());
        assertTrue(NovalisLevelLiquidGridRender.visibleBlocks(grid, new Vec3(0, 0, 60), 80,
                sourceToWorld, bounds -> { throw new AssertionError("Out-of-range strip reached frustum"); }).isEmpty());
    }

    @Test
    void clocksRgbAndBobbingAtSourceTicksAndKeepsTheHoverboardOffset() {
        assertEquals(0, NovalisLevelLiquidGridRender.sourceTick(200, 200, 0, 3));
        assertEquals(2, NovalisLevelLiquidGridRender.sourceTick(200, 200, .75f, 3));
        assertEquals(15, NovalisLevelLiquidGridRender.sourceTick(205, 200, 0, 3));
        float low = RilgarLevelPresentation.bayHeight(90, false);
        float high = RilgarLevelPresentation.bayHeight(270, false);
        assertEquals(59.25, low, .001);
        assertEquals(59.75, high, .001);
        assertEquals(low + 2, RilgarLevelPresentation.bayHeight(90, true));
        assertEquals(low, RilgarLevelPresentation.bayHeight(450, false));
    }

    @Test
    void palMotionPolicyKeepsAuthoredHeightWhileFxUsesNominalSourceTicks() {
        assertEquals(15, NovalisLevelLiquidGridRender.sourceTick(206, 200, 0, 2.5));
        var pal = Rac1DiscRevision.PAL_V2_00;
        assertEquals(60f, RilgarLevelPresentation.bayHeight(pal, 60f, 90, false));
        assertEquals(60f, RilgarLevelPresentation.bayHeight(pal, 60f, 270, true));
        assertEquals(RilgarLevelPresentation.bayHeight(90, true),
                RilgarLevelPresentation.bayHeight(Rac1DiscRevision.NTSC_U_V1_00, 60f, 90, true));
    }

    private static Rac1LevelArt art(Rac1ArtLevel level, Rac1DiscRevision revision,
                                    Optional<RilgarSeaMedia.Presentation> sea) {
        return new Rac1LevelArt(level, 1, revision, new Bounds(0, 0, 0, 1, 1, 1), List.of(),
                Map.of(), List.of(), Map.of(), null, null, List.of(), sea, Optional.empty());
    }

    private static Rac1LiquidGrid.Block block(int id, float x) {
        return new Rac1LiquidGrid.Block(id, x, 0, List.of(
                new Rac1LiquidGrid.Vertex(x - 1, -1, 0, 0, 0x80808080),
                new Rac1LiquidGrid.Vertex(x + 1, -1, 1, 0, 0x80808080),
                new Rac1LiquidGrid.Vertex(x, 1, .5f, 1, 0x80808080)));
    }

    private static Instance moby(int row, int classId) {
        return new Instance(row, new ClassKey(SceneryKind.MOBY, classId), 0, 100,
                new Transform(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0),
                new Bounds(0, 0, 0, 1, 1, 1), List.of());
    }
}
