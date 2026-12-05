package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlayer.class)
abstract class ServerPlayerTriangleMovementMixin {
    @ModifyExpressionValue(method = "doCheckFallDamage", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState racmc$meshFallState(BlockState vanilla) {
        return TriangleMovement.groundState((ServerPlayer) (Object) this, vanilla);
    }
}
