package com.github.giannigr.racmc.client.novalis;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.asset.level.AridiaLiquidMedia;
import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.WaterCoverage;
import com.github.giannigr.racmc.asset.level.Rac1LevelFog;
import com.github.giannigr.racmc.asset.level.Rac1LiquidGrid;
import com.github.giannigr.racmc.asset.level.Rac1LiquidGridFixtures;
import com.github.giannigr.racmc.asset.level.RilgarSeaMedia.CameraExclusion;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class AridiaMudPresentationTest {
    @Test
    void submitsSevenOrderedNtscGroupsWithTheirOwnConstantHeightAndInclusionGate() {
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
        var ntsc = art(Rac1ArtLevel.ARIDIA, Rac1DiscRevision.NTSC_U_V1_00, mud);
        assertEquals(WaterCoverage.AUTHORED_LIQUID_GRID, ntsc.waterCoverage().get(854));
        var input = hooks.liquidGrids(ntsc).getFirst();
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
        assertTrue(hooks.liquidGrids(art(Rac1ArtLevel.ARIDIA, Rac1DiscRevision.PAL_V2_00, mud)).isEmpty());
        assertTrue(hooks.liquidGrids(art(Rac1ArtLevel.NOVALIS, Rac1DiscRevision.NTSC_U_V1_00, mud)).isEmpty());
        var withoutFrames = art(Rac1ArtLevel.ARIDIA, Rac1DiscRevision.NTSC_U_V1_00,
                new AridiaLiquidMedia.Mud(geometry, Optional.empty()));
        assertSame(geometry, withoutFrames.aridiaMudGeometry().orElseThrow());
        assertEquals(WaterCoverage.UNSUPPORTED_LIQUID_GRID, withoutFrames.waterCoverage().get(854));
        assertTrue(hooks.liquidGrids(withoutFrames).isEmpty());
    }

    private static Rac1LevelArt art(Rac1ArtLevel level, Rac1DiscRevision revision, AridiaLiquidMedia.Mud mud) {
        var controller = new AridiaLiquidMedia.Controller(0x2ea198, 0x2a4058, 0x24f748, 0x24fa80);
        return new Rac1LevelArt(level, 1, revision, new Bounds(0, 0, 0, 1, 1, 1), List.of(),
                Map.of(), List.of(), Map.of(), null, null, List.of(), Optional.empty(), Optional.of(controller),
                Optional.of(mud));
    }
}
