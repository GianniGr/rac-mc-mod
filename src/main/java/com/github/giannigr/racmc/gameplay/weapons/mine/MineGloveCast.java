package com.github.giannigr.racmc.gameplay.weapons.mine;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGlovePose;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public record MineGloveCast(Vec3 origin, Vec3 velocity) {
    static final double HALF_WIDTH = .15;
    static final double HEIGHT = .25;
    public static final double GRAVITY = 9.8 / (20 * 20);

    public static MineGloveCast resolve(Player player) {
        return resolve(player, false);
    }

    public static MineGloveCast resolve(Player player, boolean gold) {
        Vec3 eye = player.getEyePosition();
        Vec3 palm = BombGlovePose.palm(player);
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 fallback = eye.add(forward.scale(.24)).add(0, -.18, 0);
        Vec3 origin = clear(player, eye, palm) ? palm : clear(player, eye, fallback) ? fallback : null;
        if (origin == null) return null;
        // The native camera-directed cast corresponds to the retail strafe-aim route.
        double reach = gold ? 12 : 6;
        var aim = eye.add(player.getLookAngle().scale(reach));
        if (loaded(player.level(), new AABB(eye, aim))) {
            var contact = TriangleRays.clip(player.level(), new ClipContext(eye, aim, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player));
            if (contact.getType() != HitResult.Type.MISS) aim = contact.getLocation();
        }
        return new MineGloveCast(origin, velocity(origin, aim, forward, reach));
    }

    static Vec3 velocity(Vec3 origin, Vec3 aim, Vec3 forward) {
        return velocity(origin, aim, forward, 6);
    }

    private static Vec3 velocity(Vec3 origin, Vec3 aim, Vec3 forward, double reach) {
        Vec3 difference = aim.subtract(origin);
        if (difference.lengthSqr() > reach * reach) difference = difference.normalize().scale(reach - .01);
        double horizontal = Math.max(1, difference.horizontalDistance());
        double rise = Math.min(difference.y, horizontal - .01);
        double speed = Math.sqrt(Math.min(GRAVITY * reach / 2,
                GRAVITY * horizontal * horizontal / (2 * (horizontal - rise))));
        Vec3 direction = difference.horizontalDistanceSqr() < 1e-8
                ? forward : difference.multiply(1, 0, 1).normalize();
        return direction.scale(speed).add(0, speed, 0);
    }

    public static boolean clear(Player player, Vec3 from, Vec3 to) {
        var level = player.level();
        var bounds = sweptBounds(from, to);
        if (!loaded(level, bounds)) return false;
        for (var shape : level.getBlockCollisions(player, bounds)) {
            for (var box : shape.toAabbs()) if (obstructs(box, from, to)) return false;
        }
        for (var crate : level.getEntitiesOfClass(FallingBlockEntity.class, bounds,
                e -> RangedCrateHits.eligible(e.getBlockState()))) {
            if (obstructs(crate.getBoundingBox(), from, to)) return false;
        }
        return LevelTriangleMeshes.get(level).flatMap(mesh -> mesh.clip(from, to)).isEmpty();
    }

    static boolean obstructs(AABB box, Vec3 from, Vec3 to) {
        var expanded = box.inflate(HALF_WIDTH, 0, HALF_WIDTH).expandTowards(0, -HEIGHT, 0);
        return expanded.contains(from) || expanded.contains(to) || expanded.clip(from, to).isPresent();
    }

    static AABB sweptBounds(Vec3 from, Vec3 to) {
        return new AABB(from, to).inflate(HALF_WIDTH, 0, HALF_WIDTH).expandTowards(0, HEIGHT, 0);
    }

    public static boolean loaded(Level level, AABB area) {
        var lo = BlockPos.containing(area.minX, area.minY, area.minZ);
        var hi = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        return !level.isOutsideBuildHeight(lo) && !level.isOutsideBuildHeight(hi) && level.hasChunksAt(lo, hi)
                && level.getWorldBorder().isWithinBounds(lo) && level.getWorldBorder().isWithinBounds(hi);
    }
}
