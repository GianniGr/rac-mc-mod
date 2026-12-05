package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldWeaponDisplayRegistration {
    private Rac1GoldWeaponDisplayRegistration() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> Rac1GoldWeaponVariants.installClientDisplay((holder, hand, stack) ->
                hand == null ? Rac1GoldWeaponClient.isGold(holder, stack)
                        : Rac1GoldWeaponClient.isGold(holder, hand, stack)));
    }
}
