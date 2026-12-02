package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionMedia;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionNetwork;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.Util;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class NovalisCollisionClient {
    private static final Map<Connection, NovalisCollisionMedia.Prepared> READY =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Connection, CompletableFuture<NovalisCollisionMedia.Prepared>> LOADING =
            new WeakHashMap<>(); // accessed on the client thread

    private NovalisCollisionClient() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        NovalisCollisionNetwork.setClientHandler(NovalisCollisionClient::offer);
    }

    private static void offer(NovalisCollisionNetwork.Offer offer, IPayloadContext context) {
        var connection = context.connection();
        cancel(connection);
        READY.remove(connection);
        if (!offer.identity().original()) {
            context.reply(new NovalisCollisionNetwork.Confirm(offer.identity()));
            return;
        }
        var loaded = new CompletableFuture<NovalisCollisionMedia.Prepared>();
        LOADING.put(connection, loaded);
        var worker = Util.backgroundExecutor().submit(() -> {
            try {
                loaded.complete(NovalisCollisionMedia.load(RacMcClient.media()::leaseCurrent));
            } catch (Exception failed) {
                loaded.completeExceptionally(failed);
            }
        });
        loaded.orTimeout(NovalisCollisionMedia.LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS).whenComplete((prepared, failure) -> {
            worker.cancel(true);
            context.enqueueWork(() -> {
                if (!LOADING.remove(connection, loaded) || !connection.isConnected()) return;
                if (failure != null || !offer.identity().equals(prepared.identity())) {
                    context.disconnect(Component.literal("A matching verified local disc is required for original Novalis collision"));
                } else {
                    READY.put(connection, prepared);
                    context.reply(new NovalisCollisionNetwork.Confirm(prepared.identity()));
                }
            });
        });
    }

    public static void attach(ClientLevel level, Connection connection) {
        if (!level.dimension().equals(NovalisLevel.LEVEL)) return;
        var prepared = READY.get(connection);
        if (prepared != null) LevelTriangleMeshes.register(level, prepared.mesh());
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        cancel(event.getConnection());
        READY.remove(event.getConnection());
    }

    private static void cancel(Connection connection) {
        var loading = LOADING.remove(connection);
        if (loading != null) loading.cancel(true);
    }
}
