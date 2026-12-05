package com.github.giannigr.racmc.gameplay.actions;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** One server-owned grounded action in the shared wrench session. */
final class WrenchGroundAttack {
    private static final long NO_PRESS = Long.MIN_VALUE;

    final long id;
    final Level level;
    final int slot;
    final ItemStack held;
    final ItemStack original;
    final HumanoidArm arm;
    final Set<UUID> receivers = new HashSet<>();
    final Set<Long> blocks = new HashSet<>();
    WrenchGroundSwing swing = WrenchGroundSwing.A;
    int age;
    int outgoingAge;
    float yaw;
    float outgoingYaw;
    private Vec3 previousPosition;
    Vec3 contactPosition;
    private long tick;
    private long press = NO_PRESS;
    private boolean hitSound;

    WrenchGroundAttack(ServerPlayer player, long id, long tick) {
        this.id = id;
        this.tick = tick;
        level = player.level();
        slot = player.getInventory().selected;
        held = player.getMainHandItem();
        original = held.copy();
        arm = player.getMainArm();
        yaw = outgoingYaw = Mth.wrapDegrees(player.getYRot());
        previousPosition = player.position();
    }

    static boolean eligible(ServerPlayer player) {
        return WrenchActions.isWrench(player.getMainHandItem()) && player.isAlive()
                && player.onGround() && !player.isShiftKeyDown() && !player.isAutoSpinAttack()
                && !player.getCooldowns().isOnCooldown(player.getMainHandItem().getItem())
                && player.level().hasChunkAt(player.blockPosition())
                && player.level().getWorldBorder().isWithinBounds(player.blockPosition())
                && Float.isFinite(player.getYRot()) && WrenchActions.valid(player);
    }

    boolean valid(ServerPlayer player) {
        return player.level() == level && slot == player.getInventory().selected
                && held == player.getMainHandItem() && ItemStack.matches(held, original)
                && arm == player.getMainArm() && eligible(player);
    }

    void buffer(long receiptTick) {
        if (swing.canBuffer()) {
            press = (receiptTick - 1) * WrenchGroundSwing.UPDATES_PER_TICK + 1;
        }
    }

    boolean claimHitSound() {
        if (hitSound) return false;
        hitSound = true;
        return true;
    }

    /** False means invalid or finished. Gaps never replay old contacts at a later position. */
    boolean advance(ServerPlayer player, long now) {
        if (!valid(player)) return false;
        if (now == tick) return true;
        Vec3 position = player.position();
        if (now != tick + 1 || previousPosition.distanceToSqr(position) > 4) return false;
        tick = now;
        contactPosition = position;
        int updates = WrenchGroundSwing.UPDATES_PER_TICK;
        for (int step = 0; step < updates; step++) {
            long update = (now - 1) * updates + step + 1;
            if (!WrenchActions.ownsGround(player, this) || !valid(player)
                    || !player.position().equals(position)) return false;
            if (press != NO_PRESS && swing.canChain(age + 1, update - press)) {
                outgoingAge = age;
                outgoingYaw = yaw;
                swing = swing.next();
                yaw = Mth.wrapDegrees(player.getYRot());
                age = 0;
                press = NO_PRESS;
                receivers.clear();
                blocks.clear();
                hitSound = false;
                // No old or new contact in the transition substep.
                continue;
            }
            if (++age > swing.recoveryEnd()) return false;
            if (swing.active(age)) {
                Vec3 from = previousPosition.lerp(position, (double) step / updates);
                Vec3 to = previousPosition.lerp(position, (step + 1.0) / updates);
                WrenchGroundContacts.deliver(player, this, from, to,
                        (player.server.getTickCount() - 1L) * updates + step + 1);
            }
        }
        previousPosition = position;
        return valid(player) && player.position().equals(position);
    }
}
