package com.github.giannigr.racmc.gameplay.gold.mixin;

import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltMiningAccess;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class GoldBoltGameModeMixin implements Rac1GoldBoltMiningAccess {
    @Shadow @Final protected ServerPlayer player;
    @Shadow protected ServerLevel level;
    @Shadow private boolean isDestroyingBlock;
    @Shadow private BlockPos destroyPos;
    @Shadow private boolean hasDelayedDestroy;
    @Shadow private BlockPos delayedDestroyPos;
    @Shadow private int lastSentState;

    @Override
    public void racmc$cancelGoldBoltMining() {
        var destroying = isDestroyingBlock;
        var delayed = hasDelayedDestroy;
        isDestroyingBlock = false;
        hasDelayedDestroy = false;
        lastSentState = -1;
        if (destroying) level.destroyBlockProgress(player.getId(), destroyPos, -1);
        if (delayed) level.destroyBlockProgress(player.getId(), delayedDestroyPos, -1);
    }

    // The packet listener still handles thread dispatch and the native prediction sequence.
    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
    private void racmc$guardMining(BlockPos pos, ServerboundPlayerActionPacket.Action action,
                                   Direction face, int maxBuildHeight, int sequence, CallbackInfo callback) {
        if (!Rac1GoldBoltStage.blocks(player)) return;
        if (player.canInteractWithBlock(pos, 0) && !level.isOutsideBuildHeight(pos) && level.hasChunkAt(pos)) {
            player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
        }
        callback.cancel();
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void racmc$guardDelayedMining(BlockPos pos, CallbackInfoReturnable<Boolean> callback) {
        if (Rac1GoldBoltStage.blocks(player)) callback.setReturnValue(false);
    }

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void racmc$guardItemUse(ServerPlayer actor, Level world, ItemStack stack, InteractionHand hand,
                                    CallbackInfoReturnable<InteractionResult> callback) {
        if (Rac1GoldBoltStage.blocks(actor)) callback.setReturnValue(InteractionResult.PASS);
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void racmc$guardBlockUse(ServerPlayer actor, Level world, ItemStack stack, InteractionHand hand,
                                     BlockHitResult hit, CallbackInfoReturnable<InteractionResult> callback) {
        if (Rac1GoldBoltStage.blocks(actor)) callback.setReturnValue(InteractionResult.PASS);
    }
}
