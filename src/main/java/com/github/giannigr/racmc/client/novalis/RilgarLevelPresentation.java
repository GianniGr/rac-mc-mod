package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.ClassKey;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Mesh;
import com.github.giannigr.racmc.client.rilgar.RilgarTrackAppearance;
import com.github.giannigr.racmc.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;

/** Level 05's course, overpasses and nearby sightlines for the shared exterior renderer. */
final class RilgarLevelPresentation {
    // These are scenery volumes in Z-up source units. They include the elevated branch views
    // and coastal foreground. They are deliberately independent of the native track collision bounds.
    private static final List<Bounds> DISTRICT = List.of(
            new Bounds(155, 201, 7, 282, 316, 170),
            new Bounds(40, 229, 42, 170, 418, 150),
            new Bounds(61, 366, 42, 242, 500, 151),
            new Bounds(168, 396, 40, 330, 490, 153),
            new Bounds(272, 323, 45, 384, 490, 155),
            new Bounds(230, 279, 19, 331, 417, 169),
            new Bounds(213, 184, 54, 446, 285, 140));

    static final Rac1LevelPresentation PROFILE = new Rac1LevelPresentation(
            Rac1ArtLevel.RILGAR_RACE_COURSE, RilgarRaceCourse.LEVEL,
            Rac1LevelPresentation.matrix(RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT,
                    RilgarCourseTransform::sourceToWorld, RilgarCourseTransform::sourceToWorldDirection),
            RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT, RilgarRaceCourse.nativeBounds(),
            new Rac1LevelPresentation.Hooks() {
                @Override public Rac1LevelArt selectArt(Rac1LevelArt art) {
                    return selectDistrict(art);
                }

                @Override public void opaqueDrawn(ClientLevel level, LevelRenderer renderer, NovalisLevelRender art) {
                    RilgarTrackAppearance.artDrawn(level, renderer);
                }

                @Override public void release(NovalisLevelRender art) {
                    RilgarTrackAppearance.artReleased();
                }
            });

    private RilgarLevelPresentation() {}

    static Rac1LevelArt selectDistrict(Rac1LevelArt art) {
        var terrain = art.terrain().stream().filter(fragment -> covers(fragment.mesh().bounds())).toList();
        var instances = art.instances().stream().filter(instance -> covers(instance.bounds())).toList();
        var waters = art.waters().stream().filter(water -> covers(water.bounds())).toList();
        var meshes = new HashMap<ClassKey, Mesh>();
        Bounds bounds = terrain.getFirst().mesh().bounds();
        for (var fragment : terrain) bounds = union(bounds, fragment.mesh().bounds());
        for (var instance : instances) {
            meshes.put(instance.key(), art.scenery().get(instance.key()));
            bounds = union(bounds, instance.bounds());
        }
        for (var water : waters) bounds = union(bounds, water.bounds());
        return new Rac1LevelArt(art.level(), art.generation(), art.revision(), bounds, terrain, meshes, instances,
                art.textures(), art.visibility(), art.fog(), waters);
    }

    private static boolean covers(Bounds bounds) {
        return DISTRICT.stream().anyMatch(district ->
                bounds.minX() <= district.maxX() && bounds.maxX() >= district.minX()
                        && bounds.minY() <= district.maxY() && bounds.maxY() >= district.minY()
                        && bounds.minZ() <= district.maxZ() && bounds.maxZ() >= district.minZ());
    }

    private static Bounds union(Bounds a, Bounds b) {
        return new Bounds(Math.min(a.minX(), b.minX()), Math.min(a.minY(), b.minY()), Math.min(a.minZ(), b.minZ()),
                Math.max(a.maxX(), b.maxX()), Math.max(a.maxY(), b.maxY()), Math.max(a.maxZ(), b.maxZ()));
    }
}
