package com.github.giannigr.racmc.presentation.client.shifty;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.item.RacMcItems;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/** Colors the two layers of the vanilla egg model for Shifty's custom placement item. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class ShiftySpawnEggColors {
    private ShiftySpawnEggColors() {}

    @SubscribeEvent public static void register(RegisterColorHandlersEvent.Item event) {
        event.register((stack, index) -> index == 0 ? 0xFF53435D : 0xFFC7964F,
                RacMcItems.SHIFTY_SALESMAN_PLACEMENT.get());
    }
}
