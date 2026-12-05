package com.github.giannigr.racmc.gameplay.movers.platform.mixin;

import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftDistrict;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarStandingRide;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.Vec3;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class PlatformMovePlayerMixin implements PlatformMovement {
    @Shadow public ServerPlayer player;
    @Shadow private Vec3 awaitingPositionFromClient;
    @Shadow private int awaitingTeleport;
    @Unique private final PlatformCarryFrames racmc$platformFrames = new PlatformCarryFrames();

    @Override
    public boolean canCarryOnPlatform() {
        return awaitingPositionFromClient == null && racmc$platformFrames.hasCapacity()
                && !racmc$platformFrames.hasRetiredScope(this::racmc$isCurrentCarryScope);
    }

    @Override
    public long recordPlatformStep(Vec3 displacement) {
        return racmc$platformFrames.add(displacement);
    }

    @Override
    public void acknowledgePlatformStep(long sequence) {
        racmc$platformFrames.acknowledge(sequence);
    }

    @Override
    public boolean canCarryOnPlatform(Scope scope) {
        return racmc$isCurrentCarryScope(scope) && canCarryOnPlatform()
                && !racmc$platformFrames.hasVanillaRetirement(scope)
                && RilgarLiftDistrict.permitsScopedCarry(player, scope);
    }

    @Override
    public long recordPlatformStep(Scope scope, Vec3 displacement) {
        if (!canCarryOnPlatform(scope)) throw new IllegalStateException("Scoped carry was not preflighted");
        return racmc$platformFrames.add(scope, displacement);
    }

    @Override
    public boolean acknowledgePlatformStep(Scope scope, long sequence) {
        return racmc$isCurrentCarryScope(scope)
                && ((awaitingPositionFromClient == null && racmc$platformFrames.acknowledge(scope, sequence))
                || racmc$platformFrames.acknowledgeVanillaRetirement(scope, sequence, awaitingTeleport));
    }

    @Override
    public boolean correctPlatformStep(Scope scope, long sequence) {
        if (awaitingPositionFromClient != null || !racmc$isCurrentCarryScope(scope)) return false;
        boolean retiredHead = racmc$platformFrames.isVanillaRetiredHead(scope, sequence, awaitingTeleport);
        if (!retiredHead && !racmc$platformFrames.canCorrect(scope, sequence)) return false;
        long retiredThrough = racmc$platformFrames.lastSequence();
        // A relative XYZ packet can preserve the client/server offset of the missing carry.
        boolean correcting = retiredHead && racmc$platformFrames.retirementHasAbsolutePosition()
                ? RilgarLiftDistrict.resumePlatformCarry(player, scope, sequence, retiredThrough, awaitingTeleport)
                : RilgarLiftDistrict.correctPlatformCarry(player, scope, sequence, retiredThrough);
        if (correcting) racmc$platformFrames.clear(); // The baseline now owns retirement; do not replay it.
        return correcting;
    }

    @Override
    public boolean hasPendingPlatformCarry(Scope scope) {
        return racmc$isCurrentCarryScope(scope) && racmc$platformFrames.hasPending(scope);
    }

    @Override
    public boolean hasPlatformStep(Scope scope, long sequence) {
        return racmc$isCurrentCarryScope(scope) && racmc$platformFrames.contains(scope, sequence);
    }

    @Override
    public boolean hasPendingPlatformCarry() {
        return racmc$platformFrames.hasPending();
    }

    @Override
    public boolean hasPlatformStep(long sequence) {
        return racmc$platformFrames.contains(sequence);
    }

    @Override
    public int platformTeleportId() {
        return awaitingTeleport;
    }

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void racmc$resetPlatformInput(double x, double y, double z, float yaw, float pitch,
                                         Set<RelativeMovement> flags, CallbackInfo callback) {
        racmc$platformFrames.retireForVanillaTeleport(this::racmc$isCurrentCarryScope);
    }

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("RETURN"))
    private void racmc$bindPlatformRetirement(double x, double y, double z, float yaw, float pitch,
                                              Set<RelativeMovement> flags, CallbackInfo callback) {
        boolean absolutePosition = !flags.contains(RelativeMovement.X)
                && !flags.contains(RelativeMovement.Y) && !flags.contains(RelativeMovement.Z);
        racmc$platformFrames.bindVanillaRetirement(awaitingTeleport, absolutePosition);
    }

    @Unique
    private boolean racmc$isCurrentCarryScope(Scope scope) {
        return switch (scope.source()) {
            case LIFT -> RilgarLiftDistrict.hasCurrentCarryScope(player, scope);
            case TAXI -> RilgarStandingRide.hasCurrentScope(player, scope);
            case FLOAT -> false;
        };
    }

    @Unique
    private Vec3 racmc$platformOffset(ServerboundMovePlayerPacket packet) {
        return packet.hasPosition() ? racmc$platformFrames.offset(
                NovalisPlatforms.supportsLevel(player.level()) || RilgarLiftDistrict.carries(player),
                this::racmc$isCurrentCarryScope) : Vec3.ZERO;
    }

    // Ordinal 0 checks the raw packet for invalid values. Only rebase the input to vanilla collision.
    @ModifyExpressionValue(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;getX(D)D"))
    private double racmc$applyPlatformX(double value, ServerboundMovePlayerPacket packet) {
        return value + racmc$platformOffset(packet).x;
    }

    @ModifyExpressionValue(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;getY(D)D"))
    private double racmc$applyPlatformY(double value, ServerboundMovePlayerPacket packet) {
        return value + racmc$platformOffset(packet).y;
    }

    @ModifyExpressionValue(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;getZ(D)D"))
    private double racmc$applyPlatformZ(double value, ServerboundMovePlayerPacket packet) {
        return value + racmc$platformOffset(packet).z;
    }

    @ModifyExpressionValue(method = "handleMovePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;noBlocksAround(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean racmc$recognizePlatformFooting(boolean vanillaEmpty) {
        return vanillaEmpty && !NovalisPlatforms.hasCurrentDeckFooting(player);
    }
}
