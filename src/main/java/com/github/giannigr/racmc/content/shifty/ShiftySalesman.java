package com.github.giannigr.racmc.content.shifty;

import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

/** Persistent, stationary world actor. A sale changes the buyer's account, never the actor. */
public final class ShiftySalesman extends Entity {
    private static final EntityDataAccessor<Boolean> CONVERSING =
            SynchedEntityData.defineId(ShiftySalesman.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> LOOK_YAW =
            SynchedEntityData.defineId(ShiftySalesman.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> LOOK_PITCH =
            SynchedEntityData.defineId(ShiftySalesman.class, EntityDataSerializers.FLOAT);
    private static final float LOOK_STEP = 12.0F;

    @Nullable private ServerPlayer conversationTarget;
    private float oldLookYaw, lookYaw, oldLookPitch, lookPitch;

    public ShiftySalesman(EntityType<? extends ShiftySalesman> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(CONVERSING, false);
        builder.define(LOOK_YAW, 0.0F);
        builder.define(LOOK_PITCH, 0.0F);
    }

    public boolean isConversing() { return entityData.get(CONVERSING); }

    /** Degrees clockwise from the actor's body yaw, interpolated on the client. */
    public float visualLookYaw(float partialTick) {
        return level().isClientSide ? Mth.wrapDegrees(Mth.rotLerp(partialTick, oldLookYaw, lookYaw)) : entityData.get(LOOK_YAW);
    }

    /** Degrees down from horizontal, interpolated on the client. */
    public float visualLookPitch(float partialTick) {
        return level().isClientSide ? Mth.lerp(partialTick, oldLookPitch, lookPitch) : entityData.get(LOOK_PITCH);
    }

    void setConversationTarget(@Nullable ServerPlayer target) {
        conversationTarget = target;
        entityData.set(CONVERSING, target != null);
        updateLookTarget();
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            oldLookYaw = lookYaw;
            oldLookPitch = lookPitch;
            lookYaw = Mth.wrapDegrees(Mth.approachDegrees(lookYaw, entityData.get(LOOK_YAW), LOOK_STEP));
            lookPitch = Mth.approach(lookPitch, entityData.get(LOOK_PITCH), LOOK_STEP);
        } else if (conversationTarget != null) {
            updateLookTarget();
        }
    }

    private void updateLookTarget() {
        if (conversationTarget == null) {
            entityData.set(LOOK_YAW, 0.0F);
            entityData.set(LOOK_PITCH, 0.0F);
            return;
        }
        var delta = conversationTarget.getEyePosition().subtract(getEyePosition());
        double horizontal = delta.horizontalDistance();
        float yaw = horizontal > 0.0 ? Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)) - getYRot()) : 0.0F;
        float pitch = (float) Math.toDegrees(Math.atan2(-delta.y, horizontal));
        entityData.set(LOOK_YAW, yaw);
        entityData.set(LOOK_PITCH, pitch);
    }

    public static boolean permitsSale(GameType mode) {
        return mode == GameType.SURVIVAL || mode == GameType.CREATIVE;
    }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator()) {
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
