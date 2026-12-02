package com.github.giannigr.racmc.shifty;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Persistent, stationary world actor. A sale changes the buyer's account, never the actor. */
public final class ShiftySalesman extends Entity {
    private static final EntityDataAccessor<Boolean> CONVERSING =
            SynchedEntityData.defineId(ShiftySalesman.class, EntityDataSerializers.BOOLEAN);

    public ShiftySalesman(EntityType<? extends ShiftySalesman> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(CONVERSING, false);
    }

    public boolean isConversing() { return entityData.get(CONVERSING); }
    void setConversing(boolean conversing) { entityData.set(CONVERSING, conversing); }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator() || player.isCreative()) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer buyer && ShiftySaleServer.get(buyer.server).open(buyer, this)) {
            return InteractionResult.CONSUME;
        }
        return InteractionResult.FAIL;
    }

    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }

    @Override public boolean skipAttackInteraction(Entity attacker) {
        if (attacker instanceof ServerPlayer player && player.isCreative()
                && player.canInteractWithEntity(this, 0) && player.serverLevel().mayInteract(player, blockPosition())) {
            discard();
            return true;
        }
        return super.skipAttackInteraction(attacker);
    }

    // Vanilla already saves the actor's type, UUID, position and rotation. Conversation state is ephemeral.
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
