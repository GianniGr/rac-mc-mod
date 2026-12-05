package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.games.rac1.asset.level.KerwanLightpostCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile.Footprint;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import java.util.Set;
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
    public static final int SOURCE_LEVEL_ID = 3;
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION, ShipTravelNetwork.KERWAN);
    public static final double BLOCKS_PER_SOURCE_UNIT = 0.75;
    public static final Vec3 SOURCE_ORIGIN = new Vec3(263.9819641113281, 102.09247589111328, 54.5);
    public static final Vec3 WORLD_ORIGIN = new Vec3(0.5, 65, 0.5);
    private static final Footprint FOOTPRINT = new Footprint(-13, 8, -20, 5, 16, 144);
    private static final Rac1CollisionProfile EXTERIOR_COLLISION = new Rac1CollisionProfile(
            new Rac1CollisionProfile.Transform(SOURCE_ORIGIN, WORLD_ORIGIN, BLOCKS_PER_SOURCE_UNIT, 0),
            Set.of(8, 9, 10, 12, 31), true);
    public static final OriginalCollisionProfile BAKED_COLLISION = new OriginalCollisionProfile(LEVEL, 1, FOOTPRINT,
            Set.of("f0ee6c66b645bab16ef3926ece7a1d8245335201152e6be30379abca18c5fec7"),
            SOURCE_LEVEL_ID, EXTERIOR_COLLISION);
    public static final OriginalCollisionProfile ORIGINAL_COLLISION = new OriginalCollisionProfile(LEVEL, 2, FOOTPRINT,
            Set.of("a5f2248fd0cce7379fd52b6717e83d4e4224762b9fa59526b3570751bb276290"),
            lease -> KerwanLightpostCollision.load(lease, EXTERIOR_COLLISION));
    public static final Vec3 ARRIVAL = WORLD_ORIGIN;
    public static final float ARRIVAL_YAW = sourceToWorldYaw(1.5707963705062866);
    public static final BlockPos DEPARTURE_FLOOR = new BlockPos(-3, 64, 1);
    public static final Vec3 DEPARTURE = Vec3.atBottomCenterOf(DEPARTURE_FLOOR.above());
    // Level 03 placement 934 / UID 158, both verified editions.
    static final Vec3 HELGA_PLACEMENT = sourceToWorld(117.21785736, 83.31242371, 65.83330536);
    static final float HELGA_YAW = sourceToWorldYaw(1.78677261);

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
