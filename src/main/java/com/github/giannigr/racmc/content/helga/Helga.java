package com.github.giannigr.racmc.content.helga;

import com.github.giannigr.racmc.content.item.RacMcItems;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;

/** Persistent, stationary seller; looking at a buyer is transient. */
public final class Helga extends Entity {
    private static final EntityDataAccessor<Float> LOOK_YAW =
            SynchedEntityData.defineId(Helga.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> LOOK_PITCH =
            SynchedEntityData.defineId(Helga.class, EntityDataSerializers.FLOAT);
    private ServerPlayer viewer;
    private float oldLookYaw, lookYaw, oldLookPitch, lookPitch;

    public Helga(EntityType<? extends Helga> type, Level level) {
        super(type, level);
        blocksBuilding = true;
        setNoGravity(true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(LOOK_YAW, 0f);
        builder.define(LOOK_PITCH, 0f);
    }

    void watch(ServerPlayer player) {
        viewer = player;
        if (viewer == null) {
            entityData.set(LOOK_YAW, 0f);
            entityData.set(LOOK_PITCH, 0f);
        }
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            oldLookYaw = lookYaw;
            oldLookPitch = lookPitch;
            lookYaw = Mth.approach(lookYaw, entityData.get(LOOK_YAW), 12f);
            lookPitch = Mth.approach(lookPitch, entityData.get(LOOK_PITCH), 8f);
        } else {
            setDeltaMovement(Vec3.ZERO);
            if (viewer != null) turnToward(viewer);
        }
    }

    private void turnToward(ServerPlayer player) {
        var offset = player.getEyePosition().subtract(getEyePosition());
        double distance = offset.horizontalDistance();
        float targetYaw = distance > 0 ? (float) Math.toDegrees(Math.atan2(-offset.x, offset.z)) : getYRot();
        setYRot(Mth.wrapDegrees(Mth.approachDegrees(getYRot(), targetYaw, 18f)));
        entityData.set(LOOK_YAW, Mth.clamp(Mth.wrapDegrees(targetYaw - getYRot()), -90f, 90f));
        float pitch = (float) Math.toDegrees(Math.atan2(-offset.y, distance));
        entityData.set(LOOK_PITCH, Mth.clamp(pitch, -30f, 30f));
    }

    public float visualLookYaw(float partialTick) {
        return level().isClientSide ? Mth.lerp(partialTick, oldLookYaw, lookYaw) : entityData.get(LOOK_YAW);
    }

    public float visualLookPitch(float partialTick) {
        return level().isClientSide ? Mth.lerp(partialTick, oldLookPitch, lookPitch) : entityData.get(LOOK_PITCH);
    }

    public static boolean permitsSale(GameType mode) {
        return mode == GameType.SURVIVAL || mode == GameType.CREATIVE;
    }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator()) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        return player instanceof ServerPlayer buyer && HelgaSaleServer.get(buyer.server).open(buyer, this)
                ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }

    @Override public boolean isPickable() { return isAlive(); }
    @Override public boolean canBeCollidedWith() { return isAlive(); }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean isIgnoringBlockTriggers() { return true; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public boolean startRiding(Entity vehicle, boolean force) { return false; }
    @Override public ItemStack getPickResult() { return new ItemStack(RacMcItems.HELGA_SPAWN_EGG.get()); }

    @Override public boolean skipAttackInteraction(Entity attacker) {
        if (attacker instanceof ServerPlayer player && player.isCreative() && player.serverLevel() == level()
                && player.canInteractWithEntity(this, 0) && player.hasLineOfSight(this)
                && player.serverLevel().mayInteract(player, blockPosition())) {
            discard();
            return true;
        }
        return super.skipAttackInteraction(attacker);
    }

    // Vanilla saves position and body rotation. No conversation or stock state is persisted.
    @Override protected void readAdditionalSaveData(CompoundTag tag) { setNoGravity(true); }
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
