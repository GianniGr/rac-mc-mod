package com.github.giannigr.racmc.actions;

import com.github.giannigr.racmc.item.Rac1WrenchBlockPolicy;
import com.github.giannigr.racmc.item.Rac1WrenchEvents;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Authored Steve-relative contacts. All offsets are Minecraft blocks, not sampled retail joints. */
final class WrenchGroundContacts {
    private static final double TIP_RADIUS = 0.24;
    private static final int MAX_CANDIDATES = 64;
    private static final int MAX_RECEIVERS = 24;
    private static final int MAX_BLOCKS = 16;

    private WrenchGroundContacts() {}

    static void deliver(ServerPlayer owner, WrenchGroundAttack attack, Vec3 from, Vec3 to,
            long sourceUpdate) {
        var previous = pose(attack, from, attack.age - 1);
        var current = pose(attack, to, attack.age);
        var segments = WrenchContact.sweep(previous.hand, previous.head, current.hand, current.head);
        Vec3 tip = WrenchActions.vec(current.head);
        AABB search = new AABB(from, to).inflate(2.4);
        if (!loaded(owner, search.minX, search.minZ, search.maxX, search.maxZ)) return;
        var candidates = new ArrayList<LivingEntity>();
        owner.level().getEntities(EntityTypeTest.forClass(LivingEntity.class), search,
                target -> target != owner && target.isAlive() && !target.isSpectator(),
                candidates, MAX_CANDIDATES + 1);
        // A truncated list cannot prove that the first obstruction was considered.
        if (candidates.size() > MAX_CANDIDATES) return;
        candidates.sort(Comparator.comparingInt(LivingEntity::getId));
        Map<LivingEntity, WrenchContact.Segment> contacts = new LinkedHashMap<>();
        var blocks = new LinkedHashMap<BlockPos, WrenchContact.Segment>();
        for (var segment : segments) {
            var collision = clip(owner, WrenchActions.vec(segment.from()), WrenchActions.vec(segment.to()));
            double nearest = wallFraction(segment, collision);
            LivingEntity first = null;
            for (var candidate : candidates) {
                double fraction = WrenchContact.intersection(segment, box(candidate.getBoundingBox()));
                if (fraction < nearest) {
                    nearest = fraction;
                    first = candidate;
                }
            }
            if (first != null) contacts.putIfAbsent(first, segment);
            else if (collision.getType() == HitResult.Type.BLOCK) blocks.putIfAbsent(collision.getBlockPos(), segment);
        }
        boolean openTip = clear(owner, WrenchActions.vec(current.hand), tip);
        if (openTip) {
            for (var candidate : candidates) {
                if (!contacts.containsKey(candidate)
                        && WrenchContact.sphereIntersects(current.head, TIP_RADIUS,
                                box(candidate.getBoundingBox()))) {
                    contacts.put(candidate, null);
                }
            }
            var nearby = new LinkedHashSet<BlockPos>();
            WrenchSlamBlocks.sphere(current.head, TIP_RADIUS, nearby);
            for (BlockPos pos : nearby) {
                if (!loaded(owner, tip, Vec3.atCenterOf(pos))) continue;
                var hit = clip(owner, tip, Vec3.atCenterOf(pos));
                if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
                    blocks.putIfAbsent(pos, new WrenchContact.Segment(current.head,
                            WrenchActions.vector(Vec3.atCenterOf(pos))));
                }
            }
        }
        // Capture existing state/lifecycle before calling any entity/protection callbacks.
        var crateContacts = WrenchSlamBlocks.snapshot(owner, blocks.keySet());
        for (var entry : contacts.entrySet()) {
            if (!live(owner, attack)) return;
            var target = entry.getKey();
            if (attack.receivers.size() >= MAX_RECEIVERS) break;
            if (attack.receivers.contains(target.getUUID())
                    || !canHit(owner, attack, target, entry.getValue(), current)) continue;
            attack.receivers.add(target.getUUID());
            if (WrenchActions.attackAllowed(owner, target) && !target.skipAttackInteraction(owner)
                    && live(owner, attack) && canHit(owner, attack, target, entry.getValue(), current)) {
                WrenchDamageDelivery.groundHurt(owner, target, sourceUpdate,
                        () -> live(owner, attack) && attack.claimHitSound());
            }
        }
        for (var candidate : crateContacts) {
            if (!live(owner, attack)) return;
            if (attack.blocks.size() >= MAX_BLOCKS) break;
            if (attack.blocks.contains(candidate.pos().asLong())) continue;
            var path = blocks.get(candidate.pos());
            var hit = crateHit(owner, attack, candidate, path, current);
            if (hit != null && attack.blocks.add(candidate.pos().asLong())
                    && WrenchActions.blockContactAllowed(owner, candidate.pos(), hit.getDirection())
                    && crateHit(owner, attack, candidate, path, current) != null) {
                WrenchActions.groundCrateContact(owner, candidate,
                        () -> crateHit(owner, attack, candidate, path, current) != null);
            }
        }
    }

    private static boolean live(ServerPlayer owner, WrenchGroundAttack attack) {
        return WrenchActions.ownsGround(owner, attack) && attack.valid(owner)
                && owner.position().equals(attack.contactPosition);
    }

    private static boolean canHit(ServerPlayer owner, WrenchGroundAttack attack, LivingEntity target,
            WrenchContact.Segment segment, Pose pose) {
        if (target.level() != attack.level || !target.isAlive() || target.isSpectator()
                || !target.isAttackable() || !owner.canInteractWithEntity(target, 0)
                || !owner.canAttack(target) || (target instanceof Player other && !owner.canHarmPlayer(other))
                || !owner.level().getWorldBorder().isWithinBounds(target.blockPosition())) return false;
        Vec3 eye = owner.getEyePosition();
        Vec3 targetEye = target.getEyePosition();
        if (!loaded(owner, eye, targetEye) || !owner.hasLineOfSight(target)) return false;
        AABB bounds = target.getBoundingBox();
        Vec3 point;
        if (segment == null) {
            Vec3 tip = WrenchActions.vec(pose.head);
            if (!WrenchContact.sphereIntersects(pose.head, TIP_RADIUS, box(bounds))
                    || !clear(owner, WrenchActions.vec(pose.hand), tip)) return false;
            point = new Vec3(Math.clamp(tip.x, bounds.minX, bounds.maxX),
                    Math.clamp(tip.y, bounds.minY, bounds.maxY),
                    Math.clamp(tip.z, bounds.minZ, bounds.maxZ));
            if (!clear(owner, tip, point)) return false;
        } else {
            double fraction = WrenchContact.intersection(segment, box(bounds));
            Vec3 start = WrenchActions.vec(segment.from());
            Vec3 end = WrenchActions.vec(segment.to());
            if (!Double.isFinite(fraction) || !loaded(owner, start, end)
                    || fraction >= wallFraction(segment, clip(owner, start, end))) return false;
            point = start.lerp(end, fraction);
        }
        return inFront(owner.position(), attack.yaw, point) && clear(owner, eye, point);
    }

    private static BlockHitResult crateHit(ServerPlayer owner, WrenchGroundAttack attack,
            WrenchSlamBlocks.Candidate candidate, WrenchContact.Segment path, Pose pose) {
        var level = owner.serverLevel();
        var pos = candidate.pos();
        Vec3 center = Vec3.atCenterOf(pos);
        Vec3 eye = owner.getEyePosition();
        if (!live(owner, attack) || !loaded(owner, eye, center) || level.isOutsideBuildHeight(pos)
                || !level.getWorldBorder().isWithinBounds(pos) || !owner.canInteractWithBlock(pos, 0)
                || !level.mayInteract(owner, pos)
                || owner.blockActionRestricted(level, pos, owner.gameMode.getGameModeForPlayer())
                || level.getBlockState(pos) != candidate.state()
                || level.getBlockEntity(pos) != candidate.entity()
                || !inFront(owner.position(), attack.yaw, center)) return null;
        var policy = Rac1WrenchEvents.action(candidate.state());
        if (policy != Rac1WrenchBlockPolicy.Action.INSTANT_CRATE
                && policy != Rac1WrenchBlockPolicy.Action.EXPLOSIVE_ADAPTER_REQUIRED) return null;
        var from = WrenchActions.vec(path.from());
        var to = WrenchActions.vec(path.to());
        if (!loaded(owner, from, to)
                || path.from().equals(pose.head) && !clear(owner, WrenchActions.vec(pose.hand), from)) return null;
        var collision = clip(owner, from, to);
        if (collision.getType() != HitResult.Type.BLOCK || !collision.getBlockPos().equals(pos)) return null;
        var hit = clip(owner, eye, center);
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) ? hit : null;
    }

    private static boolean inFront(Vec3 base, float yaw, Vec3 point) {
        return point.subtract(base).dot(Vec3.directionFromRotation(0, yaw)) >= 0;
    }

    private static Pose pose(WrenchGroundAttack attack, Vec3 base, int age) {
        double progress = attack.swing.contactProgress(age);
        double side = attack.arm == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : -1;
        double turn = attack.swing == WrenchGroundSwing.B ? -side : side;
        Vec3 forward = Vec3.directionFromRotation(0, attack.yaw);
        Vec3 right = Vec3.directionFromRotation(0, attack.yaw + 90);
        Vec3 hand = base.add(forward.scale(0.35)).add(right.scale(side * 0.28))
                .add(0, attack.swing == WrenchGroundSwing.C ? 1.26 - progress * 0.46 : .97, 0);
        Vec3 heading = Vec3.directionFromRotation(0, attack.yaw + (float) (turn * (65 - 130 * progress)));
        double reach = 1.36 + 0.22 * Math.sin(Math.PI * progress);
        Vec3 head = base.add(heading.scale(reach)).add(0,
                attack.swing == WrenchGroundSwing.C ? 1.48 - 0.74 * progress
                        : 1.07 + turn * (progress - 0.5) * 0.20, 0);
        return new Pose(WrenchActions.vector(hand), WrenchActions.vector(head));
    }

    private static boolean loaded(ServerPlayer owner, Vec3 from, Vec3 to) {
        return loaded(owner, Math.min(from.x, to.x), Math.min(from.z, to.z),
                Math.max(from.x, to.x), Math.max(from.z, to.z));
    }

    private static boolean loaded(ServerPlayer owner, double minX, double minZ, double maxX, double maxZ) {
        var min = BlockPos.containing(minX - 0.0001, 0, minZ - 0.0001);
        var max = BlockPos.containing(maxX + 0.0001, 0, maxZ + 0.0001);
        // Chunk checks only: no getChunk, even at diagonals or for a modded giant target.
        if (max.getX() - min.getX() > 16 || max.getZ() - min.getZ() > 16) return false;
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (!owner.level().hasChunk(x, z)) return false;
            }
        }
        return true;
    }

    private static boolean clear(ServerPlayer owner, Vec3 from, Vec3 to) {
        return loaded(owner, from, to) && clip(owner, from, to).getType() == HitResult.Type.MISS;
    }

    private static BlockHitResult clip(ServerPlayer owner, Vec3 from, Vec3 to) {
        return owner.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, owner));
    }

    private static double wallFraction(WrenchContact.Segment segment, BlockHitResult hit) {
        if (hit.getType() == HitResult.Type.MISS) return Double.POSITIVE_INFINITY;
        double length = segment.to().subtract(segment.from()).length();
        return length == 0 ? 0 : hit.getLocation().distanceTo(WrenchActions.vec(segment.from())) / length;
    }

    private static WrenchContact.Box box(AABB bounds) {
        return new WrenchContact.Box(new ActionVector(bounds.minX, bounds.minY, bounds.minZ),
                new ActionVector(bounds.maxX, bounds.maxY, bounds.maxZ));
    }

    private record Pose(ActionVector hand, ActionVector head) {}
}
