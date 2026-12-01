package com.github.giannigr.racmc.item.weapon.walloper;

import com.github.giannigr.racmc.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.block.Rac1ExplosiveFuse;
import com.github.giannigr.racmc.block.Rac1FallingExplosive;
import com.github.giannigr.racmc.item.Rac1WrenchBlockPolicy.Action;
import com.github.giannigr.racmc.item.Rac1WrenchEvents;
import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Source fan of three close spheres. Every candidate must also have native terrain line of sight. */
final class WalloperContacts {
    static final double AHEAD = .8, RADIUS = .8;
    private static final float SIDE = 50 * Mth.DEG_TO_RAD;

    record Sample(Vec3 root, Vec3 aim, List<Vec3> centers) {
        static Sample at(Vec3 root, Vec3 aim) {
            return new Sample(root, aim, List.of(root.add(aim.scale(AHEAD)),
                    root.add(aim.yRot(SIDE).scale(AHEAD)), root.add(aim.yRot(-SIDE).scale(AHEAD))));
        }

        AABB bounds() { return new AABB(root, root).inflate(AHEAD + RADIUS); }

        Vec3 contact(AABB box, boolean direct) {
            for (int i = 0; i < (direct ? 1 : centers.size()); i++) {
                var center = centers.get(i);
                var point = new Vec3(Math.clamp(center.x, box.minX, box.maxX),
                        Math.clamp(center.y, box.minY, box.maxY), Math.clamp(center.z, box.minZ, box.maxZ));
                if (center.distanceToSqr(point) <= RADIUS * RADIUS && point.subtract(root).dot(aim) >= 0) {
                    if (!direct || box.inflate(.025).contains(root)
                            || box.inflate(.025).clip(root, root.add(aim.scale(AHEAD + RADIUS))).isPresent()) return point;
                }
            }
            return null;
        }
    }

    private WalloperContacts() {}

    static boolean canLunge(ServerPlayer player, Vec3 velocity) {
        var level = player.serverLevel();
        var destination = player.getBoundingBox().move(velocity);
        var route = player.getBoundingBox().expandTowards(velocity).deflate(1e-5);
        var support = new AABB(destination.minX, destination.minY - .55, destination.minZ,
                destination.maxX, destination.minY, destination.maxZ).deflate(1e-5);
        return loaded(level, route) && level.noCollision(player, route)
                && level.getBlockCollisions(player, support).iterator().hasNext();
    }

    static void deliver(ServerPlayer owner, Vec3 aim, Set<UUID> entities, Set<BlockPos> blocks,
                        BooleanSupplier current, BiConsumer<Vec3, Boolean> impact) {
        var level = owner.serverLevel();
        var origin = owner.position();
        var eye = owner.getEyePosition();
        var sample = Sample.at(eye.add(0, -.67, 0), aim);
        if (!loaded(level, sample.bounds()) || !visible(level, owner, eye, sample.root(), null)) return;
        var contacts = new ArrayList<Runnable>();
        BooleanSupplier valid = () -> current.getAsBoolean() && origin.equals(owner.position())
                && eye.equals(owner.getEyePosition());
        for (var candidate : level.getEntities(owner, sample.bounds(), entity -> !entities.contains(entity.getUUID()))) {
            if (candidate instanceof LivingEntity living && canHurt(owner, level, living)
                    && visibleContact(owner, sample, living) != null) {
                contacts.add(() -> {
                    Vec3 point = visibleContact(owner, sample, living);
                    if (point == null || !canHurt(owner, level, living) || !entities.add(living.getUUID())
                            || !CommonHooks.onPlayerAttackTarget(owner, living) || !valid.getAsBoolean()
                            || !canHurt(owner, level, living) || visibleContact(owner, sample, living) == null) return;
                    if (living.hurt(owner.damageSources().playerAttack(owner), WalloperPunch.DAMAGE)) {
                        if (living.level() == level && valid.getAsBoolean() && aim.horizontalDistanceSqr() > 1e-4) {
                            var before = living.getDeltaMovement();
                            living.knockback(.95, -aim.x, -aim.z);
                            if (!living.getDeltaMovement().equals(before)) living.hurtMarked = true;
                        }
                        impact.accept(living.position().add(0, .5, 0), true);
                    }
                });
            } else if (candidate instanceof FallingBlockEntity carrier && crate(carrier.getBlockState())
                    && visibleContact(owner, sample, carrier) != null) {
                captureFalling(contacts, owner, sample, carrier, entities, valid, impact);
            }
        }
        for (var cursor : BlockPos.betweenClosed(BlockPos.containing(sample.bounds().minX, sample.bounds().minY,
                sample.bounds().minZ), BlockPos.containing(sample.bounds().maxX, sample.bounds().maxY,
                sample.bounds().maxZ))) {
            if (!blocks.contains(cursor)) captureGrounded(contacts, owner, sample, cursor.immutable(), blocks, valid, impact);
        }
        for (var contact : contacts) {
            if (!valid.getAsBoolean()) return;
            contact.run();
        }
    }

    private static boolean canHurt(ServerPlayer owner, ServerLevel level, LivingEntity target) {
        return target.level() == level && target.isAlive() && !target.isRemoved() && !target.isSpectator()
                && target.isAttackable() && (!(target instanceof Player other)
                || level.getServer().isPvpAllowed() && owner.canHarmPlayer(other));
    }

    private static boolean crate(BlockState state) {
        return RangedCrateHits.eligible(state) && Rac1WrenchEvents.action(state) != Action.PROTECTED;
    }

    private static void captureGrounded(List<Runnable> contacts, ServerPlayer owner, Sample sample, BlockPos pos,
                                        Set<BlockPos> attempted, BooleanSupplier valid, BiConsumer<Vec3, Boolean> impact) {
        var level = owner.serverLevel();
        var state = level.getBlockState(pos);
        if (!crate(state) || !(level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity entity)
                || entity.isRemoved() || entity.rewardConsumed()) return;
        Vec3 point = null;
        for (var box : state.getCollisionShape(level, pos).toAabbs()) {
            var contact = sample.contact(box.move(pos), false);
            if (contact != null && visible(level, owner, sample.root(), contact, pos)) {
                point = contact;
                break;
            }
        }
        if (point == null) return;
        var hit = point;
        BooleanSupplier stillThere = () -> valid.getAsBoolean() && level.getBlockEntity(pos) == entity
                && level.getBlockState(pos) == state && !entity.isRemoved() && !entity.rewardConsumed()
                && crate(state) && visible(level, owner, sample.root(), hit, pos);
        contacts.add(() -> {
            if (!stillThere.getAsBoolean() || !attempted.add(pos)) return;
            boolean accepted;
            if (RangedCrateHits.ordinary(state)) {
                accepted = RangedCrateHits.groundedOrdinary(owner, level, pos, stillThere);
            } else {
                entity.initializeReward();
                var id = entity.rewardId();
                accepted = id != null && protectedRed(owner, pos, state,
                        () -> stillThere.getAsBoolean() && id.equals(entity.rewardId()))
                        && (entity.fuse.remaining() == Rac1ExplosiveFuse.IDLE ? entity.arm(true) : entity.blasterHit());
            }
            if (accepted) impact.accept(hit, false);
        });
    }

    private static void captureFalling(List<Runnable> contacts, ServerPlayer owner, Sample sample,
                                       FallingBlockEntity carrier, Set<UUID> attempted, BooleanSupplier valid,
                                       BiConsumer<Vec3, Boolean> impact) {
        var level = owner.serverLevel();
        var state = carrier.getBlockState();
        var data = carrier.blockData;
        if (data == null || !data.hasUUID("BoltRewardId") || data.getBoolean("BoltRewardConsumed")) return;
        var id = data.getUUID("BoltRewardId");
        var position = carrier.position();
        BooleanSupplier stillThere = () -> valid.getAsBoolean() && carrier.level() == level && !carrier.isRemoved()
                && carrier.position().equals(position) && carrier.blockData == data && carrier.getBlockState() == state
                && data.hasUUID("BoltRewardId") && Objects.equals(id, data.getUUID("BoltRewardId"))
                && !data.getBoolean("BoltRewardConsumed") && crate(state) && visibleContact(owner, sample, carrier) != null;
        contacts.add(() -> {
            if (!stillThere.getAsBoolean() || !attempted.add(carrier.getUUID())) return;
            Vec3 hit = visibleContact(owner, sample, carrier);
            boolean accepted = RangedCrateHits.ordinary(state)
                    ? RangedCrateHits.airborneOrdinary(owner, level, carrier, stillThere)
                    : protectedRed(owner, carrier.blockPosition(), state, stillThere) && armFalling(level, carrier);
            if (accepted) impact.accept(hit, false);
        });
    }

    private static boolean armFalling(ServerLevel level, FallingBlockEntity carrier) {
        if (carrier instanceof Rac1FallingExplosive explosive) {
            if (explosive.fuse.remaining() != Rac1ExplosiveFuse.IDLE) return explosive.blasterHit();
            explosive.arm(true);
            return explosive.fuse.remaining() == 1;
        }
        // A vanilla carrier can be observed before the normal next-tick migration.
        var fuse = new Rac1ExplosiveFuse();
        fuse.load(carrier.blockData);
        if (!(fuse.remaining() == Rac1ExplosiveFuse.IDLE ? fuse.arm(true, level.getGameTime())
                : fuse.blasterHit(() -> 5 + level.random.nextInt(11), level.getGameTime()))) return false;
        fuse.save(carrier.blockData);
        return true;
    }

    private static boolean protectedRed(ServerPlayer owner, BlockPos pos, BlockState state, BooleanSupplier current) {
        var level = owner.serverLevel();
        return allowsBlock(owner, level, pos) && current.getAsBoolean()
                && !NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, owner)).isCanceled()
                && current.getAsBoolean() && allowsBlock(owner, level, pos);
    }

    private static boolean allowsBlock(ServerPlayer owner, ServerLevel level, BlockPos pos) {
        return level.getServer().getPlayerList().getPlayer(owner.getUUID()) == owner && level.hasChunkAt(pos)
                && !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(owner, pos)
                && !owner.blockActionRestricted(level, pos, owner.gameMode.getGameModeForPlayer());
    }

    private static Vec3 visibleContact(ServerPlayer owner, Sample sample, net.minecraft.world.entity.Entity entity) {
        var point = sample.contact(entity.getBoundingBox(), entity instanceof Player);
        return point != null && visible(owner.serverLevel(), owner, sample.root(), point, null) ? point : null;
    }

    private static boolean visible(ServerLevel level, ServerPlayer owner, Vec3 from, Vec3 to, BlockPos allowed) {
        var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(allowed);
    }

    private static boolean loaded(ServerLevel level, AABB area) {
        var min = BlockPos.containing(area.minX, area.minY, area.minZ);
        var max = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        return level.hasChunksAt(min, max) && level.getWorldBorder().isWithinBounds(min)
                && level.getWorldBorder().isWithinBounds(max);
    }
}
