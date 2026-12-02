package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.novalis.NovalisLevelArt;
import com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.Instance;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;

/** Level-specific inputs and native appearance hooks for the shared exterior renderer. */
record Rac1LevelPresentation(ResourceKey<Level> dimension, Matrix4dc sourceToWorld, double blocksPerUnit,
                             BoundingBox nativeArtBounds, ArtLoader artLoader, Hooks hooks) {
    @FunctionalInterface
    interface ArtLoader {
        NovalisLevelArt load(Rac1MediaLease lease) throws Exception;
    }

    interface Hooks {
        default boolean includes(Instance instance) { return true; }
        default boolean isArrivalPad(Instance instance) { return false; }
        default int movingPlacement(Instance instance) { return -1; }
        default Map<Integer, Vec3> trackedPoses(ClientLevel level, float partialTick) { return Map.of(); }
        default @Nullable BlockPos firstDepartureTile() { return null; }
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
