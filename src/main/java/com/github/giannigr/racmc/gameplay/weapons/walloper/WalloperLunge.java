package com.github.giannigr.racmc.gameplay.weapons.walloper;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Brief native player impulse along the admitted punch heading. */
final class WalloperLunge {
    private static final double MAX_STEP = .125;
    private final Vec3 heading;
    private Vec3 written = Vec3.ZERO;
    private Vec3 owned = Vec3.ZERO;
    private float drag;
    private int sampled = -1;

    WalloperLunge(Vec3 aim) {
        var planar = new Vec3(aim.x, 0, aim.z);
        heading = planar.lengthSqr() > .04 ? planar.normalize() : Vec3.ZERO;
    }

    void sample(ServerPlayer player, int contactAge) {
        if (sampled == contactAge || heading == Vec3.ZERO) return;
        sampled = contactAge;
        // Map the retail speed peak (18 units/s) into 20 Hz. A short
        // return phase hands full movement back inside the existing hit window.
        double speed = switch (contactAge) {
            case 0 -> .55;
            case 1 -> .90;
            case 2 -> .28;
            default -> 0;
        };
        var motion = player.getDeltaMovement();
        var horizontal = new Vec3(motion.x, 0, motion.z);
        var base = base(horizontal);
        owned = Vec3.ZERO;
        if (speed > 0 && player.onGround() && !player.isInWaterOrBubble() && !player.isInLava()) {
            double boost = Math.max(0, speed - Math.max(0, base.dot(heading)));
            double advance = supportedBoost(player, base, boost);
            owned = heading.scale(advance);
            if (advance > 0) {
                var ground = player.getBlockPosBelowThatAffectsMyMovement();
                drag = player.level().getBlockState(ground).getFriction(player.level(), ground, player) * .91f;
            }
        }
        write(player, horizontal, base.add(owned), motion.y);
    }

    void stop(ServerPlayer player) {
        if (owned.lengthSqr() == 0) return;
        var motion = player.getDeltaMovement();
        var horizontal = new Vec3(motion.x, 0, motion.z);
        var base = base(horizontal);
        owned = Vec3.ZERO;
        write(player, horizontal, base, motion.y);
    }

    private Vec3 base(Vec3 motion) {
        // ServerPlayer's ordinary travel can apply one tick of ground drag
        // before the next sample. Leave any different/external change alone.
        if (motion.distanceToSqr(written) <= 1e-10) return motion.subtract(owned);
        if (motion.distanceToSqr(written.scale(drag)) <= 1e-10) return motion.subtract(owned.scale(drag));
        return motion;
    }

    private void write(ServerPlayer player, Vec3 previous, Vec3 next, double vertical) {
        written = next;
        if (previous.distanceToSqr(next) <= 1e-10) return;
        player.setDeltaMovement(next.x, vertical, next.z);
        player.hurtMarked = true; // standard native velocity sync to the owner and observers
    }

    private double supportedBoost(ServerPlayer player, Vec3 base, double boost) {
        if (boost <= 1e-5 || base.horizontalDistanceSqr() > 1 || !WalloperContacts.canLunge(player, base)) return 0;
        // Stop adding speed at the first wall, unloaded boundary, or unsupported
        // step. Retest the full combined path, including any native strafe.
        int steps = (int) Math.ceil(boost / MAX_STEP);
        for (int step = 1; step <= steps; step++) {
            if (!supported(player, base.add(heading.scale(boost * step / steps)))) {
                return boost * (step - 1) / steps;
            }
        }
        return boost;
    }

    private static boolean supported(ServerPlayer player, Vec3 motion) {
        var level = player.serverLevel();
        var body = player.getBoundingBox();
        var route = body.expandTowards(motion).deflate(1e-5);
        var min = BlockPos.containing(route.minX, route.minY - .55, route.minZ);
        var max = BlockPos.containing(route.maxX, route.maxY, route.maxZ);
        if (!level.hasChunksAt(min, max) || !level.getWorldBorder().isWithinBounds(min)
                || !level.getWorldBorder().isWithinBounds(max)
                || !level.noCollision(player, route)) return false;
        int steps = Math.max(1, (int) Math.ceil(motion.horizontalDistance() / MAX_STEP));
        for (int step = 1; step <= steps; step++) {
            var feet = body.move(motion.scale((double) step / steps));
            var support = new AABB(feet.minX, feet.minY - .55, feet.minZ,
                    feet.maxX, feet.minY, feet.maxZ).deflate(1e-5);
            if (!level.getBlockCollisions(player, support).iterator().hasNext()) return false;
        }
        return true;
    }
}
