package com.github.giannigr.racmc.gameplay.weapons.tesla;

import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Server look and collision are the sole inputs; the client may change the drawn line only. */
final class TeslaClawAim {
    static final double SEARCH_RANGE = 15;
    static final double KEEP_RANGE = 20;
    private static final double VIEW_CONE = Math.cos(Math.toRadians(32));
    private static final double KEEP_YAW = Math.cos(Math.toRadians(120));

    record Contact(Vec3 from, Vec3 end, LivingEntity target, BlockPos block, FallingBlockEntity carrier) {
        boolean blocked() {
            return block != null || carrier != null;
        }
    }

    record Candidate<T>(T target, int id, AABB bounds, boolean canAssist) {}
    record Aim<T>(T target, Vec3 point) {}

    private TeslaClawAim() {}

    static Contact resolve(ServerPlayer owner, LivingEntity locked, double reach) {
        Vec3 eye = owner.getEyePosition();
        Vec3 forward = owner.getLookAngle();
        Vec3 side = Vec3.directionFromRotation(0, owner.getYRot()).cross(new Vec3(0, 1, 0));
        if (owner.getMainArm() == HumanoidArm.LEFT) side = side.scale(-1);
        Vec3 muzzle = eye.add(forward.scale(.46)).add(side.scale(.26)).add(0, -.26, 0);
        if (!finite(eye) || !finite(muzzle) || !finite(forward)) return null;

        ServerLevel level = owner.serverLevel();
        var near = trace(level, owner, eye, muzzle);
        if (near == null) return null;
        if (near.blocked()) return near;

        Vec3 end = eye.add(forward.scale(SEARCH_RANGE));
        AABB bounds = new AABB(eye, end).inflate(SEARCH_RANGE * Math.sin(Math.toRadians(32)));
        List<Candidate<LivingEntity>> candidates = level.getEntitiesOfClass(LivingEntity.class, bounds,
                target -> targetable(owner, target)).stream()
                .map(target -> new Candidate<>(target, target.getId(), target.getBoundingBox(), !(target instanceof Player)))
                .toList();
        var aim = choose(candidates, eye, muzzle, forward,
                () -> keep(owner, locked, eye, forward, muzzle) ? new Aim<>(locked, aimPoint(locked)) : null,
                (target, point) -> visible(owner, eye, muzzle, point) && targetable(owner, target));
        if (aim != null) return new Contact(muzzle, aim.point(), aim.target(), null, null);

        return trace(level, owner, muzzle, muzzle.add(forward.scale(reach)));
    }

    static Aim<LivingEntity> chain(ServerPlayer owner, Contact first) {
        if (first.target() == null) return null;
        double remaining = SEARCH_RANGE - first.from().distanceTo(first.end());
        if (remaining <= 0) return null;
        return owner.serverLevel().getEntitiesOfClass(Mob.class, new AABB(first.end(), first.end()).inflate(remaining),
                        target -> target != first.target() && targetable(owner, target)).stream()
                .map(target -> new Aim<LivingEntity>(target, aimPoint(target)))
                .filter(candidate -> currentChain(owner, first, candidate))
                .min(Comparator.<Aim<LivingEntity>>comparingDouble(candidate -> candidate.point().distanceToSqr(first.end()))
                        .thenComparingInt(candidate -> candidate.target().getId()))
                .orElse(null);
    }

    static boolean currentChain(ServerPlayer owner, Contact first, Aim<LivingEntity> second) {
        Vec3 eye = owner.getEyePosition();
        return targetable(owner, first.target()) && targetable(owner, second.target())
                && first.target().getBoundingBox().inflate(1.0e-6).contains(first.end())
                && aimPoint(second.target()).equals(second.point())
                && first.from().distanceTo(first.end()) + first.end().distanceTo(second.point()) < SEARCH_RANGE
                && owner.getLookAngle().dot(second.point().subtract(eye).normalize()) >= VIEW_CONE
                && visible(owner, eye, first.from(), first.end())
                && visible(owner, eye, first.end(), second.point());
    }

    /** Direct contact is ordered by ray entry, independently of the original-style seek score. */
    static <T> Aim<T> choose(List<Candidate<T>> candidates, Vec3 eye, Vec3 muzzle, Vec3 forward,
                             Supplier<Aim<T>> retained, BiPredicate<T, Vec3> accepted) {
        Vec3 end = eye.add(forward.scale(SEARCH_RANGE));
        Aim<T> direct = null;
        double nearest = Double.POSITIVE_INFINITY;
        int directId = Integer.MAX_VALUE;
        for (var candidate : candidates) {
            Vec3 entry = entry(candidate.bounds(), eye, end);
            if (entry == null || entry.distanceToSqr(muzzle) > SEARCH_RANGE * SEARCH_RANGE) continue;
            double distance = entry.distanceToSqr(eye);
            if (distance > nearest || (distance == nearest && candidate.id() >= directId)
                    || !accepted.test(candidate.target(), entry)) continue;
            nearest = distance;
            directId = candidate.id();
            direct = new Aim<>(candidate.target(), entry);
        }
        if (direct != null) return direct;

        Aim<T> previous = retained.get();
        if (previous != null) return previous;

        Aim<T> best = null;
        double bestScore = 0;
        int bestId = Integer.MAX_VALUE;
        for (var candidate : candidates) {
            // A covered direct intersection cannot be retried as an assisted hit to its center.
            if (!candidate.canAssist() || entry(candidate.bounds(), eye, end) != null) continue;
            Vec3 point = candidate.bounds().getCenter();
            Vec3 offset = point.subtract(eye);
            double distance = point.distanceTo(muzzle);
            double alignment = forward.dot(offset.normalize());
            if (distance > SEARCH_RANGE || alignment < VIEW_CONE) continue;
            double score = 1.5 * (alignment - VIEW_CONE) / (1 - VIEW_CONE)
                    + (SEARCH_RANGE - distance) / SEARCH_RANGE;
            if (score < bestScore || (score == bestScore && candidate.id() >= bestId)
                    || !accepted.test(candidate.target(), point)) continue;
            bestScore = score;
            bestId = candidate.id();
            best = new Aim<>(candidate.target(), point);
        }
        return best;
    }

    private static Vec3 entry(AABB bounds, Vec3 eye, Vec3 end) {
        return bounds.contains(eye) ? eye : bounds.clip(eye, end).orElse(null);
    }

    private static boolean keep(ServerPlayer owner, LivingEntity target, Vec3 eye, Vec3 facing, Vec3 muzzle) {
        if (target == null || !targetable(owner, target)) return false;
        Vec3 point = aimPoint(target);
        if (point.distanceToSqr(muzzle) > KEEP_RANGE * KEEP_RANGE) return false;
        Vec3 offset = point.subtract(eye);
        Vec3 yaw = Vec3.directionFromRotation(0, owner.getYRot());
        if (yaw.dot(new Vec3(offset.x, 0, offset.z).normalize()) < KEEP_YAW) return false;
        if (target instanceof Player && target.getBoundingBox().clip(eye, eye.add(facing.scale(KEEP_RANGE))).isEmpty()) {
            return false;
        }
        return visible(owner, eye, muzzle, point) && targetable(owner, target);
    }

    static boolean targetable(ServerPlayer owner, LivingEntity target) {
        if (target == owner || target.level() != owner.level() || !target.isAlive() || target.isRemoved()
                || !target.isPickable() || target.isInvulnerable() || target.isSpectator()
                || target.isInvisibleTo(owner) || owner.isAlliedTo(target) || target.isAlliedTo(owner)
                || target instanceof TamableAnimal pet && owner.getUUID().equals(pet.getOwnerUUID())) return false;
        if (target instanceof Player player) {
            return owner.serverLevel().getServer().isPvpAllowed() && owner.canHarmPlayer(player)
                    && !player.getAbilities().invulnerable;
        }
        return target instanceof Mob;
    }

    private static Vec3 aimPoint(LivingEntity target) {
        return target.getBoundingBox().getCenter();
    }

    private static boolean visible(ServerPlayer owner, Vec3 eye, Vec3 muzzle, Vec3 point) {
        return finite(point) && clear(trace(owner.serverLevel(), owner, eye, point))
                && clear(trace(owner.serverLevel(), owner, muzzle, point));
    }

    private static boolean clear(Contact contact) {
        return contact != null && !contact.blocked();
    }

    private static Contact trace(ServerLevel level, ServerPlayer owner, Vec3 from, Vec3 to) {
        BlockHitResult wall = clip(level, owner, from, to);
        if (wall == null) return null;
        boolean blocked = wall.getType() == HitResult.Type.BLOCK;
        Vec3 limit = blocked ? wall.getLocation() : to;
        Vec3 end = limit;
        double closest = limit.distanceToSqr(from);
        FallingBlockEntity carrier = null;
        for (var candidate : level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(from, limit).inflate(.01),
                falling -> !falling.isRemoved() && RangedCrateHits.eligible(falling.getBlockState()))) {
            var bounds = candidate.getBoundingBox();
            Vec3 hit = bounds.contains(from) ? from : bounds.clip(from, limit).orElse(null);
            if (hit == null) continue;
            double distance = hit.distanceToSqr(from);
            if (distance > closest || (distance == closest
                    && (carrier == null ? blocked : candidate.getId() > carrier.getId()))) continue;
            closest = distance;
            carrier = candidate;
            end = hit;
        }
        return new Contact(from, end, null, blocked && carrier == null ? wall.getBlockPos() : null, carrier);
    }

    private static BlockHitResult clip(ServerLevel level, ServerPlayer owner, Vec3 from, Vec3 to) {
        BlockPos a = BlockPos.containing(from), b = BlockPos.containing(to);
        if (level.isOutsideBuildHeight(a) || level.isOutsideBuildHeight(b)
                || !level.getWorldBorder().isWithinBounds(a) || !level.getWorldBorder().isWithinBounds(b)
                || !level.hasChunksAt(a, b)) return null;
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
    }

    static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }
}
