package com.github.giannigr.racmc.presentation.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.levels.rac1.rilgar.client.RilgarLiftClient;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCaveWall;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionNetwork;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisChairmanBridge;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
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
    private record Admission(Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared> levels, boolean standingTaxi) {}

    private static final Map<Connection, Admission> READY =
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
            if (offer.stoneTopDigest().isEmpty() && offer.movers().equals(NovalisCollisionNetwork.Movers.NONE)) {
                context.reply(new NovalisCollisionNetwork.Confirm(Map.of(), ""));
            } else {
                context.disconnect(Component.literal("Unexpected Waterworks stone collision identity"));
            }
            return;
        }
        var media = RacMcClient.media();
        long generation = media.generation();
        var loaded = new CompletableFuture<Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared>>();
        LOADING.put(connection, loaded);
        var worker = Util.backgroundExecutor().submit(() -> {
            try {
                var prepared = NovalisCollisionMedia.loadMatching(media::leaseCurrent,
                        offer.identities(), offer.movers());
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
                if (failure != null || generation != media.generation() || !media.isReady() || media.isChecking()) {
                    context.disconnect(Component.literal("A matching verified local disc is required for original collision"));
                } else {
                    READY.put(connection, new Admission(prepared, offer.movers().standingTaxi()));
                    if (wall != null && wall.identity().equals(exterior)) WALL.put(connection, wall);
                    if (bridge != null && bridge.identity().equals(exterior)) BRIDGE.put(connection, bridge);
                    context.reply(new NovalisCollisionNetwork.Confirm(
                            offer.identities(), NovalisCollisionMedia.stoneTopDigest(prepared), offer.movers()));
                }
            });
        });
    }

    public static void attach(ClientLevel level, Connection connection) {
        var admission = READY.get(connection);
        var prepared = admission == null ? null : admission.levels().get(level.dimension());
        var wall = WALL.get(connection);
        var bridge = BRIDGE.get(connection);
        if (prepared != null) prepared.attach(level,
                wall != null && wall.opened() && wall.identity().equals(prepared.identity()),
                bridge != null && bridge.identity().equals(prepared.identity()) && bridge.deployed(),
                admission.standingTaxi());
        RilgarLiftClient.attach(level, prepared == null ? java.util.List.of() : prepared.rilgarLifts());
    }

    public static boolean matchesAttached(ClientLevel level, Connection connection, NovalisCollisionIdentity identity) {
        var prepared = prepared(connection, level.dimension());
        return prepared != null && prepared.identity().equals(identity)
                && LevelTriangleMeshes.baked(level) == prepared.mesh();
    }

    private static NovalisCollisionMedia.Prepared prepared(Connection connection, ResourceKey<Level> level) {
        var admission = READY.get(connection);
        return admission == null ? null : admission.levels().get(level);
    }

    private static void wallOpened(NovalisCollisionNetwork.WallState packet, IPayloadContext context) {
        var connection = context.connection();
        if (context.protocol() == ConnectionProtocol.CONFIGURATION) {
            WALL.put(connection, packet);
            return;
        }
        var prepared = prepared(connection, NovalisLevel.LEVEL);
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
        var prepared = prepared(connection, NovalisLevel.LEVEL);
        var previous = BRIDGE.get(connection);
        if (prepared == null || !prepared.identity().equals(packet.identity())
                || previous == null || !packet.advances(previous)) return;
        // Login can report a deployment that happened while the guest was verifying media.
        // Save it to this connection even if the corresponding client level is not attached yet.
        BRIDGE.put(connection, packet);
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (listener != null && listener.getConnection() == connection) {
            NovalisChairmanBridge.deployClient(client.level, packet.identity());
        }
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
