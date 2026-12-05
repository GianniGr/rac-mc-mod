package com.github.giannigr.racmc.gameplay.clank.mixin;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpTraversal;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.InteractionHand;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ClankMovePacketMixin implements Rac1ClankConnectionAccess {
    @Shadow public ServerPlayer player;
    @Shadow private Vec3 awaitingPositionFromClient;
    @Shadow private boolean clientIsFloating;
    @Override public boolean racmc$clankAwaitingTeleport(){return awaitingPositionFromClient!=null;}
    @Inject(method="teleport(DDDFFLjava/util/Set;)V",at=@At("HEAD"),require=1)
    private void racmc$clearClankFallOnTeleport(CallbackInfo callback) {
        if (KerwanCableTravel.sendingRelease(player)) return;
        Rac1GoldBoltStage.teleport(player);
        Rac1ClankRuntime.teleport(player);
        SwingshotServer.invalidate(player);
        CrankServer.invalidate(player);
        KerwanCableTravel.teleport(player);
        WallJumpTraversal.invalidate(player);
        Rac1LedgeTraversal.invalidate(player);
    }

    @Inject(method = "handleAnimate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;swing(Lnet/minecraft/world/InteractionHand;)V"),
            cancellable = true)
    private void racmc$observeCableAttack(ServerboundSwingPacket packet, CallbackInfo callback) {
        if (KerwanCableTravel.ownsTravel(player)) callback.cancel();
        else if (packet.getHand() == InteractionHand.MAIN_HAND) KerwanCableTravel.attack(player);
    }

    // Vanilla tests coordinate NaN but clamps infinity. Strengthen only controlled Clank packets.
    @Inject(method="handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V",
            at=@At(value="INVOKE",
                    target="Lnet/minecraft/server/network/ServerGamePacketListenerImpl;containsInvalidValues(DDDFF)Z"),
            cancellable=true,require=1)
    private void racmc$rejectInfiniteClankPosition(ServerboundMovePlayerPacket packet,CallbackInfo callback) {
        if((Rac1GoldBoltStage.blocks(player)||Rac1ClankRuntime.ownsTravel(player)||SwingshotServer.ownsTravel(player)
                ||CrankServer.ownsTravel(player)||KerwanCableTravel.ownsTravel(player)||WallJumpTraversal.ownsTravel(player))
                &&(Double.isInfinite(packet.getX(0))
                ||Double.isInfinite(packet.getY(0))||Double.isInfinite(packet.getZ(0)))) {
            player.connection.disconnect(Component.translatable("multiplayer.disconnect.invalid_player_movement"));
            callback.cancel();
        }
    }

    // 1.21.1: this call follows ensureRunningOnSameThread AND the native invalid-value branch.
    @ModifyVariable(method="handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/server/network/ServerGamePacketListenerImpl;updateAwaitingTeleport()Z"),
            argsOnly=true,ordinal=0,require=1)
    private ServerboundMovePlayerPacket racmc$authoritativeClankPosition(ServerboundMovePlayerPacket packet) {
        var anchor = Rac1GoldBoltStage.movementAnchor(player);
        if (anchor != null) {
            return Rac1GoldBoltStage.pinPosition(packet, anchor, player.getYRot(), player.getXRot());
        }
        return KerwanCableTravel.authoritativePacket(player, CrankServer.authoritativePacket(player,
                SwingshotServer.authoritativePacket(player, Rac1ClankRuntime.authoritativePacket(player, WallJumpTraversal.authoritativePacket(player,packet)))));
    }
    @Inject(method="handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V",
            at=@At("RETURN"),require=1)
    private void racmc$validatedClankDescent(ServerboundMovePlayerPacket packet,CallbackInfo callback) {
        if(!Double.isFinite(packet.getX(0))||!Double.isFinite(packet.getY(0))
                ||!Double.isFinite(packet.getZ(0))||!Float.isFinite(packet.getYRot(0))
                ||!Float.isFinite(packet.getXRot(0)))return;
        if(Rac1ClankRuntime.floatingCredit(player)||SwingshotServer.floatingCredit(player)
                ||KerwanCableTravel.ownsTravel(player)||WallJumpTraversal.ownsTravel(player))clientIsFloating=false;
    }
}
