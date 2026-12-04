package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.client.rilgar.RilgarButtonClient;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.rilgar.RilgarLiftClient;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.collision.NovalisCaveWall;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionMedia;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionNetwork;
import com.github.giannigr.racmc.novalis.mechanism.NovalisChairmanBridge;
import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorProfile;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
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
    private static final Map<Connection, NovalisCollisionNetwork.WallState> WALL = new WeakHashMap<>();
    private static final Map<Connection, NovalisCollisionNetwork.BridgeState> BRIDGE = new WeakHashMap<>();

    private NovalisCollisionClient() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        NovalisCollisionNetwork.setClientHandler(NovalisCollisionClient::offer);
        NovalisCollisionNetwork.setWallHandler(NovalisCollisionClient::wallOpened);
        NovalisCollisionNetwork.setBridgeHandler(NovalisCollisionClient::bridgeState);
    }

    private static void offer(NovalisCollisionNetwork.Offer offer, IPayloadContext context) {
        var connection = context.connection();
        cancel(connection);
        READY.remove(connection);
        var wall = WALL.remove(connection);
        var bridge = BRIDGE.remove(connection);
        var exterior = offer.identities().get(NovalisLevel.LEVEL);
        if (NovalisCaveWall.supports(exterior) && (wall == null || !wall.identity().equals(exterior))) {
            context.disconnect(Component.literal("Missing or mismatched Novalis cave wall state"));
            return;
        }
        if (NovalisExteriorProfile.hasChairmanBridge(exterior) && (bridge == null || !bridge.identity().equals(exterior))) {
            context.disconnect(Component.literal("Missing or mismatched Novalis Chairman bridge state"));
            return;
        }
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
                    if (wall != null && wall.identity().equals(exterior)) WALL.put(connection, wall);
                    if (bridge != null && bridge.identity().equals(exterior)) BRIDGE.put(connection, bridge);
                    context.reply(new NovalisCollisionNetwork.Confirm(
                            offer.identities(), NovalisCollisionMedia.stoneTopDigest(prepared)));
                }
            });
        });
    }

    public static void attach(ClientLevel level, Connection connection) {
        var prepared = READY.getOrDefault(connection, Map.of()).get(level.dimension());
        var wall = WALL.get(connection);
        var bridge = BRIDGE.get(connection);
        if (prepared != null) prepared.attach(level,
                wall != null && wall.opened() && wall.identity().equals(prepared.identity()),
                bridge != null && bridge.identity().equals(prepared.identity()) ? bridge.loweredTicks() : 0);
        RilgarLiftClient.attach(level, prepared == null ? java.util.List.of() : prepared.rilgarLifts());
        RilgarButtonClient.attach(level, prepared == null ? java.util.Optional.empty() : prepared.rilgarButtons());
    }

    public static boolean matchesAttached(ClientLevel level, Connection connection, NovalisCollisionIdentity identity) {
        var prepared = READY.getOrDefault(connection, Map.of()).get(level.dimension());
        return prepared != null && prepared.identity().equals(identity)
                && LevelTriangleMeshes.baked(level) == prepared.mesh();
    }

    private static void wallOpened(NovalisCollisionNetwork.WallState packet, IPayloadContext context) {
        var connection = context.connection();
        if (context.protocol() == ConnectionProtocol.CONFIGURATION) {
            WALL.put(connection, packet);
            return;
        }
        var prepared = READY.getOrDefault(connection, Map.of()).get(NovalisLevel.LEVEL);
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (!packet.opened() || prepared == null || !prepared.identity().equals(packet.identity())
                || listener == null || listener.getConnection() != connection) return;
        WALL.put(connection, packet);
        NovalisCaveWall.openClient(client.level, packet.identity());
    }

    private static void bridgeState(NovalisCollisionNetwork.BridgeState packet, IPayloadContext context) {
        var connection = context.connection();
        if (context.protocol() == ConnectionProtocol.CONFIGURATION) {
            BRIDGE.put(connection, packet);
            return;
        }
        var prepared = READY.getOrDefault(connection, Map.of()).get(NovalisLevel.LEVEL);
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        var previous = BRIDGE.get(connection);
        if (prepared == null || !prepared.identity().equals(packet.identity()) || listener == null
                || listener.getConnection() != connection || previous == null
                || packet.loweredTicks() <= previous.loweredTicks()) return;
        BRIDGE.put(connection, packet);
        NovalisChairmanBridge.updateClient(client.level, packet.identity(), packet.loweredTicks());
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        cancel(event.getConnection());
        READY.remove(event.getConnection());
        WALL.remove(event.getConnection());
        BRIDGE.remove(event.getConnection());
    }

    private static void cancel(Connection connection) {
        var loading = LOADING.remove(connection);
        if (loading != null) loading.cancel(true);
    }
}
