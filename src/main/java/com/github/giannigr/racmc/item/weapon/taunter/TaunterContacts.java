package com.github.giannigr.racmc.item.weapon.taunter;

import com.github.giannigr.racmc.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.block.Rac1ExplosiveFuse;
import com.github.giannigr.racmc.block.Rac1FallingExplosive;
import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Loaded, directional RaC contacts and short leases over native monster targets. */
final class TaunterContacts {
    static final double MOB_RANGE = 30, CRATE_RANGE = 12;
    private static final double MIN_DOT = Math.cos(Math.toRadians(55));
    private static final int TARGET_TAIL = 20;
    private static final int TARGETS_PER_PULSE = 16, TARGETS_PER_LEVEL = 256;
    private static final Map<ServerLevel, Map<Monster, Lure>> LURES = new IdentityHashMap<>();
    private static final Set<Monster> CHANGING = Collections.newSetFromMap(new IdentityHashMap<>());

    record Cone(Vec3 origin, Vec3 eye, Vec3 facing) {
        boolean admits(Vec3 point, double range) {
            Vec3 delta = point.subtract(origin);
            return delta.lengthSqr() < range * range && delta.horizontalDistanceSqr() > 0
                    && (delta.x * facing.x + delta.z * facing.z) > MIN_DOT * delta.horizontalDistance();
        }
    }

    private record Lure(ServerPlayer owner, ItemStack stack, int slot, GameType mode,
                        LivingEntity previous, long expires) {
        boolean valid(ServerLevel level, Monster mob) {
            return TaunterUse.canUse(owner, level) && owner.getMainHandItem() == stack
                    && owner.getInventory().selected == slot
                    && owner.gameMode.getGameModeForPlayer() == mode && eligible(mob, owner)
                    && mob.distanceToSqr(owner) < MOB_RANGE * MOB_RANGE;
        }

        void restore(Monster mob) {
            if (mob.getTarget() != owner || !mob.isAlive() || mob.isRemoved()) return;
            boolean usable = previous != null && previous != owner && previous.level() == mob.level()
                    && !previous.isRemoved() && previous.isAlive() && !mob.isAlliedTo(previous)
                    && mob.canAttack(previous) && mob.isWithinRestriction(previous.blockPosition());
            mob.setTarget(usable ? previous : null);
        }
    }

    private record Crate(Vec3 point, Rac1CrateBlockEntity grounded, FallingBlockEntity airborne) {
        BlockPos pos() { return grounded == null ? airborne.blockPosition() : grounded.getBlockPos(); }
    }

    private TaunterContacts() {}

    static void pulse(ServerPlayer owner, ServerLevel level, ItemStack stack, GameType mode, BooleanSupplier current) {
        var eye = owner.getEyePosition();
        var cone = new Cone(owner.position(), eye, Vec3.directionFromRotation(0, owner.getYRot()));
        var mobs = level.getEntitiesOfClass(Monster.class, new AABB(cone.origin, cone.origin).inflate(MOB_RANGE),
                mob -> eligible(mob, owner) && cone.admits(mob.position(), MOB_RANGE));
        mobs.sort(Comparator.<Monster>comparingDouble(owner::distanceToSqr).thenComparingInt(Monster::getId));
        var crate = chooseCrate(owner, level, cone);
        int admitted = 0;
        for (var mob : mobs) {
            if (!current.getAsBoolean()) return;
            if (admitted >= TARGETS_PER_PULSE) break;
            if (eligible(mob, owner) && cone.admits(mob.position(), MOB_RANGE)
                    && visible(owner, level, cone.eye, mob.getEyePosition(), null)) {
                admitted++;
                lure(level, mob, owner, stack, mode, current);
            }
        }
        if (crate != null && current.getAsBoolean()) {
            hitCrate(owner, level, crate, () -> current.getAsBoolean()
                    && cone.admits(crate.point, CRATE_RANGE)
                    && visible(owner, level, cone.eye, crate.point, crate.grounded == null ? null : crate.pos()));
        }
    }

    private static boolean eligible(Monster mob, ServerPlayer owner) {
        return mob.isAlive() && !mob.isRemoved() && mob.level() == owner.level() && !mob.isNoAi()
                && !(mob instanceof NeutralMob) && !(mob instanceof WitherBoss)
                && !mob.getBrain().checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)
                && !owner.getAbilities().invulnerable && !mob.isAlliedTo(owner) && mob.canAttack(owner)
                && mob.canAttackType(EntityType.PLAYER)
                && mob.isWithinRestriction(owner.blockPosition())
                && mob.distanceToSqr(owner) < Math.pow(mob.getAttributeValue(Attributes.FOLLOW_RANGE), 2);
    }

    private static void lure(ServerLevel level, Monster mob, ServerPlayer owner, ItemStack stack, GameType mode,
                             BooleanSupplier current) {
        var targets = LURES.computeIfAbsent(level, key -> new IdentityHashMap<>());
        var old = targets.get(mob);
        var before = mob.getTarget();
        long now = level.getGameTime();
        if (CHANGING.contains(mob)) return;
        boolean retained = old != null && before == old.owner;
        if (retained && old.owner != owner && old.expires > now && old.valid(level, mob)
                && mob.distanceToSqr(old.owner) <= mob.distanceToSqr(owner)) return;
        if (old == null && (before == owner || targets.size() >= TARGETS_PER_LEVEL)) return;
        if (before == owner && !retained) return;
        var next = new Lure(owner, stack, owner.getInventory().selected, mode,
                retained ? old.previous : before, now + TARGET_TAIL);
        CHANGING.add(mob);
        try {
            if (before != owner) mob.setTarget(owner); // Native event admits, vetoes, or substitutes the target.
            if (mob.getTarget() != owner) return;
            if (current.getAsBoolean() && next.valid(level, mob)) targets.put(mob, next);
            else if (targets.remove(mob, old) || old == null) next.restore(mob);
        } finally {
            CHANGING.remove(mob);
        }
    }

    static void expire(ServerLevel level) {
        var targets = LURES.get(level);
        if (targets == null) return;
        long now = level.getGameTime();
        // Remove before calling target events; those callbacks may start another legitimate use.
        var expired = new ArrayList<Map.Entry<Monster, Lure>>();
        for (var it = targets.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var mob = entry.getKey();
            var lure = entry.getValue();
            if (mob.getTarget() == lure.owner && now < lure.expires && lure.valid(level, mob)) continue;
            expired.add(Map.entry(mob, lure));
            it.remove();
        }
        for (var entry : expired) {
            var mob = entry.getKey();
            if (targets.containsKey(mob) || !CHANGING.add(mob)) continue;
            try {
                entry.getValue().restore(mob);
            } finally {
                CHANGING.remove(mob);
            }
        }
        if (targets.isEmpty()) LURES.remove(level, targets);
    }

    static void clear(MinecraftServer server) {
        LURES.keySet().removeIf(level -> level.getServer() == server);
    }

    private static Crate chooseCrate(ServerPlayer owner, ServerLevel level, Cone cone) {
        var candidates = new ArrayList<Crate>();
        var min = BlockPos.containing(cone.origin.subtract(CRATE_RANGE, CRATE_RANGE, CRATE_RANGE));
        var max = BlockPos.containing(cone.origin.add(CRATE_RANGE, CRATE_RANGE, CRATE_RANGE));
        for (int x = SectionPos.blockToSectionCoord(min.getX()); x <= SectionPos.blockToSectionCoord(max.getX()); x++) {
            for (int z = SectionPos.blockToSectionCoord(min.getZ()); z <= SectionPos.blockToSectionCoord(max.getZ()); z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var entry : chunk.getBlockEntities().entrySet()) {
                    if (!(entry.getValue() instanceof Rac1CrateBlockEntity crate) || crate.isRemoved()
                            || !RangedCrateHits.eligible(crate.getBlockState())) continue;
                    Vec3 point = Vec3.atCenterOf(entry.getKey());
                    if (cone.admits(point, CRATE_RANGE)
                            && visible(owner, level, cone.eye, point, entry.getKey())) {
                        candidates.add(new Crate(point, crate, null));
                    }
                }
            }
        }
        for (var carrier : level.getEntitiesOfClass(FallingBlockEntity.class,
                new AABB(cone.origin, cone.origin).inflate(CRATE_RANGE),
                entity -> !entity.isRemoved() && RangedCrateHits.eligible(entity.getBlockState()))) {
            var point = carrier.getBoundingBox().getCenter();
            if (cone.admits(point, CRATE_RANGE) && visible(owner, level, cone.eye, point, null)) {
                candidates.add(new Crate(point, null, carrier));
            }
        }
        return candidates.isEmpty() ? null : candidates.get(level.random.nextInt(candidates.size()));
    }

    private static boolean visible(ServerPlayer owner, ServerLevel level, Vec3 from, Vec3 to, BlockPos endpoint) {
        var cell = BlockPos.containing(to);
        if (!level.hasChunksAt(BlockPos.containing(from), cell) || !level.getWorldBorder().isWithinBounds(cell)
                || level.isOutsideBuildHeight(cell)) return false;
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(endpoint);
    }

    private static void hitCrate(ServerPlayer owner, ServerLevel level, Crate crate, BooleanSupplier current) {
        var pos = crate.pos();
        if (!current.getAsBoolean() || !level.hasChunkAt(pos)) return;
        if (crate.grounded != null) {
            if (level.getBlockEntity(pos) != crate.grounded) return;
            if (RangedCrateHits.ordinary(crate.grounded.getBlockState())) {
                RangedCrateHits.groundedOrdinary(owner, level, pos, current);
            } else {
                armGrounded(owner, level, crate.grounded, current);
            }
        } else if (crate.point.equals(crate.airborne.getBoundingBox().getCenter())) {
            if (RangedCrateHits.ordinary(crate.airborne.getBlockState())) {
                RangedCrateHits.airborneOrdinary(owner, level, crate.airborne, current);
            } else {
                armAirborne(owner, level, crate.airborne, current);
            }
        }
    }

    private static boolean mayArm(ServerPlayer owner, ServerLevel level, BlockPos pos, BooleanSupplier current) {
        return current.getAsBoolean() && TaunterUse.canUse(owner, level)
                && level.getServer().getPlayerList().getPlayer(owner.getUUID()) == owner
                && level.hasChunkAt(pos) && !level.isOutsideBuildHeight(pos)
                && level.getWorldBorder().isWithinBounds(pos) && level.mayInteract(owner, pos)
                && !owner.blockActionRestricted(level, pos, owner.gameMode.getGameModeForPlayer());
    }

    private static void armGrounded(ServerPlayer owner, ServerLevel level, Rac1CrateBlockEntity crate,
                                    BooleanSupplier current) {
        var pos = crate.getBlockPos();
        var state = crate.getBlockState();
        if (!RangedCrateHits.eligible(state) || RangedCrateHits.ordinary(state) || crate.isRemoved()
                || crate.rewardConsumed() || !mayArm(owner, level, pos, current)) return;
        crate.initializeReward();
        var id = crate.rewardId();
        if (id == null || NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, owner)).isCanceled()) return;
        if (mayArm(owner, level, pos, current) && level.getBlockEntity(pos) == crate
                && !crate.isRemoved() && !crate.rewardConsumed() && id.equals(crate.rewardId())
                && level.getBlockState(pos) == state) crate.blasterHit();
    }

    private static void armAirborne(ServerPlayer owner, ServerLevel level, FallingBlockEntity carrier,
                                    BooleanSupplier current) {
        var pos = carrier.blockPosition();
        var point = carrier.position();
        var state = carrier.getBlockState();
        var data = carrier.blockData;
        if (!RangedCrateHits.eligible(state) || RangedCrateHits.ordinary(state) || carrier.isRemoved()
                || carrier.level() != level || data == null || !data.hasUUID("BoltRewardId")
                || data.getBoolean("BoltRewardConsumed") || !mayArm(owner, level, pos, current)) return;
        var id = data.getUUID("BoltRewardId");
        if (NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, owner)).isCanceled()
                || !mayArm(owner, level, pos, current) || carrier.isRemoved() || carrier.level() != level
                || !point.equals(carrier.position()) || carrier.getBlockState() != state || carrier.blockData != data
                || !data.hasUUID("BoltRewardId") || !id.equals(data.getUUID("BoltRewardId"))
                || data.getBoolean("BoltRewardConsumed")) return;
        if (carrier instanceof Rac1FallingExplosive explosive) {
            explosive.blasterHit();
        } else {
            // A legacy falling crate may still be waiting for the normal carrier migration.
            var fuse = new Rac1ExplosiveFuse();
            fuse.load(data);
            if (fuse.blasterHit(() -> 5 + level.random.nextInt(11), level.getGameTime())) fuse.save(data);
        }
    }
}
