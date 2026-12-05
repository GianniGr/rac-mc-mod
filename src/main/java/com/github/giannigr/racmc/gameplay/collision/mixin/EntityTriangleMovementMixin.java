package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarStandingRide;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(Entity.class)
abstract class EntityTriangleMovementMixin {
    @Shadow
    private static List<VoxelShape> collectColliders(Entity entity, Level level, List<VoxelShape> entities, AABB bounds) {
        throw new AssertionError();
    }

    @Shadow
    private static float[] collectCandidateStepUpHeights(AABB box, List<VoxelShape> shapes, float maxStep, float motionY) {
        throw new AssertionError();
    }

    @WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 racmc$composeTrianglePath(Entity entity, Vec3 request, Operation<Vec3> original,
                                          @Local(argsOnly = true) MoverType mover) {
        Level level = entity.level();
        if (request.equals(Vec3.ZERO)) {
            return original.call(entity, request);
        }

        AABB start = entity.getBoundingBox();
        float maxStep = entity.maxUpStep();
        AABB bounds = start.expandTowards(request).inflate(0, maxStep, 0);
        var collision = MovingTriangleViews.movement(level, bounds.inflate(1e-4), start);
        if (!collision.ready()) return Vec3.ZERO;
        TriangleMesh mesh = collision.mesh();
        if (mesh == null && !NovalisMechanismCollision.active(level)) return original.call(entity, request);
        var receivers = NovalisMechanismCollision.pieces(level, bounds);
        var moving = WaterworksStones.nativeTops(level, bounds);
        if (!TriangleMovement.hasVolume(start)
                || receivers.isEmpty() && moving.isEmpty() && (mesh == null || !TriangleMovement.near(mesh, bounds))) {
            return original.call(entity, request);
        }
        if (mesh != null && mesh.overlaps(start)) {
            return Vec3.ZERO;
        }

        List<VoxelShape> shapes = collectColliders(entity, level, level.getEntityCollisions(entity, bounds), bounds);
        Vec3 movement = racmc$resolve(entity, mesh, receivers, moving, start, request, shapes, maxStep);
        if (mover == MoverType.PLAYER && request.y > 0 && request.horizontalDistanceSqr() > 0
                && !TriangleMovement.reaches(movement, request)) {
            // A packet carries the endpoint, not the original gravity input. An uphill
            // prediction can raise after leaving overhead that blocks a Y-first replay.
            Vec3 groundMove = racmc$resolve(entity, mesh, receivers, moving, start,
                    new Vec3(request.x, 0, request.z), shapes, maxStep);
            if (TriangleMovement.reaches(groundMove, request)) {
                return RilgarStandingRide.keepOnDeck(entity, groundMove);
            }
        }
        return RilgarStandingRide.keepOnDeck(entity, movement);
    }

    @Unique
    private static Vec3 racmc$resolve(Entity entity, TriangleMesh mesh, List<MechanismBox> receivers,
                                     List<TriangleMesh.Placed> moving, AABB start, Vec3 request,
                                     List<VoxelShape> shapes, float maxStep) {
        TriangleMovement.Path base = TriangleMovement.resolve(mesh, receivers, moving,
                start, request, shapes, entity.onGround(), maxStep);
        Vec3 movement = base.displacement();
        boolean landed = request.y < 0 && base.initialY() != request.y;
        // Retain vanilla's sorted voxel step candidates. Each candidate starts after the
        // *initial* fall segment, never at the net Y of a mesh-redirected horizontal path.
        if (maxStep > 0 && (landed || entity.onGround())
                && (request.x != movement.x || request.z != movement.z)) {
            double fall = landed ? base.initialY() : 0;
            AABB stepStart = start.move(0, fall, 0);
            AABB stepBounds = stepStart.expandTowards(request.x, maxStep, request.z);
            if (!landed) {
                stepBounds = stepBounds.expandTowards(0, -1e-5F, 0);
            }
            Level level = entity.level();
            List<VoxelShape> stepShapes = collectColliders(entity, level, level.getEntityCollisions(entity, stepBounds), stepBounds);
            for (float height : collectCandidateStepUpHeights(stepStart, stepShapes, maxStep, (float) base.initialY())) {
                Vec3 attempt = TriangleMovement.resolve(mesh, receivers, moving, stepStart,
                        new Vec3(request.x, height, request.z), stepShapes, false, 0).displacement();
                if (attempt.horizontalDistanceSqr() > movement.horizontalDistanceSqr()) {
                    movement = attempt.add(0, fall, 0);
                    break;
                }
            }
        }
        return movement;
    }

    // The packet path must distinguish tiny allowed translations from collisions; apply
    // the same already-swept motion on the predicting side and on the server.
    @ModifyConstant(method = "move", constant = @Constant(doubleValue = 1e-7, ordinal = 1))
    private double racmc$minMovement(double vanilla, @Local(argsOnly = true) Vec3 request) {
        Entity entity = (Entity) (Object) this;
        return LevelTriangleMeshes.get(entity.level()).isPresent()
                || TriangleMovement.hasMovingReceivers(entity.level(), entity.getBoundingBox().expandTowards(request))
                ? 0 : vanilla;
    }

    @WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;setOnGroundWithMovement(ZLnet/minecraft/world/phys/Vec3;)V"))
    private void racmc$meshGround(Entity entity, boolean ground, Vec3 movement, Operation<Void> original,
                                  @Local(argsOnly = true) Vec3 request) {
        if (request.y <= 0) {
            AABB box = entity.getBoundingBox();
            var collision = MovingTriangleViews.movement(entity.level(), box.minmax(box.move(movement.reverse())).inflate(1e-4));
            TriangleMesh mesh = collision.mesh();
            if (!collision.ready()) ground = false;
            if (TriangleMovement.supportedByReceiver(entity, box) || mesh != null && TriangleMovement.supported(mesh, box)) {
                ground = true;
            } else if (mesh != null && ground && TriangleMovement.near(mesh, box.minmax(box.move(movement.reverse())))) {
                ground = TriangleMovement.supportedByVanilla(entity, box);
            }
            if (mesh != null || ground) {
                entity.verticalCollisionBelow = ground;
            }
        }
        original.call(entity, ground, movement);
    }

    @ModifyExpressionValue(method = "move", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState racmc$meshLandingState(BlockState vanilla) {
        return TriangleMovement.groundState((Entity) (Object) this, vanilla);
    }

    @ModifyExpressionValue(method = "getBlockSpeedFactor", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/level/block/Block;getSpeedFactor()F"))
    private float racmc$meshFloorSpeed(float vanilla) {
        return TriangleMovement.usesMeshGround((Entity) (Object) this) ? 1 : vanilla;
    }

    @ModifyExpressionValue(method = "getBlockJumpFactor", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/level/block/Block;getJumpFactor()F"))
    private float racmc$meshFloorJump(float vanilla) {
        return TriangleMovement.usesMeshGround((Entity) (Object) this) ? 1 : vanilla;
    }
}
