package com.github.giannigr.racmc.kerwan;

import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/** Level 03 identity and measured coordinate mapping shared by native travel and the client scene. */
public final class KerwanLevel {
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION, ShipTravelNetwork.KERWAN);
    public static final double BLOCKS_PER_SOURCE_UNIT = 0.75;
    public static final Vec3 SOURCE_ORIGIN = new Vec3(263.9819641113281, 102.09247589111328, 54.5);
    public static final Vec3 WORLD_ORIGIN = new Vec3(0.5, 65, 0.5);
    public static final Vec3 ARRIVAL = WORLD_ORIGIN;
    public static final float ARRIVAL_YAW = sourceToWorldYaw(1.5707963705062866);
    public static final BlockPos DEPARTURE_FLOOR = new BlockPos(-3, 64, 1);
    public static final Vec3 DEPARTURE = Vec3.atBottomCenterOf(DEPARTURE_FLOOR.above());

    private KerwanLevel() {}

    public static Vec3 sourceToWorld(double x, double y, double z) {
        return WORLD_ORIGIN.add(sourceToWorldDirection(x - SOURCE_ORIGIN.x, y - SOURCE_ORIGIN.y,
                z - SOURCE_ORIGIN.z).scale(BLOCKS_PER_SOURCE_UNIT));
    }

    public static Vec3 sourceToWorldDirection(double x, double y, double z) {
        return NovalisLevel.sourceToWorldDirection(x, y, z);
    }

    public static float sourceToWorldYaw(double radians) {
        return NovalisLevel.sourceToWorldYaw(radians);
    }

    /** Inclusive dirty region: all native pieces that can be covered by original art. */
    public static BoundingBox nativeArtBounds() {
        return new BoundingBox(-30, 58, -34, 10, 71, 8);
    }

    public static boolean isDeparture(BlockPos pos, BlockState state) {
        return DEPARTURE_FLOOR.equals(pos) && state.is(Blocks.CHISELED_STONE_BRICKS);
    }
}
