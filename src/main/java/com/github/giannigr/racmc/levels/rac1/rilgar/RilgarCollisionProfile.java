package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarLiftMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarWaterMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.util.List;
import java.util.Set;
import net.minecraft.world.level.Level;

/** Level 05 baked surfaces in the city, taxi and course coordinates. */
public final class RilgarCollisionProfile {
    // Surface 5 includes real course ramps. ID 0 is retained separately as water
    // evidence; it does not block movement.
    public static final Rac1CollisionProfile BAKED = new Rac1CollisionProfile(
            RilgarCourseTransform.COLLISION_TRANSFORM, Set.of(4, 5, 8, 9, 10, 12, 31), false);
    public static final OriginalCollisionProfile ORIGINAL = new OriginalCollisionProfile(
            RilgarRaceCourse.LEVEL, 1, new OriginalCollisionProfile.Footprint(-11, 9, -12, 11, 0, 160),
            Set.of("a0226a173625fe984499a950411b09a7680ad9985c8d01e0d82049ef3ca2aca9",
                    "10576504f52732850b2ec61444078262263a07b6cc2902ad4505f475c303ecc1"),
            lease -> {
                var collision = Rac1StaticCollision.load(lease, Rac1ArtLevel.RILGAR_RACE_COURSE.number(), BAKED);
                RilgarLiquid.prepare(collision, RilgarWaterMedia.load(lease));
                return collision;
            });
    public static final OriginalCollisionProfile DISTRICT = new OriginalCollisionProfile(
            ORIGINAL.level(), 2, ORIGINAL.footprint(), ORIGINAL.digests(), ORIGINAL.loader());

    private RilgarCollisionProfile() {}

    static boolean supports(OriginalCollisionProfile profile) {
        return profile == ORIGINAL || profile == DISTRICT;
    }

    public static List<RilgarLiftMedia.Definition> prepareLifts(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) throws Exception {
        return profile == DISTRICT ? RilgarLiftMedia.prepare(lease, collision) : List.of();
    }

    public static void attach(Level level, OriginalCollisionProfile profile, TriangleMesh mesh) {
        if (supports(profile) && RilgarTerrain.mesh(level) == mesh) {
            RilgarLiquid.attach(level, mesh);
        }
    }
}
