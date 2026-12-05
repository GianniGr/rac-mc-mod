package com.github.giannigr.racmc.gameplay.loot.mixin;

import com.github.giannigr.racmc.gameplay.loot.BlasterAmmoPickup;
import com.github.giannigr.racmc.gameplay.loot.BombGloveAmmoPickup;
import com.github.giannigr.racmc.gameplay.loot.Rac1AmmoPresentationNetwork;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioEvent;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioSignal;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemEntity.class)
abstract class BlasterAmmoPickupMixin {
    @WrapOperation(method = "playerTouch", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean racmc$observeAmmoInsertion(Inventory inventory, ItemStack stack, Operation<Boolean> original) {
        if (!(inventory.player instanceof ServerPlayer collector)) return original.call(inventory, stack);
        var pickup = (ItemEntity) (Object) this;
        if (BombGloveAmmoPickup.matches(stack)) {
            return BombGloveAmmoPickup.observe(inventory, stack, () -> original.call(inventory, stack),
                    added -> racmc$accepted(pickup, collector, Rac1AudioEvent.BOMB_GLOVE_AMMO_PICKUP,
                            Rac1AmmoPresentationNetwork.Art.BOMB_GLOVE));
        }
        return BlasterAmmoPickup.observe(inventory, stack, () -> original.call(inventory, stack),
                added -> racmc$accepted(pickup, collector, Rac1AudioEvent.BLASTER_AMMO_PICKUP,
                        Rac1AmmoPresentationNetwork.Art.BLASTER));
    }

    @Unique
    private static void racmc$accepted(ItemEntity pickup, ServerPlayer collector, Rac1AudioEvent cue,
                                      Rac1AmmoPresentationNetwork.Art art) {
        var drop = (Rac1CrateAmmoDrop) pickup;
        if (drop.racmc$isCrateAmmo()) {
            drop.racmc$syncAmmoRemainder();
            Rac1AmmoPresentationNetwork.accepted(pickup, collector, art);
        }
        Rac1AudioSignal.emitTo(collector, pickup.position(), cue);
    }
}
