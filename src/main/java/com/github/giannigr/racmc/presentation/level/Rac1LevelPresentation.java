package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Instance;
import java.util.List;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;

/** Level-specific inputs and native appearance hooks for the shared exterior renderer. */
record Rac1LevelPresentation(Rac1ArtLevel artLevel, ResourceKey<Level> dimension, Matrix4dc sourceToWorld,
                             double blocksPerUnit, BoundingBox nativeArtBounds, Hooks hooks) {
    interface Hooks {
        default boolean available(ClientLevel level) { return true; }
        default Rac1LevelArt selectArt(Rac1LevelArt art) { return art; }
        default List<NovalisLevelLiquidGridRender.Input> liquidGrids(Rac1LevelArt art) { return List.of(); }
        default boolean includes(Instance instance) { return true; }
        default boolean isArrivalPad(Instance instance) { return false; }
        default int movingPlacement(Instance instance) { return -1; }
        default Vec3 movingAnchor(Vec3 placedOrigin) { return placedOrigin; }
        default boolean showUntrackedSupport() { return true; }
        default boolean requiresTrackedPose(ClientLevel level, int placement) { return false; }
        default Map<Integer, Vec3> trackedPoses(ClientLevel level, float partialTick) { return Map.of(); }
        default boolean isAcceptedRigidPart(Instance instance) { return false; }
        default @Nullable Matrix4dc acceptedRigidPose(ClientLevel level, int placement, Matrix4dc rest) { return null; }
        default @Nullable NovalisLevelDepartureAppearance.Marker departureMarker() { return null; }
        default void opaqueDrawn(ClientLevel level, LevelRenderer renderer, NovalisLevelRender art) {}
        default void release(NovalisLevelRender art) {}
    }

    @FunctionalInterface
    interface PointTransform {
        Vec3 apply(double x, double y, double z);
    }

    static Matrix4d matrix(double blocksPerUnit, PointTransform point, PointTransform direction) {
        var origin = point.apply(0, 0, 0);
        var x = direction.apply(blocksPerUnit, 0, 0);
        var y = direction.apply(0, blocksPerUnit, 0);
        var z = direction.apply(0, 0, blocksPerUnit);
        return new Matrix4d(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0,
                origin.x, origin.y, origin.z, 1);
    }
}
