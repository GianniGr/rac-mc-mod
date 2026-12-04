package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.rilgar.RilgarLiftClient;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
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
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class NovalisCollisionClient {
    private static final Map<Connection, Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared>> READY =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Connection, CompletableFuture<Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared>>> LOADING =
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
        if (offer.identities().isEmpty()) {
            if (offer.stoneTopDigest().isEmpty()) {
                context.reply(new NovalisCollisionNetwork.Confirm(Map.of(), ""));
            } else {
                context.disconnect(Component.literal("Unexpected Waterworks stone collision identity"));
            }
            return;
        }
        var loaded = new CompletableFuture<Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared>>();
        LOADING.put(connection, loaded);
        var worker = Util.backgroundExecutor().submit(() -> {
            try {
                var prepared = NovalisCollisionMedia.loadMatching(RacMcClient.media()::leaseCurrent, offer.identities());
                NovalisCollisionMedia.requireMatchingStoneTop(
                        NovalisCollisionMedia.stoneTopDigest(prepared), offer.stoneTopDigest());
                loaded.complete(prepared);
            } catch (Exception failed) {
                loaded.completeExceptionally(failed);
            }
        });
        loaded.orTimeout(NovalisCollisionMedia.LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS).whenComplete((prepared, failure) -> {
            worker.cancel(true);
            context.enqueueWork(() -> {
                if (!LOADING.remove(connection, loaded) || !connection.isConnected()) return;
                if (failure != null) {
                    context.disconnect(Component.literal("A matching verified local disc is required for original collision"));
                } else {
                    READY.put(connection, prepared);
                    context.reply(new NovalisCollisionNetwork.Confirm(
                            offer.identities(), NovalisCollisionMedia.stoneTopDigest(prepared)));
                }
            });
        });
    }

    public static void attach(ClientLevel level, Connection connection) {
        var prepared = READY.getOrDefault(connection, Map.of()).get(level.dimension());
        if (prepared != null) prepared.attach(level);
        RilgarLiftClient.attach(level, prepared == null ? java.util.List.of() : prepared.rilgarLifts());
    }

    public static boolean matchesAttached(ClientLevel level, Connection connection, NovalisCollisionIdentity identity) {
        var prepared = READY.getOrDefault(connection, Map.of()).get(level.dimension());
        return prepared != null && prepared.identity().equals(identity)
                && LevelTriangleMeshes.get(level).orElse(null) == prepared.mesh();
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
