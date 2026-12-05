package com.github.giannigr.racmc.presentation.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.cache.Rac1CacheContent;
import com.github.giannigr.racmc.presentation.client.render.Rac1VendorDrawing;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Release vendor CPU/GPU resources on cache loss/change even when no vendor is visible. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1VendorClient {
    private static Rac1CacheContent source;

    private Rac1VendorClient() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Rac1CacheContent current = RacMcClient.assets().content().orElse(null);
        if (source != current) {
            Rac1VendorDrawing.clear();
            source = current;
        }
    }
}
