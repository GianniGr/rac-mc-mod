package com.github.giannigr.racmc.collision.mixin;

import com.github.giannigr.racmc.collision.MovingTriangleViews;
import com.github.giannigr.racmc.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.novalis.mechanism.NovalisMechanismCollision;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerTriangleMovementMixin {
    @Shadow public ServerPlayer player;
    @Shadow private boolean clientIsFloating;

    // Inside vanilla's valid packet branch, before the coordinate reads and the second move/ground write.
    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;updateAwaitingTeleport()Z"),
            cancellable = true, require = 1)
    private void racmc$ledgeLookOnly(ServerboundMovePlayerPacket packet, CallbackInfo callback) {
        if (!Rac1LedgeTraversal.ownsPacket(player)) return;
        if (!Double.isFinite(packet.getX(0)) || !Double.isFinite(packet.getY(0))
                || !Double.isFinite(packet.getZ(0)) || !Float.isFinite(packet.getYRot(0))
                || !Float.isFinite(packet.getXRot(0))) {
            player.connection.disconnect(Component.translatable("multiplayer.disconnect.invalid_player_movement"));
        } else {
            player.setYRot(Mth.wrapDegrees(packet.getYRot(player.getYRot())));
            player.setXRot(Mth.wrapDegrees(packet.getXRot(player.getXRot())));
            clientIsFloating = false;
        }
        callback.cancel();
    }

    @Inject(method = "handleMovePlayer", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;lastGoodZ:D"), require = 1)
    private void racmc$observeCommittedLedgeApproach(ServerboundMovePlayerPacket packet, CallbackInfo callback,
                                                    @Local Vec3 accepted) {
        if (packet.hasPosition()) Rac1LedgeTraversal.acceptedOrdinary(player, accepted);
    }

    @Shadow
    private void resyncPlayerWithVehicle(Entity vehicle) {
        throw new AssertionError();
    }

    @Inject(method = "isPlayerCollidingWithAnythingNew", at = @At("HEAD"), cancellable = true)
    private void racmc$rejectMeshPathMismatch(LevelReader level, AABB start, double x, double y, double z,
                                               CallbackInfoReturnable<Boolean> callback) {
        if (TriangleMovement.rejectsEndpoint(player, start, new Vec3(x, y, z))) {
            callback.setReturnValue(true);
        }
    }

    @ModifyExpressionValue(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;isOnGround()Z"))
    private boolean racmc$beforeJump(boolean packetGround, @Local(ordinal = 0) double x,
                                     @Local(ordinal = 1) double y, @Local(ordinal = 2) double z) {
        return racmc$groundAt(packetGround, player.getBoundingBox().move(x - player.getX(), y - player.getY(), z - player.getZ()));
    }

    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;onGround()Z"))
    private void racmc$capturePacketTrial(CallbackInfo callback,
            @Local(ordinal = 0) double x, @Local(ordinal = 1) double y, @Local(ordinal = 2) double z,
            @Share("triangleTrial") LocalRef<TriangleMovement.PacketTrial> trial) {
        if (!player.noPhysics) {
            AABB body = player.getBoundingBox();
            Vec3 delta = new Vec3(x - player.getX(), y - player.getY(), z - player.getZ());
            AABB bounds = body.expandTowards(delta).inflate(0, player.maxUpStep(), 0);
            var collision = MovingTriangleViews.movement(player.level(), bounds.inflate(1e-4));
            if (!collision.ready() || collision.mesh() != null && TriangleMovement.near(collision.mesh(), bounds)
                    || !NovalisMechanismCollision.pieces(player.level(), bounds).isEmpty()) {
                trial.set(new TriangleMovement.PacketTrial(player));
            }
        }
    }

    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 2, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"))
    private void racmc$rollbackPacketTrial(CallbackInfo callback,
            @Share("triangleTrial") LocalRef<TriangleMovement.PacketTrial> trial) {
        if (trial.get() != null) {
            trial.get().restore(player);
        }
    }

    @ModifyExpressionValue(method = "handleMovePlayer",
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;isOnGround()Z"))
    private boolean racmc$acceptedGround(boolean packetGround) {
        return racmc$groundAt(packetGround, player.getBoundingBox());
    }

    @Unique
    private boolean racmc$groundAt(boolean packetGround, AABB body) {
        if (player.noPhysics || player.isSleeping()) {
            return packetGround;
        }
        var collision = MovingTriangleViews.movement(player.level(), body.inflate(1e-4));
        if (!collision.ready()) return false;
        TriangleMesh mesh = collision.mesh();
        if (TriangleMovement.supportedByReceiver(player, body)) return true;
        if (mesh == null) return packetGround;
        return TriangleMovement.supported(mesh, body) || TriangleMovement.supportedByVanilla(player, body);
    }

    @Inject(method = "noBlocksAround", at = @At("HEAD"), cancellable = true)
    private void racmc$meshStopsFloating(Entity entity, CallbackInfoReturnable<Boolean> callback) {
        TriangleMesh mesh = MovingTriangleViews.movement(entity.level(), entity.getBoundingBox().inflate(1e-4)).mesh();
        if (mesh != null && TriangleMovement.supported(mesh, entity.getBoundingBox())
                || TriangleMovement.supportedByReceiver(entity, entity.getBoundingBox())) {
            callback.setReturnValue(false);
        }
    }

    @WrapOperation(method = "handleMoveVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private void racmc$captureVehicleTrial(Entity vehicle, MoverType type, Vec3 motion, Operation<Void> original,
            @Share("vehicleTriangleTrial") LocalRef<TriangleMovement.PacketTrial> trial) {
        AABB bounds = vehicle.getBoundingBox().expandTowards(motion).inflate(0, vehicle.maxUpStep(), 0);
        var collision = MovingTriangleViews.movement(vehicle.level(), bounds.inflate(1e-4));
        if (!vehicle.noPhysics && (!collision.ready()
                || collision.mesh() != null && TriangleMovement.near(collision.mesh(), bounds)
                || !NovalisMechanismCollision.pieces(vehicle.level(), bounds).isEmpty())) {
            trial.set(new TriangleMovement.PacketTrial(vehicle));
        }
        original.call(vehicle, type, motion);
    }

    @Inject(method = "handleMoveVehicle", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/Entity;absMoveTo(DDDFF)V"), cancellable = true)
    private void racmc$rejectVehicleMeshPathMismatch(CallbackInfo callback, @Local Entity vehicle,
            @Local(ordinal = 0) double oldX, @Local(ordinal = 1) double oldY, @Local(ordinal = 2) double oldZ,
            @Local(ordinal = 3) double x, @Local(ordinal = 4) double y, @Local(ordinal = 5) double z,
            @Local(ordinal = 0) float yaw, @Local(ordinal = 1) float pitch,
            @Share("vehicleTriangleTrial") LocalRef<TriangleMovement.PacketTrial> trial) {
        AABB start = vehicle.getBoundingBox().move(oldX - vehicle.getX(), oldY - vehicle.getY(), oldZ - vehicle.getZ());
        if (TriangleMovement.rejectsEndpoint(vehicle, start, new Vec3(x, y, z))) {
            vehicle.absMoveTo(oldX, oldY, oldZ, yaw, pitch);
            if (trial.get() != null) {
                trial.get().restore(vehicle);
            }
            resyncPlayerWithVehicle(vehicle);
            player.connection.send(new ClientboundMoveVehiclePacket(vehicle));
            callback.cancel();
        }
    }
}
