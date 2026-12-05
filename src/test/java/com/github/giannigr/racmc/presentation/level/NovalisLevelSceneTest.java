package com.github.giannigr.racmc.presentation.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelFog;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotTargetGlint;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanVersaTargets;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL11;

class NovalisLevelSceneTest {
    private static final Material OPAQUE = new Material(null, false, false, 0, Alpha.OPAQUE, false);
    private static final Bounds BOUNDS = new Bounds(0, 0, 0, 1, 1, 1);
    private static final Rac1LevelFog FOG = new Rac1LevelFog(0x697fb4, 0, 240, 255, 102);

    @Test
    void onlySwingMobysBindGlintsToTheirTransformedPivotAndAcrossAxis() throws Exception {
        var transform = new Matrix4d(.75, 0, 0, 0, 0, 0, -.75, 0, 0, .75, 0, 0, 2, 3, 4, 1);
        var swing = new ClassKey(SceneryKind.MOBY, 803);
        var pull = new ClassKey(SceneryKind.MOBY, 758);
        var tie = new ClassKey(SceneryKind.TIE, 803);
        var mesh = mesh(OPAQUE, -1);
        var placement = new Transform(0, -2, 0, 8, 2, 0, 0, 12, 0, 0, 2, 16);
        var packed = NovalisLevelScene.prepare(art(List.of(), Map.of(swing, mesh, pull, mesh, tie, mesh), List.of(
                new Instance(1, swing, 1023, 20, placement, BOUNDS, List.of()),
                new Instance(2, pull, 1023, 20, placement, BOUNDS, List.of()),
                new Instance(3, tie, 1023, 20, placement, BOUNDS, List.of()))), transform, .75);

        assertEquals(Set.of(1), packed.swingGlints().keySet(), "TIE sorts first and Pull sorts after Swing");
        var anchor = packed.swingGlints().get(1);
        assertEquals(new Vec3(8, 15, -5), anchor.center());
        assertEquals(new Vec3(-1, 0, 0), anchor.across());
        assertTrue(packed.swingTargets().isEmpty(), "non-catalogue scenery keeps its old static glint");
    }

    @Test
    void admittedSwingTurnsItsMeshAndGlintAboutTheArtRootWhilePullUsesItsOwnPose() throws Exception {
        var transform = new Matrix4d(.75, 0, 0, 0, 0, 0, -.75, 0, 0, .75, 0, 0, 2, 3, 4, 1);
        var pull = new ClassKey(SceneryKind.MOBY, 758);
        var swing = new ClassKey(SceneryKind.MOBY, 803);
        var mesh = mesh(OPAQUE, -1);
        var animated = new Mesh(mesh.vertices(), mesh.faces(), mesh.bounds(),
                new DryMotion(false, List.of(new DryPose(0, mesh)), .6f));
        var instances = KerwanVersaTargets.PLACEMENTS.entries().stream().map(entry -> {
            var pivot = entry.sourcePivot();
            var pose = new Transform(1, 0, 0, pivot.x, 0, 1, 0, pivot.y, 0, 0, 1, pivot.z);
            return new Instance(entry.row(), new ClassKey(SceneryKind.MOBY, entry.kind().classId()),
                    1023, 64, pose, BOUNDS, List.of());
        }).toList();
        var art = new Rac1LevelArt(Rac1ArtLevel.KERWAN, 7, Rac1DiscRevision.NTSC_U_V1_00, BOUNDS,
                List.of(), Map.of(pull, animated, swing, mesh), instances, Map.of(), null, FOG, List.of());
        var packed = NovalisLevelScene.prepare(art, transform, .75, KerwanLevelPresentation.PROFILE.hooks());
        assertEquals(Set.of(0), packed.dryMotion().keySet());
        assertEquals(Set.of(1), packed.swingTargets().keySet());
        assertEquals(KerwanVersaTargets.PLACEMENTS.targets(), packed.parts().stream().map(
                NovalisLevelScene.Part::versaTarget).toList());

        var part = packed.parts().get(1);
        var glint = packed.swingGlints().get(1);
        var pose = new AuthoredSwingTargetPose(packed.swingTargets().get(1));
        var hero = glint.center().add(0, -5, -12); // Source +Y and below the anchor.
        NovalisCrankRenderPose.Draw draw = null;
        for (int tick = 0; tick <= 40; tick++) {
            draw = pose.sample(part, hero, packed.worldToSource(), packed.origin(), tick, 1);
        }
        Vec3 scenePivot = glint.center().subtract(packed.origin());
        var movedPivot = draw.transform().transformPosition(scenePivot.toVector3f());
        assertTrue(movedPivot.distance(scenePivot.toVector3f()) < .0001);
        var forward = draw.transform().transformDirection(new Vector3f(1, 0, 0));
        assertTrue(forward.distance(new Vector3f(0, 0, -1)) < .0001);
        SwingshotTargetGlint.Anchor turned = glint.turned(draw.transform());
        assertEquals(glint.center(), turned.center());
        assertTrue(turned.across().distanceTo(new Vec3(-1, 0, 0)) < .0001);
        assertEquals(glint.center().x - .75, draw.part().bounds().minX, .0011);
    }

    @Test
    void positionsAreComposedOnceAndPaletteAndNormalsSurvivePacking() throws Exception {
        var transform = new Matrix4d(.75, 0, 0, 0, 0, 0, -.75, 0, 0, .75, 0, 0, 2, 3, 4, 1);
        var mesh = mesh(OPAQUE, 0);
        var key = new ClassKey(SceneryKind.MOBY, 8);
        var instance = new Instance(17, key, 1023, 20,
                new Transform(0, -1, 0, 8, 2, 0, 0, 12, 0, 0, .5, 16),
                new Bounds(7, 12, 16, 8, 14, 16.5), List.of(0x7f102030));
        var packed = NovalisLevelScene.prepare(art(List.of(), Map.of(key, mesh), List.of(instance)), transform, .75);

        assertEquals(new Vec3(2, 3, 4), packed.origin());
        var part = packed.parts().getFirst();
        assertEquals(15, part.drawDistance());
        assertEquals(7.25, part.bounds().minX, .0011);
        assertEquals(15, part.bounds().minY, .0011);
        assertEquals(-6.5, part.bounds().minZ, .0011);
        var page = packed.pages().getFirst();
        assertEquals(3, page.spans().getFirst().count());
        assertEquals(0, page.spans().getFirst().first());
        var bytes = ByteBuffer.wrap(page.vertices()).order(ByteOrder.nativeOrder());
        assertEquals(6, bytes.getFloat());
        assertEquals(12, bytes.getFloat());
        assertEquals(-10.5, bytes.getFloat());
        assertEquals(-0.25f, bytes.getFloat());
        assertEquals(1.75f, bytes.getFloat());
        byte[] attributes = new byte[8];
        bytes.get(attributes);
        assertArrayEquals(new byte[] {16, 32, 48, 127, -114, 0, -57, 0}, attributes);
        assertEquals(NovalisLevelScene.VERTEX_BYTES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL.getVertexSize());
        assertEquals(List.of("Position", "UV0", "Color", "Normal"),
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL.getElementAttributeNames());
    }

    @Test
    void pagesKeepWholeTrianglesAndStableSourcePartOrder() throws Exception {
        var simple = mesh(OPAQUE, -1);
        int facesPerPage = NovalisLevelScene.MAX_INDICES_PER_PAGE / 3;
        var large = new Mesh(simple.vertices(), Collections.nCopies(facesPerPage, simple.faces().getFirst()), BOUNDS);
        var packed = NovalisLevelScene.prepare(art(List.of(new Fragment(8, 12, simple), new Fragment(2, 7, large)),
                Map.of(), List.of()), new Matrix4d(), 1);
        assertEquals(List.of(7, 12), packed.parts().stream().map(NovalisLevelScene.Part::visibilityBit).toList());
        assertEquals(2, packed.pages().size());
        assertEquals(3 * NovalisLevelScene.VERTEX_BYTES, packed.pages().getFirst().vertices().length);
        assertEquals(facesPerPage * 3 * Short.BYTES, packed.pages().getFirst().indices().length);
        assertEquals(facesPerPage * 3, packed.pages().getFirst().spans().getFirst().count());
        assertEquals(0, packed.pages().getLast().spans().getFirst().first());
        assertEquals(3, packed.pages().getLast().spans().getFirst().count());
        assertEquals(1, packed.textures().size(), "All untextured ranges share the resident white texel");
    }

    @Test
    void caveWallBindsOnePartAcrossOpaqueAndBlendedPages() throws Exception {
        var blend = new Material(null, false, false, 0, Alpha.BLEND, false);
        var base = mesh(OPAQUE, -1);
        var mixed = new Mesh(base.vertices(), List.of(base.faces().getFirst(), new Face(0, 1, 2, blend)), BOUNDS);
        var wall = new ClassKey(SceneryKind.MOBY, 729);
        var rock = new ClassKey(SceneryKind.MOBY, 704);
        var pose = new Transform(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0);
        var packed = NovalisLevelScene.prepare(art(List.of(new Fragment(857, 0, base)),
                Map.of(wall, mixed, rock, base), List.of(
                        new Instance(857, rock, 1, 30, pose, BOUNDS, List.of()),
                        new Instance(858, wall, 2, 30, pose, BOUNDS, List.of()),
                        new Instance(857, wall, 3, 30, pose, BOUNDS, List.of()))),
                new Matrix4d(), 1);
        var part = packed.parts().get(packed.caveWallPart());
        assertEquals(3, part.visibilityBit());
        assertEquals(Set.of(Alpha.OPAQUE, Alpha.BLEND), packed.pages().stream()
                .filter(page -> page.spans().stream().anyMatch(span -> span.part() == part))
                .map(page -> page.material().alpha()).collect(java.util.stream.Collectors.toSet()));
        assertEquals(4, packed.parts().size());
    }

    @Test
    void sceneryRemainsDrawableAboveMinecraftBuildHeight() throws Exception {
        var transform = new Matrix4d(.75, 0, 0, 0, 0, 0, -.75, 0, 0, .75, 0, 0, 0, 65, 0, 1);
        var key = new ClassKey(SceneryKind.TIE, 5);
        var instance = new Instance(0, key, 1023, 0,
                new Transform(1, 0, 0, 2, 0, 1, 0, 0, 0, 0, 1, 107),
                new Bounds(2, 0, 107, 3, 1, 108), List.of());
        var packed = NovalisLevelScene.prepare(art(List.of(), Map.of(key, mesh(OPAQUE, -1)), List.of(instance)),
                transform, .75);
        var part = packed.parts().getFirst();
        assertTrue(part.bounds().minY > 143);
        var view = NovalisLevelView.from(new Vec3(0, 65, 0), new Vec3(0, 1, 0),
                6, packed.worldToSource(), null, box -> box.maxY < 147);
        assertTrue(view.sees(part));
        assertEquals(3, packed.pages().getFirst().spans().getFirst().count());
    }

    @Test
    void originalNovalisBindsOnlyTheChairmanPairAndHasNoStaticFallback() throws Exception {
        var bridge = new ClassKey(SceneryKind.MOBY, 746);
        var tie = new ClassKey(SceneryKind.TIE, 746);
        var shrub = new ClassKey(SceneryKind.SHRUB, 746);
        var otherMoby = new ClassKey(SceneryKind.MOBY, 747);
        var stone = new ClassKey(SceneryKind.MOBY, 701);
        var instances = List.of(instance(869, bridge, 10), instance(870, bridge, 11),
                instance(871, bridge, 12), instance(869, tie, 13), instance(870, shrub, 14),
                instance(870, otherMoby, 15), instance(711, stone, 16));
        var mesh = mesh(OPAQUE, -1);
        var scenery = Map.of(bridge, mesh, tie, mesh, shrub, mesh, otherMoby, mesh, stone, mesh);
        var packed = NovalisLevelScene.prepare(art(List.of(), scenery, instances), new Matrix4d(), 1);
        var packedBits = Set.of(10, 11, 12, 13, 14, 15, 16);
        assertEquals(7, packed.parts().size());
        assertEquals(packedBits, Set.copyOf(packed.parts().stream().map(NovalisLevelScene.Part::visibilityBit).toList()));
        assertEquals(packedBits, Set.copyOf(packed.pages().stream().flatMap(page -> page.spans().stream())
                .map(span -> span.part().visibilityBit()).toList()));
        assertEquals(Set.of(10, 11), Set.copyOf(packed.bridgeParts().keySet().stream()
                .map(ordinal -> packed.parts().get(ordinal).visibilityBit()).toList()));
        packed.bridgeParts().forEach((ordinal, binding) ->
                assertNull(binding.draw(packed.parts().get(ordinal), null, packed.origin())));
        assertEquals(List.of(711), packed.movingAnchors().values().stream()
                .map(NovalisPlatformRenderPose.Anchor::placement).toList());

        var aridia = new Rac1LevelArt(Rac1ArtLevel.ARIDIA, 7, Rac1DiscRevision.NTSC_U_V1_00,
                BOUNDS, List.of(), scenery, instances, Map.of(), null, FOG, List.of());
        var otherLevel = NovalisLevelScene.prepare(aridia, new Matrix4d(), 1, AridiaLevelPresentation.PROFILE.hooks());
        assertEquals(instances.size(), otherLevel.parts().size());
        assertTrue(otherLevel.bridgeParts().isEmpty());
    }

    @Test
    void cullingUsesTheNearestExtentAndTheUnmodifiedRenderDistance() {
        var view = NovalisLevelView.from(Vec3.ZERO, new Vec3(1, 0, 0), 2,
                new Matrix4d(), null, box -> box.minY <= 10);
        assertTrue(view.sees(part(new AABB(31, 0, -1, 33, 1, 1), 32)));
        assertFalse(view.sees(part(new AABB(33, 0, -1, 35, 1, 1), 0)));
        assertFalse(view.sees(part(new AABB(16, 0, -1, 22, 1, 1), 15)));
        assertFalse(view.sees(part(new AABB(5, 15, 0, 6, 20, 1), 0)));
        assertEquals(20, view.depth(new AABB(18, 30, 8, 22, 40, 16)),
                "Sort depth is along the camera direction, not radial distance");
    }

    @Test
    void projectionEffectsAndViewportUseTheDrawnFrustumAtTheActualEye() {
        var eye = new Vec3(100, 65, -40);
        var side = part(new AABB(12.48, -.002, -10.002, 12.49, .002, -9.998).move(eye), 0);
        var near = part(new AABB(-.005, -.005, -.04, .005, .005, -.01).move(eye), 0);
        var modelView = new Matrix4f();
        float fov = (float) Math.toRadians(70);
        var wide = new Matrix4f().perspective(fov, 16f / 9, .05f, 512);
        var bobbed = new Matrix4f(wide).translate(-.05f, 0, 0);
        var narrow = new Matrix4f().perspective(fov, 4f / 3, .05f, 512).translate(-.05f, 0, 0);
        var worldToSource = new Matrix4d();

        assertFalse(NovalisLevelView.from(eye, 8, worldToSource, null, modelView, wide).sees(side));
        var actual = NovalisLevelView.from(eye, 8, worldToSource, null, modelView, bobbed);
        assertTrue(actual.sees(side), "The translated projection moves this part into the viewport");
        assertFalse(actual.sees(near), "Geometry wholly between the eye and near plane is clipped");
        assertFalse(NovalisLevelView.from(eye, 8, worldToSource, null, modelView, narrow).sees(side));
        assertFalse(NovalisLevelView.from(eye.add(-4, 0, 0), 8, worldToSource, null, modelView, bobbed).sees(side));
    }

    @Test
    void malformedMipChainsAndUnresolvedTexturesAreRejectedBeforeUpload() {
        assertEquals(80, NovalisLevelTexture.byteSize(List.of(texture(4, 4), texture(2, 2))));
        assertThrows(IllegalArgumentException.class, () -> NovalisLevelTexture.byteSize(List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> NovalisLevelTexture.byteSize(List.of(texture(4, 4), texture(2, 1))));
        var material = new Material(new TextureKey(TextureTable.TERRAIN, 99), false, false, 0, Alpha.CUTOUT, false);
        assertThrows(IllegalArgumentException.class, () -> NovalisLevelScene.prepare(
                art(List.of(new Fragment(3, 7, mesh(material, -1))), Map.of(), List.of()), new Matrix4d(), 1));
    }

    @Test
    void nativeQBiasKeepsItsRelativeDetailWithoutCoarseningNeutralMaterials() {
        assertEquals(0, NovalisLevelTexture.desktopMipBias(0));
        assertEquals(0, NovalisLevelTexture.desktopMipBias(-128));
        assertEquals(-.5625f, NovalisLevelTexture.desktopMipBias(-137));
        assertEquals(1, NovalisLevelTexture.desktopMipBias(16));
    }

    @Test
    void entityCutoutUsesBaseCoverageEvenWhenTheLevelTextureHasMips() {
        assertEquals(GL11.GL_NEAREST, NovalisLevelTexture.minFilter(true, Alpha.ENTITY_CUTOUT));
        assertEquals(GL11.GL_NEAREST, NovalisLevelTexture.minFilter(false, Alpha.ENTITY_CUTOUT));
        assertEquals(GL11.GL_LINEAR_MIPMAP_NEAREST, NovalisLevelTexture.minFilter(true, Alpha.CUTOUT));
        assertEquals(GL11.GL_LINEAR_MIPMAP_NEAREST, NovalisLevelTexture.minFilter(true, Alpha.BLEND));
    }

    @Test
    void onlyPresentDepartureTilesHideTheCoplanarArtwork() {
        assertEquals(new BlockPos(1, 64, 1), NovalisLevelDepartureAppearance.FIRST_TILE);
        assertEquals(0, NovalisLevelDepartureAppearance.tiles(pos -> false));
        assertEquals(15, NovalisLevelDepartureAppearance.tiles(pos -> true));
        var damaged = Set.of(new BlockPos(1, 64, 1), new BlockPos(2, 64, 2), new BlockPos(3, 64, 2));
        assertEquals(0b1001, NovalisLevelDepartureAppearance.tiles(damaged::contains));
        var terrain = new Material(new TextureKey(TextureTable.TERRAIN, 1),
                false, false, 0, Alpha.OPAQUE, false);
        assertEquals(0b1001, NovalisLevelDepartureAppearance.terrainTiles(terrain, 0b1001));
        assertEquals(0, NovalisLevelDepartureAppearance.terrainTiles(terrain, 0));
        for (var table : List.of(TextureTable.MOBY, TextureTable.TIE, TextureTable.SHRUB, TextureTable.FX)) {
            var other = new Material(new TextureKey(table, 1), false, false, 0, Alpha.BLEND, false);
            assertEquals(0, NovalisLevelDepartureAppearance.terrainTiles(other, 15));
        }
    }

    private static Rac1Texture texture(int width, int height) {
        return new Rac1Texture(width, height, new byte[width * height * 4]);
    }

    private static NovalisLevelScene.Part part(AABB bounds, double drawDistance) {
        return new NovalisLevelScene.Part(0, bounds, 1023, drawDistance);
    }

    private static Instance instance(int row, ClassKey key, int visibilityBit) {
        return new Instance(row, key, visibilityBit, 0,
                new Transform(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0), BOUNDS, List.of());
    }

    private static Mesh mesh(Material material, int firstLightSlot) {
        var vertices = List.of(
                new Vertex(1, 0, 0, -.25f, 1.75f, 0, 1, 1, 0, firstLightSlot),
                new Vertex(0, 1, 0, 0, 0, 0xff808080, 0, 0, 1, -1),
                new Vertex(0, 0, 1, 0, 1, 0xff808080, 0, 0, 1, -1));
        return new Mesh(vertices, List.of(new Face(0, 1, 2, material)), BOUNDS);
    }

    private static Rac1LevelArt art(List<Fragment> terrain, Map<ClassKey, Mesh> scenery, List<Instance> instances) {
        return new Rac1LevelArt(Rac1ArtLevel.NOVALIS, 7, Rac1DiscRevision.NTSC_U_V1_00, BOUNDS, terrain, scenery, instances,
                Map.of(), null, FOG, List.of());
    }

    @Test
    void dryPoseSelectionUsesThePlayerForGrassAndAVisitClockForDecor() {
        var grass = new NovalisLevelScene.Part(0, new AABB(0, 0, 0, 1, 1, 1), 0, 64);
        var decor = new NovalisLevelScene.Part(1, grass.bounds(), 0, 64);
        var motion = new NovalisDryMotionDraw(2, Map.of(
                0, new NovalisDryMotionDraw.Binding(Vec3.ZERO, true, List.of(0f, .1f), .2),
                1, new NovalisDryMotionDraw.Binding(Vec3.ZERO, false, List.of(0f, .1f), .2)), .75);
        var idle = new NovalisLevelScene.Span(grass, 0, 3);
        var touch = new NovalisLevelScene.Span(grass, 3, 3, 1);
        var bent = new NovalisLevelScene.Span(grass, 6, 3, 2);
        var loop = new NovalisLevelScene.Span(decor, 3, 3, 1);
        Object player = new Object();
        motion.sample(500, player, Vec3.ZERO, 0);
        assertTrue(motion.selects(idle));
        assertTrue(motion.selects(loop));
        motion.sample(501, player, new Vec3(.8, 0, 0), .02);
        assertTrue(motion.selects(idle));
        motion.sample(502, player, new Vec3(.6, 0, 0), .02);
        assertTrue(motion.selects(touch));
        assertFalse(motion.selects(idle));
        motion.sample(505, player, Vec3.ZERO, 0);
        assertTrue(motion.selects(bent));
        assertTrue(motion.selects(loop));
        motion.sample(506, new Object(), Vec3.ZERO, 0);
        assertTrue(motion.selects(idle));
        assertFalse(motion.selects(bent));
    }
}
