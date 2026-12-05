package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.List;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class WaterworksStoneTrackingTest {
    private static final WaterworksStoneSupport TOP = new WaterworksStoneSupport(List.of(
            new Triangle(new Vec3(-.25, 0, -.5), new Vec3(0, 0, .5), new Vec3(1.7, 0, -.5))));

    @Test
    void outerContactNeedsBothLoadedChunksAndTheTrackedPivot() {
        var pivot = new Vec3(15, 70, 8);
        var beyondEntity = new AABB(16.2, 69.99, 7.59, 16.4, 70.3, 7.79);
        long pivotChunk = ChunkPos.asLong(0, 0);
        assertTrue(TOP.loadedAt(pivot, beyondEntity, chunk -> chunk == pivotChunk).isEmpty());
        var loaded = TOP.loadedAt(pivot, beyondEntity, chunk -> true).orElseThrow();
        assertTrue(loaded.overlaps(beyondEntity));
        assertTrue(TOP.loadedAt(null, beyondEntity, chunk -> true).isEmpty(), "Disappearing view leaves no support");

        var moved = pivot.add(0, -WaterworksStones.DROP, 0);
        assertTrue(TOP.loadedAt(moved, beyondEntity, chunk -> true).isEmpty());
        assertTrue(TOP.loadedAt(moved, beyondEntity.move(0, -WaterworksStones.DROP, 0), chunk -> true).isPresent());
    }

    @Test
    void fallSafetyUsesTheTriangleAndNotItsBoundingRectangle() {
        var top = TOP.at(new Vec3(15, 70, 8));
        var step = new Vec3(0, -.5, 0);
        var underSurface = new AABB(16.2, 69.5, 7.58, 16.4, 69.8, 7.65);
        var outsideTriangle = new AABB(16.2, 69.5, 8.19, 16.4, 69.8, 8.27);
        assertTrue(WaterworksStones.blocksNativeFall(top, underSurface, step));
        assertFalse(WaterworksStones.blocksNativeFall(top, outsideTriangle, step));
        assertFalse(WaterworksStones.blocksNativeFall(top, underSurface.move(0, -.5, 0), step));
    }
}
