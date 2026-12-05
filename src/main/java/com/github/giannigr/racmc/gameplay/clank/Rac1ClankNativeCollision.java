package com.github.giannigr.racmc.gameplay.clank;

import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Observes vanilla and admitted terrain against the same player hitbox used by movement. */
public final class Rac1ClankNativeCollision {
    private static final double GROUND_EPSILON = 1e-5;

    private Rac1ClankNativeCollision() {}
    public static boolean compatible(Player player) {
        return player.isAlive()&&!player.isRemoved()&&!player.isSpectator()&&!player.isPassenger()
                &&!player.isInWater()&&!player.isInLava()&&!player.isSwimming()
                &&!player.level().containsAnyLiquid(player.getBoundingBox().deflate(1e-4))
                &&!player.isInFluidType()&&!player.isFallFlying()&&!player.getAbilities().flying
                &&!player.onClimbable()&&!player.isSleeping()&&!player.isAutoSpinAttack()
                &&!player.hasEffect(MobEffects.LEVITATION);
    }
    public static Rac1ClankMotion.Observation observe(Player player,Rac1ClankMotion.Vector initialVelocity) {
        var level = player.level();
        var box = player.getBoundingBox();
        Vec3 downward = new Vec3(0, -32, 0);
        var entities = level.getEntityCollisions(player, box.expandTowards(downward));
        double ground = -Entity.collideBoundingBox(player, downward, box, level, entities).y;
        var floor = MovingTriangleViews.movement(level, box.expandTowards(0, -ground, 0).inflate(GROUND_EPSILON), box);
        if (floor.mesh() != null) {
            ground = TriangleMovement.floorDistance(floor.mesh(), box, ground, GROUND_EPSILON);
        }
        // The entity move can ground on an accepted receiver outside the composed mesh.
        // Its exact sole contact must also keep an ordinary Jump out of glide admission.
        if (floor.ready() && ground >= GROUND_EPSILON && TriangleMovement.supportedByReceiver(player, box)) {
            ground = 0;
        }

        double yaw = Math.toRadians(player.getYRot());
        Vec3 ahead = new Vec3(-Math.sin(yaw) * 2.5, 0, Math.cos(yaw) * 2.5);
        var forwardArea = box.expandTowards(ahead);
        var forward = MovingTriangleViews.movement(level, forwardArea.inflate(GROUND_EPSILON), box);
        boolean blocked = !forward.ready() || !level.noCollision(player, forwardArea.deflate(1e-6))
                || (forward.mesh() != null && TriangleMovement.blocksSweep(forward.mesh(), box, ahead));
        // An unavailable deck is not evidence that the player is airborne and can start a glide.
        return new Rac1ClankMotion.Observation(ground < GROUND_EPSILON, Math.max(0, ground), blocked,
                floor.ready() && compatible(player), player.hurtTime > 0, 2, initialVelocity);
    }
    public static Vec3 minecraftDelta(Rac1ClankMotion.Vector velocity) {
        return new Vec3(velocity.x()*3,velocity.y()*3,velocity.z()*3);
    }
    public static Rac1ClankMotion.Vector sourceVelocity(Vec3 mcDelta) {
        double length=mcDelta.length();
        Vec3 bounded=length>1.29?mcDelta.scale(1.29/length):mcDelta;
        return new Rac1ClankMotion.Vector(bounded.x/3,bounded.y/3,bounded.z/3);
    }
}
