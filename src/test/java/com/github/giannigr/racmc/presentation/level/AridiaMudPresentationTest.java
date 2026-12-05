package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.AridiaLiquidMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Face;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Fragment;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Material;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Mesh;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Vertex;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.WaterCoverage;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelFog;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiquidGrid;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiquidGridFixtures;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarSeaMedia.CameraExclusion;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AridiaMudPresentationTest {
    private static final AridiaLiquidMedia.Controller NTSC =
            new AridiaLiquidMedia.Controller(0x2ea198, 0x2a4058, 0x24f748, 0x24fa80);
    private static final AridiaLiquidMedia.Controller PAL =
            new AridiaLiquidMedia.Controller(0x2eb5d0, 0x2a5238, 0x250720, 0x250a58);

    @ParameterizedTest
    @EnumSource(Rac1DiscRevision.class)
    void submitsSevenOrderedGroupsWithEditionClockAndOwnHeightAndInclusionGate(Rac1DiscRevision revision)
            throws InterruptedException {
        var image = Rac1LiquidGridFixtures.image();
        var groups = new ArrayList<AridiaLiquidMedia.Group>();
        int[] gates = {46, 48, 48, 48, 48, 48, 49};
        for (int i = 0; i < gates.length; i++) {
            int id = gates[i];
            var volume = new CameraExclusion(id, new Vec3(id * 10, 0, 0),
                    new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
            groups.add(new AridiaLiquidMedia.Group(new Rac1LiquidGrid(24 + i, 160_000, List.of()), volume));
        }
        var geometry = new AridiaLiquidMedia.Geometry(groups);
        var mud = new AridiaLiquidMedia.Mud(geometry, Optional.of(image));
        var hooks = AridiaLevelPresentation.PROFILE.hooks();
        boolean pal = revision == Rac1DiscRevision.PAL_V2_00;
        var controller = pal ? PAL : NTSC;
        var art = art(Rac1ArtLevel.ARIDIA, revision, controller, mud);
        assertEquals(WaterCoverage.AUTHORED_LIQUID_GRID, art.waterCoverage().get(854));
        var scene = NovalisLevelScene.prepare(art, new Matrix4d(), 1, hooks);
        assertEquals(pal ? 2.5 : 3, scene.sourceFramesPerTick());
        assertEquals(30, NovalisLevelLiquidGridRender.sourceTick(pal ? 12 : 10, 0, 0, scene.sourceFramesPerTick()));
        assertEquals(1, scene.liquidGrids().size());
        var input = scene.liquidGrids().getFirst();
        assertSame(image, input.image());
        assertEquals(new Rac1LevelFog(0x0f0f19, 0, 260_080 / 1024f, 255, 0), input.fog());
        assertEquals(groups.stream().map(AridiaLiquidMedia.Group::grid).toList(),
                input.groups().stream().map(NovalisLevelLiquidGridRender.Group::grid).toList());
        for (int i = 0; i < gates.length; i++) {
            var group = input.groups().get(i);
            double x = gates[i] * 10;
            var edge = new NovalisLevelLiquidGridRender.Frame(new Vec3(x + 1, 0, 0), 30, true);
            assertTrue(group.cameraAllows().test(edge));
            assertFalse(group.cameraAllows().test(new NovalisLevelLiquidGridRender.Frame(new Vec3(x + 2, 0, 0), 30, false)));
            assertEquals(24 + i, group.height().applyAsDouble(edge));
        }
        var wrongController = art(Rac1ArtLevel.ARIDIA, revision, pal ? NTSC : PAL, mud);
        assertEquals(WaterCoverage.UNSUPPORTED_LIQUID_GRID, wrongController.waterCoverage().get(854));
        assertTrue(hooks.liquidGrids(wrongController).isEmpty());
        assertTrue(hooks.liquidGrids(art(Rac1ArtLevel.ARIDIA, null, controller, mud)).isEmpty());
        assertTrue(hooks.liquidGrids(art(Rac1ArtLevel.NOVALIS, revision, controller, mud)).isEmpty());
        var withoutFrames = art(Rac1ArtLevel.ARIDIA, revision, controller,
                new AridiaLiquidMedia.Mud(geometry, Optional.empty()));
        assertSame(geometry, withoutFrames.aridiaMudGeometry().orElseThrow());
        assertEquals(WaterCoverage.UNSUPPORTED_LIQUID_GRID, withoutFrames.waterCoverage().get(854));
        assertTrue(hooks.liquidGrids(withoutFrames).isEmpty());
    }

    private static Rac1LevelArt art(Rac1ArtLevel level, Rac1DiscRevision revision,
                                    AridiaLiquidMedia.Controller controller, AridiaLiquidMedia.Mud mud) {
        var bounds = new Bounds(0, 0, 0, 1, 1, 0);
        var material = new Material(null, false, false, 0, Alpha.OPAQUE, false);
        var mesh = new Mesh(List.of(
                new Vertex(0, 0, 0, 0, 0, -1, 0, 0, 1, -1),
                new Vertex(1, 0, 0, 1, 0, -1, 0, 0, 1, -1),
                new Vertex(0, 1, 0, 0, 1, -1, 0, 0, 1, -1)),
                List.of(new Face(0, 1, 2, material)), bounds);
        return new Rac1LevelArt(level, 1, revision, bounds, List.of(new Fragment(0, 0, mesh)),
                Map.of(), List.of(), Map.of(), null, null, List.of(), Optional.empty(), Optional.of(controller),
                Optional.of(mud));
    }
}
