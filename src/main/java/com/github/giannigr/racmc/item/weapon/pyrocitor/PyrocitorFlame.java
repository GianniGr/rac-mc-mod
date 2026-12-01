package com.github.giannigr.racmc.item.weapon.pyrocitor;

import com.github.giannigr.racmc.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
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
    static final double RANGE = 6;
    private static final double RADIUS = .32;
    private static final double WALL_CLEARANCE = .25;
    static final float DAMAGE = 1f * 5f * 1.5f;

    record Sample(Vec3 eye, Vec3 muzzle, Vec3 end, AABB bounds, List<Consumer<BooleanSupplier>> contacts) {
        Sample {
            contacts = List.copyOf(contacts);
        }

        boolean clearMuzzle(ServerPlayer owner, ServerLevel level) {
            return eye.equals(owner.getEyePosition()) && loaded(level, bounds)
                    && level.getWorldBorder().isWithinBounds(BlockPos.containing(muzzle))
                    && clip(level, owner, eye, muzzle).getType() == HitResult.Type.MISS;
        }

        // Each delivery can synchronously call external code. Even the last one can end the pull.
        boolean deliver(BooleanSupplier current) {
            for (var hit : contacts) {
                if (!current.getAsBoolean()) return false;
                hit.accept(current);
            }
            return current.getAsBoolean();
        }
    }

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
        if (!loaded(level, bounds)
                || !level.getWorldBorder().isWithinBounds(BlockPos.containing(muzzle))
                || clip(level, owner, eye, muzzle).getType() != HitResult.Type.MISS) return null;
        BlockHitResult terminal = clip(level, owner, muzzle, far);
        boolean blocked = terminal.getType() != HitResult.Type.MISS;
        Vec3 cutoff = blocked ? terminal.getLocation() : far;
        Vec3 end = blocked ? muzzle.add(forward.scale(Math.max(0, muzzle.distanceTo(cutoff) - WALL_CLEARANCE))) : far;
        var contacts = new ArrayList<Consumer<BooleanSupplier>>();
        if (blocked) captureGrounded(contacts, owner, level, muzzle, far, terminal.getBlockPos());
        captureEntities(contacts, owner, level, muzzle, cutoff);
        return new Sample(eye, muzzle, end, bounds, contacts);
    }

    private static void captureGrounded(List<Consumer<BooleanSupplier>> contacts, ServerPlayer owner, ServerLevel level,
                                        Vec3 muzzle, Vec3 far, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!RangedCrateHits.ordinary(state) || !(level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity crate)) return;
        var reward = crate.rewardId();
        contacts.add(current -> {
            if (level.getBlockState(pos) == state && level.getBlockEntity(pos) == crate
                    && !crate.isRemoved() && !crate.rewardConsumed() && Objects.equals(reward, crate.rewardId())) {
                var terminal = clip(level, owner, muzzle, far);
                if (terminal.getType() == HitResult.Type.BLOCK && terminal.getBlockPos().equals(pos)) {
                    RangedCrateHits.groundedOrdinary(owner, level, pos, current);
                }
            }
        });
    }

    private static void captureEntities(List<Consumer<BooleanSupplier>> contacts, ServerPlayer owner, ServerLevel level,
                                        Vec3 muzzle, Vec3 cutoff) {
        var source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(DamageTypes.IN_FIRE), owner);
        var bounds = new AABB(muzzle, cutoff).inflate(RADIUS);
        for (var entity : level.getEntities(owner, bounds,
                candidate -> candidate instanceof LivingEntity || candidate instanceof FallingBlockEntity)) {
            if (!visible(level, owner, muzzle, cutoff, entity.getBoundingBox())) continue;
            int entityId = entity.getId();
            BooleanSupplier stillInContact = () -> !entity.isRemoved() && entity.level() == level
                    && level.getEntity(entityId) == entity && visible(level, owner, muzzle, cutoff, entity.getBoundingBox());
            if (entity instanceof FallingBlockEntity carrier) {
                captureFalling(contacts, owner, level, carrier, stillInContact);
            } else if (entity instanceof LivingEntity living && canHurt(owner, level, living)) {
                contacts.add(current -> PyrocitorDamage.deliver(living, source, current,
                        () -> stillInContact.getAsBoolean() && canHurt(owner, level, living)));
            }
        }
    }

    private static void captureFalling(List<Consumer<BooleanSupplier>> contacts, ServerPlayer owner, ServerLevel level,
                                       FallingBlockEntity carrier, BooleanSupplier stillInContact) {
        var state = carrier.getBlockState();
        var data = carrier.blockData;
        if (!RangedCrateHits.ordinary(state) || data == null || !data.hasUUID("BoltRewardId")
                || data.getBoolean("BoltRewardConsumed")) return;
        var reward = data.getUUID("BoltRewardId");
        var position = carrier.position();
        contacts.add(current -> {
            if (carrier.getBlockState() == state && carrier.blockData == data && carrier.position().equals(position)
                    && data.hasUUID("BoltRewardId") && reward.equals(data.getUUID("BoltRewardId"))
                    && !data.getBoolean("BoltRewardConsumed") && stillInContact.getAsBoolean()) {
                RangedCrateHits.airborneOrdinary(owner, level, carrier, current);
            }
        });
    }

    private static boolean canHurt(ServerPlayer owner, ServerLevel level, LivingEntity target) {
        return target.isAlive() && !target.isRemoved() && !target.isSpectator()
                && (!(target instanceof Player other)
                || level.getServer().isPvpAllowed() && owner.canHarmPlayer(other));
    }

    private static boolean visible(ServerLevel level, ServerPlayer owner, Vec3 muzzle, Vec3 cutoff, AABB target) {
        Vec3 point = contact(muzzle, cutoff, target);
        return point != null && clip(level, owner, muzzle, point).getType() == HitResult.Type.MISS;
    }

    private static boolean loaded(ServerLevel level, AABB bounds) {
        return level.hasChunksAt(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ));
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
