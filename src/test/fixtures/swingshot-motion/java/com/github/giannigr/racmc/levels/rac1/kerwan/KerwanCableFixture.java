package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Source-clock consequence model for one rider on synthetic downhill two-point cables. */
public final class KerwanCableFixture {
    private static final double SCALE = KerwanLevel.BLOCKS_PER_SOURCE_UNIT;
    private static final int SOURCE_HZ = 60;
    private static final int STEPS_PER_TICK = SOURCE_HZ / 20;
    private static final double SPEED_LIMIT = 14 * SCALE / SOURCE_HZ;
    private static final double ACCELERATION = 9 * SCALE / (SOURCE_HZ * SOURCE_HZ);
    private static final double EXIT_GRAVITY = 24 * SCALE / (SOURCE_HZ * SOURCE_HZ);
    private static final int EXIT_STEPS = 5;
    private static final int REGRAB_STEPS = 8;

    record Step(Vec3 movement, Vec3 nativeVelocity) {}
    record Line(Vec3 start, Vec3 end) {
        Line {
            double length = start.distanceTo(end);
            if (!(length > 0) || !Double.isFinite(length) || !(end.y < start.y)) {
                throw new IllegalArgumentException("Expected a finite downhill cable");
            }
        }
    }

    private enum Pose {
        GRAB(0x73), SLIDE(0x66);

        final int sourceSequence;

        Pose(int sourceSequence) {
            this.sourceSequence = sourceSequence;
        }
    }

    private final ServerPlayer player;
    private Vec3 direction;
    private double length;
    private double distance;
    private double speed;
    private Pose pose;
    private boolean wasAttackHeld;
    private int exitSteps;
    private int lockout;
    private Vec3 momentum = Vec3.ZERO;

    KerwanCableFixture(ServerPlayer player) {
        this.player = player;
    }

    static boolean mayAttach(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isPassenger() && !player.isFallFlying()
                && !player.getAbilities().flying && !player.isInWater() && !player.isInLava()
                && !player.isUsingItem() && sharedTraversalFree(player)
                && player.getInventory().contains(stack -> stack.is(RacMcItems.OMNIWRENCH.get()));
    }

    public static boolean sharedTraversalFree(ServerPlayer player) {
        return !SwingshotServer.replacesTravel(player)
                && !Rac1ClankRuntime.ownsTravel(player) && !CrankServer.ownsTravel(player)
                && !Rac1GoldBoltStage.blocks(player);
    }

    boolean tryGrab(Line line, boolean attackHeld) {
        boolean freshAttack = attackHeld && !wasAttackHeld;
        wasAttackHeld = attackHeld;
        if (pose != null || lockout != 0 || !mayAttach(player) || player.onGround()
                || player.getDeltaMovement().y == 0) return false;

        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 hand = player.position().add(forward.scale(.3 * SCALE)).add(0, 1.34 * SCALE, 0);
        Vec3 span = line.end().subtract(line.start());
        double spanLength = span.length();
        Vec3 tangent = span.scale(1 / spanLength);
        double along = Mth.clamp(hand.subtract(line.start()).dot(tangent), 0, spanLength);
        Vec3 offset = hand.subtract(line.start().add(tangent.scale(along)));
        double lower = freshAttack ? -1.2 : -.7;
        if (offset.horizontalDistance() >= 1.7 * SCALE || offset.y <= lower * SCALE
                || offset.y >= .4 * SCALE) return false;

        direction = tangent;
        length = spanLength;
        distance = along;
        speed = Math.max(0, player.getDeltaMovement().dot(direction) * .5 / STEPS_PER_TICK);
        momentum = direction.scale(speed);
        exitSteps = 0;
        pose = Pose.GRAB;
        return true;
    }

    int sourceSequence() {
        return pose == null ? -1 : pose.sourceSequence;
    }

    Step step(boolean grabAnimationFinished) {
        if (pose == null) {
            if (lockout > 0) lockout--;
            return new Step(Vec3.ZERO, null);
        }
        if (grabAnimationFinished) pose = Pose.SLIDE;
        if (distance < length) {
            double advance = Math.min(speed, length - distance);
            distance += advance;
            momentum = direction.scale(speed);
            // Preserve a faster entry and ease it toward the authored cruise speed.
            speed += Mth.clamp(SPEED_LIMIT - speed, -ACCELERATION, ACCELERATION);
            return new Step(direction.scale(advance), null);
        }

        momentum = momentum.add(0, -EXIT_GRAVITY, 0);
        if (++exitSteps < EXIT_STEPS) return new Step(momentum, null);
        pose = null;
        lockout = REGRAB_STEPS;
        return new Step(momentum, momentum.scale(STEPS_PER_TICK));
    }
}
