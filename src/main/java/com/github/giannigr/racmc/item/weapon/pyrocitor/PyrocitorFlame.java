package com.github.giannigr.racmc.item.weapon.pyrocitor;

import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** One server contact sample. The muzzle, terminal collision and contacts share this sample. */
final class PyrocitorFlame {
    static final double RANGE = 4;
    private static final double RADIUS = .32;
    private static final double WALL_CLEARANCE = .25;
    static final float DAMAGE = 1f * 5f * 1.5f;

    record Sample(Vec3 muzzle, Vec3 end, Vec3 contactEnd, BlockPos block) {}

    private PyrocitorFlame() {}

    static Sample prepare(ServerPlayer owner, ServerLevel level) {
        Vec3 eye = owner.getEyePosition();
        Vec3 forward = owner.getLookAngle();
        double yaw = Math.toRadians(owner.getYRot());
        double side = owner.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        Vec3 muzzle = eye.add(forward.scale(.65)).add(0, -.32, 0)
                .add(-Math.cos(yaw) * .24 * side, 0, -Math.sin(yaw) * .24 * side);
        Vec3 far = muzzle.add(forward.scale(RANGE));
        AABB bounds = new AABB(eye, far).minmax(new AABB(muzzle, muzzle)).inflate(RADIUS);
        if (!level.hasChunksAt(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))
                || !level.getWorldBorder().isWithinBounds(BlockPos.containing(muzzle))
                || clip(level, owner, eye, muzzle).getType() != HitResult.Type.MISS) return null;
        BlockHitResult terminal = clip(level, owner, muzzle, far);
        if (terminal.getType() == HitResult.Type.MISS) return new Sample(muzzle, far, far, null);
        Vec3 contact = terminal.getLocation();
        double visible = Math.max(0, muzzle.distanceTo(contact) - WALL_CLEARANCE);
        var pos = terminal.getBlockPos();
        return new Sample(muzzle, muzzle.add(forward.scale(visible)), contact,
                RangedCrateHits.ordinary(level.getBlockState(pos)) ? pos : null);
    }

    static void apply(ServerPlayer owner, ServerLevel level, Sample sample) {
        if (sample.block() != null) RangedCrateHits.groundedOrdinary(owner, level, sample.block());
        var source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(DamageTypes.IN_FIRE), owner);
        var bounds = new AABB(sample.muzzle(), sample.contactEnd()).inflate(RADIUS);
        for (var entity : level.getEntities(owner, bounds,
                candidate -> candidate instanceof LivingEntity || candidate instanceof FallingBlockEntity)) {
            if (!PyrocitorServer.valid(owner, level)) return;
            Vec3 contact = contact(sample.muzzle(), sample.contactEnd(), entity.getBoundingBox());
            if (contact == null || clip(level, owner, sample.muzzle(), contact).getType() != HitResult.Type.MISS) {
                continue;
            }
            if (entity instanceof FallingBlockEntity carrier) {
                RangedCrateHits.airborneOrdinary(owner, level, carrier);
            } else if (entity instanceof LivingEntity living && living.isAlive() && !living.isRemoved()
                    && !living.isSpectator()
                    && (!(living instanceof Player other)
                    || level.getServer().isPvpAllowed() && owner.canHarmPlayer(other))) {
                living.hurt(source, DAMAGE);
            }
        }
    }

    /**
     * Intersect a narrow swept box, then require a point on the unexpanded target that is
     * within the flame radius and between the two terminal planes. The caller clips the
     * path to that point again so width cannot reach around an opaque edge.
     */
    static Vec3 contact(Vec3 from, Vec3 end, AABB target) {
        Vec3 axis = end.subtract(from);
        if (axis.lengthSqr() <= 1e-8) return null;
        double center = Math.clamp(target.getCenter().subtract(from).dot(axis) / axis.lengthSqr(), 0, 1);
        Vec3 near = from.add(axis.scale(center));
        Vec3 point = new Vec3(Mth.clamp(near.x, target.minX, target.maxX),
                Mth.clamp(near.y, target.minY, target.maxY),
                Mth.clamp(near.z, target.minZ, target.maxZ));
        double along = point.subtract(from).dot(axis);
        return along >= 0 && along <= axis.lengthSqr() && point.distanceToSqr(near) <= RADIUS * RADIUS
                ? point : null;
    }

    private static BlockHitResult clip(ServerLevel level, Player owner, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
    }
}
