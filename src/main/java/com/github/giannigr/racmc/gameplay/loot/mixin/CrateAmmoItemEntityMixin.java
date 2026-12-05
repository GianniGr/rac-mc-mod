package com.github.giannigr.racmc.gameplay.loot.mixin;

import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.github.giannigr.racmc.gameplay.loot.Rac1AmmoPresentationNetwork;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class CrateAmmoItemEntityMixin extends Entity implements Rac1CrateAmmoDrop {
    @Unique
    private static final String RACMC_CRATE_AMMO_TAG = "racmc:crate_ammo";
    @Unique
    private boolean racmc$crateAmmo;

    @Shadow @Final private static EntityDataAccessor<ItemStack> DATA_ITEM;
    @Shadow public abstract ItemStack getItem();

    protected CrateAmmoItemEntityMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public boolean racmc$isCrateAmmo() {
        return racmc$crateAmmo;
    }

    @Override
    public void racmc$setCrateAmmo(boolean value) {
        racmc$crateAmmo = value;
    }

    @Override
    public void sendPairingData(ServerPlayer observer, Consumer<CustomPacketPayload> bundle) {
        super.sendPairingData(observer, bundle);
        if (racmc$crateAmmo) Rac1AmmoPresentationNetwork.pair(observer, getId(), bundle);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void racmc$saveCrateAmmo(CompoundTag tag, CallbackInfo ci) {
        if (racmc$isCrateAmmo()) tag.putBoolean(RACMC_CRATE_AMMO_TAG, true);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void racmc$loadCrateAmmo(CompoundTag tag, CallbackInfo ci) {
        racmc$setCrateAmmo(tag.getBoolean(RACMC_CRATE_AMMO_TAG));
    }

    @ModifyReturnValue(method = "getDefaultGravity", at = @At("RETURN"))
    private double racmc$crateAmmoGravity(double vanilla) {
        return racmc$isCrateAmmo() ? GRAVITY_PER_TICK : vanilla;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/ItemEntity;applyGravity()V"))
    private void racmc$selectDryFlight(ItemEntity item, Operation<Void> original,
                                      @Share("dryFlight") LocalBooleanRef dryFlight) {
        dryFlight.set(racmc$isCrateAmmo() && !item.isNoGravity());
        original.call(item);
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/item/ItemEntity;onGround()Z"))
    private boolean racmc$recheckSupport(boolean onGround, @Share("dryFlight") LocalBooleanRef dryFlight) {
        // The native resting throttle skips movement on three of four ticks. Check support every
        // tick here so gravity never accumulates at rest and removing the support works immediately.
        return onGround && !dryFlight.get();
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/ItemEntity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private void racmc$moveCrateAmmo(ItemEntity item, MoverType type, Vec3 velocity, Operation<Void> original,
                                    @Share("dryFlight") LocalBooleanRef dryFlight) {
        boolean wasGrounded = item.onGround();
        // Vanilla applied a full step of gravity to velocity. Use the midpoint velocity
        // for movement, keeping native block shapes and collision resolution.
        Vec3 step = dryFlight.get() ? velocity.add(0, GRAVITY_PER_TICK * 0.5, 0) : velocity;
        original.call(item, type, step);
        if (dryFlight.get() && !item.level().isClientSide && (!wasGrounded || !item.onGround())) {
            // ItemEntity's ordinary 20-tick tracker interval would miss most of the arc.
            item.hasImpulse = true;
        }
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/item/ItemEntity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"))
    private void racmc$stopOnFirstSupport(ItemEntity item, Vec3 damped, Operation<Void> original,
                                         @Share("dryFlight") LocalBooleanRef dryFlight) {
        Vec3 velocity = damped;
        if (dryFlight.get()) {
            // Keep any collision response to walls, but drop the ordinary drag, slide and bounce.
            velocity = item.onGround() ? Vec3.ZERO : item.getDeltaMovement();
        }
        original.call(item, velocity);
    }

    @Override
    public void racmc$syncAmmoRemainder() {
        if (!getItem().isEmpty()) {
            // Inventory.add mutates the tracked stack in place and may return false after a
            // partial insertion, so the positive-gain hook must dirty the native tracker data.
            getEntityData().set(DATA_ITEM, getItem(), true);
        }
    }
}
