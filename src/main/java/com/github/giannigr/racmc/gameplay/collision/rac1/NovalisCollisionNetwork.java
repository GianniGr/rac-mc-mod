package com.github.giannigr.racmc.gameplay.collision.rac1;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisCaveWallMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.mixin.ConfigurationServerAccess;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisChairmanBridge;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.PacketDistributor;

/** Configuration must finish before the server admits an original-collision client to play. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisCollisionNetwork {
    private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type(id("original_collision").toString());
    private static final Map<Connection, Task> PENDING = new ConcurrentHashMap<>();
    private static volatile BiConsumer<Offer, IPayloadContext> clientHandler = (offer, context) ->
            context.disconnect(Component.literal("Original collision configuration is unavailable"));
    private static volatile BiConsumer<WallState, IPayloadContext> wallHandler = (wall, context) -> {};
    private static volatile BiConsumer<BridgeState, IPayloadContext> bridgeHandler = (bridge, context) -> {};

    private NovalisCollisionNetwork() {}

    public record Movers(boolean standingTaxi, String kerwanDigest) {
        public static final Movers NONE = new Movers(false, "");

        public Movers {
            if (!kerwanDigest.isEmpty() && !kerwanDigest.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Invalid Kerwan mover digest");
            }
        }
    }

    public record Offer(Map<ResourceKey<Level>, NovalisCollisionIdentity> identities, String stoneTopDigest, Movers movers)
            implements CustomPacketPayload {
        static final Type<Offer> TYPE = new Type<>(id("original_collision_offer"));
        static final StreamCodec<FriendlyByteBuf, Offer> CODEC = StreamCodec.of(
                (buffer, payload) -> write(buffer, payload.identities, payload.stoneTopDigest, payload.movers),
                buffer -> new Offer(read(buffer), readStoneTopDigest(buffer), readMovers(buffer)));
        public Offer {
            identities = Map.copyOf(identities);
            validateStoneTopDigest(stoneTopDigest);
        }
        public Offer(Map<ResourceKey<Level>, NovalisCollisionIdentity> identities, String stoneTopDigest) {
            this(identities, stoneTopDigest, Movers.NONE);
        }
        @Override public Type<Offer> type() { return TYPE; }

        boolean matches(Confirm confirm) {
            return identities.equals(confirm.identities) && stoneTopDigest.equals(confirm.stoneTopDigest)
                    && movers.equals(confirm.movers);
        }
    }

    public record WallState(ResourceKey<Level> level, int placement, int mobyClass,
                            NovalisCollisionIdentity identity, boolean opened)
            implements CustomPacketPayload {
        static final Type<WallState> TYPE = new Type<>(id("novalis_cave_wall_state"));
        static final StreamCodec<FriendlyByteBuf, WallState> CODEC = StreamCodec.of(
                (buffer, packet) -> {
                    buffer.writeResourceLocation(packet.level.location());
                    buffer.writeVarInt(packet.placement);
                    buffer.writeVarInt(packet.mobyClass);
                    buffer.writeVarInt(packet.identity.profile());
                    buffer.writeUtf(packet.identity.digest(), 64);
                    buffer.writeBoolean(packet.opened);
                }, buffer -> new WallState(ResourceKey.create(Registries.DIMENSION, buffer.readResourceLocation()),
                        buffer.readVarInt(), buffer.readVarInt(),
                        new NovalisCollisionIdentity(buffer.readVarInt(), buffer.readUtf(64)), buffer.readBoolean()));

        public WallState {
            if (!NovalisLevel.LEVEL.equals(level) || placement != NovalisCaveWallMedia.PLACEMENT
                    || mobyClass != NovalisCaveWallMedia.MOBY_CLASS || !NovalisCaveWall.supports(identity)) {
                throw new IllegalArgumentException("Invalid cave wall state target");
            }
        }

        @Override public Type<WallState> type() { return TYPE; }
    }

    public record Confirm(Map<ResourceKey<Level>, NovalisCollisionIdentity> identities, String stoneTopDigest, Movers movers)
            implements CustomPacketPayload {
        static final Type<Confirm> TYPE = new Type<>(id("original_collision_confirm"));
        static final StreamCodec<FriendlyByteBuf, Confirm> CODEC = StreamCodec.of(
                (buffer, payload) -> write(buffer, payload.identities, payload.stoneTopDigest, payload.movers),
                buffer -> new Confirm(read(buffer), readStoneTopDigest(buffer), readMovers(buffer)));
        public Confirm {
            identities = Map.copyOf(identities);
            validateStoneTopDigest(stoneTopDigest);
        }
        public Confirm(Map<ResourceKey<Level>, NovalisCollisionIdentity> identities, String stoneTopDigest) {
            this(identities, stoneTopDigest, Movers.NONE);
        }
        @Override public Type<Confirm> type() { return TYPE; }
    }

    /** One accepted deployment for both halves. Only bridge-capable profiles negotiate this channel. */
    public record BridgeState(NovalisCollisionIdentity identity, String colliderDigest, boolean deployed)
            implements CustomPacketPayload {
        static final Type<BridgeState> TYPE = new Type<>(id("novalis_chairman_bridge_deployment"));
        static final StreamCodec<FriendlyByteBuf, BridgeState> CODEC = StreamCodec.of((buffer, packet) -> {
            buffer.writeVarInt(packet.identity.profile());
            buffer.writeUtf(packet.identity.digest(), 64);
            buffer.writeUtf(packet.colliderDigest, 64);
            buffer.writeByte(packet.deployed ? 1 : 0);
        }, buffer -> new BridgeState(new NovalisCollisionIdentity(buffer.readVarInt(), buffer.readUtf(64)),
                buffer.readUtf(64), readDeployed(buffer)));

        private static boolean readDeployed(FriendlyByteBuf buffer) {
            int state = buffer.readUnsignedByte();
            if (state > 1) throw new IllegalArgumentException("Invalid Chairman bridge deployment");
            return state == 1;
        }

        public BridgeState {
            if (!NovalisExteriorProfile.hasChairmanBridge(identity)
                    || !NovalisChairmanBridgeMedia.COLLIDER_DIGEST.equals(colliderDigest)) {
                throw new IllegalArgumentException("Invalid Novalis Chairman bridge state");
            }
        }

        public boolean advances(BridgeState previous) {
            return deployed && !previous.deployed && identity.equals(previous.identity);
        }

        @Override public Type<BridgeState> type() { return TYPE; }
    }

    public static void setClientHandler(BiConsumer<Offer, IPayloadContext> handler) {
        clientHandler = handler;
    }

    public static void setWallHandler(BiConsumer<WallState, IPayloadContext> handler) {
        wallHandler = handler;
    }

    public static void setBridgeHandler(BiConsumer<BridgeState, IPayloadContext> handler) {
        bridgeHandler = handler;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("original-collision-2").optional();
        registrar.configurationToClient(Offer.TYPE, Offer.CODEC,
                (offer, context) -> clientHandler.accept(offer, context));
        registrar.configurationToServer(Confirm.TYPE, Confirm.CODEC, NovalisCollisionNetwork::confirm);
        event.registrar("novalis-cave-wall-1").optional().commonToClient(
                WallState.TYPE, WallState.CODEC, (wall, context) -> wallHandler.accept(wall, context));
        event.registrar("novalis-chairman-bridge-1").optional().commonToClient(
                BridgeState.TYPE, BridgeState.CODEC, (bridge, context) -> bridgeHandler.accept(bridge, context));
    }

    static void wallOpened(ServerLevel level, NovalisCollisionIdentity identity) {
        var packet = wallState(identity, true);
        for (var player : level.getServer().getPlayerList().getPlayers()) sendWall(player, packet);
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var level = player.getServer().getLevel(NovalisLevel.LEVEL);
        var identity = NovalisCollisionWorld.identity(player.getServer());
        if (NovalisCaveWall.supports(identity) && NovalisCaveWall.opened(level)) sendWall(player, wallState(identity, true));
        if (NovalisExteriorProfile.hasChairmanBridge(identity)) {
            sendBridge(player, bridgeState(identity, NovalisChairmanBridge.deployed(level)));
        }
    }

    private static WallState wallState(NovalisCollisionIdentity identity, boolean opened) {
        return new WallState(NovalisLevel.LEVEL, NovalisCaveWallMedia.PLACEMENT,
                NovalisCaveWallMedia.MOBY_CLASS, identity, opened);
    }

    private static void sendWall(ServerPlayer player, WallState packet) {
        if (player.connection != null && player.connection.hasChannel(WallState.TYPE)) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    public static void bridgeDeployed(ServerLevel level, NovalisCollisionIdentity identity) {
        var packet = bridgeState(identity, true);
        for (var player : level.getServer().getPlayerList().getPlayers()) sendBridge(player, packet);
    }

    private static BridgeState bridgeState(NovalisCollisionIdentity identity, boolean deployed) {
        return new BridgeState(identity, NovalisChairmanBridgeMedia.COLLIDER_DIGEST, deployed);
    }

    private static void sendBridge(ServerPlayer player, BridgeState packet) {
        if (player.connection != null && player.connection.hasChannel(BridgeState.TYPE)) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    @SubscribeEvent
    public static void configure(RegisterConfigurationTasksEvent event) {
        var listener = event.getListener();
        MinecraftServer server = ((ConfigurationServerAccess) listener).racmc$novalisServer();
        var offer = NovalisCollisionWorld.offer(server);
        if (NovalisCaveWall.supports(offer.identities.get(NovalisLevel.LEVEL)) && !listener.hasChannel(WallState.TYPE)) {
            listener.disconnect(Component.literal("This Novalis exterior requires a client with cave wall support"));
            return;
        }
        if (NovalisExteriorProfile.hasChairmanBridge(offer.identities.get(NovalisLevel.LEVEL))
                && !listener.hasChannel(BridgeState.TYPE)) {
            listener.disconnect(Component.literal("This Novalis exterior requires a client with Chairman bridge support"));
            return;
        }
        if (!listener.hasChannel(Offer.TYPE) || !listener.hasChannel(Confirm.TYPE)) {
            if (!offer.identities.isEmpty()) {
                listener.disconnect(Component.literal("This server requires a client with original collision support"));
            }
            return;
        }
        event.register(new Task(server, listener, offer));
    }

    private static void confirm(Confirm packet, IPayloadContext context) {
        Task task = PENDING.remove(context.connection());
        if (task == null || !task.offer.matches(packet)) {
            context.disconnect(Component.literal("Original collision identities do not match the server"));
            return;
        }
        context.finishCurrentTask(TASK);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        PENDING.values().removeIf(task -> task.server == event.getServer());
    }

    private record Task(MinecraftServer server, ServerConfigurationPacketListener listener,
                        Offer offer)
            implements ICustomConfigurationTask {
        @Override public Type type() { return TASK; }

        @Override
        public void run(Consumer<CustomPacketPayload> sender) {
            Connection connection = listener.getConnection();
            PENDING.put(connection, this);
            var identity = offer.identities.get(NovalisLevel.LEVEL);
            if (NovalisCaveWall.supports(identity)) {
                var wallLevel = server.getLevel(NovalisLevel.LEVEL);
                sender.accept(wallState(identity, NovalisCaveWall.opened(wallLevel)));
            }
            if (NovalisExteriorProfile.hasChairmanBridge(identity)) {
                sender.accept(bridgeState(identity, NovalisChairmanBridge.deployed(server.getLevel(NovalisLevel.LEVEL))));
            }
            sender.accept(offer);
            CompletableFuture.delayedExecutor(NovalisCollisionMedia.LOAD_TIMEOUT_SECONDS + 5, TimeUnit.SECONDS).execute(() -> {
                if (PENDING.remove(connection, this) && connection.isConnected()) {
                    server.execute(() -> listener.disconnect(Component.literal("Original collision configuration timed out")));
                }
            });
        }
    }

    private static void write(FriendlyByteBuf buffer, Map<ResourceKey<Level>, NovalisCollisionIdentity> identities,
                              String stoneTopDigest, Movers movers) {
        buffer.writeVarInt(identities.size());
        identities.forEach((level, identity) -> {
            buffer.writeResourceLocation(level.location());
            buffer.writeVarInt(identity.profile());
            buffer.writeUtf(identity.digest(), 64);
        });
        // Preserve the existing format when no movers are enrolled.
        if (!stoneTopDigest.isEmpty() || !movers.equals(Movers.NONE)) buffer.writeUtf(stoneTopDigest, 64);
        if (!movers.equals(Movers.NONE)) {
            buffer.writeBoolean(movers.standingTaxi());
            buffer.writeUtf(movers.kerwanDigest(), 64);
        }
    }

    private static String readStoneTopDigest(FriendlyByteBuf buffer) {
        return buffer.isReadable() ? buffer.readUtf(64) : "";
    }

    private static Movers readMovers(FriendlyByteBuf buffer) {
        return buffer.isReadable() ? new Movers(buffer.readBoolean(), buffer.readUtf(64)) : Movers.NONE;
    }

    private static void validateStoneTopDigest(String digest) {
        if (!digest.isEmpty() && !digest.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Invalid Waterworks stone collision digest");
        }
    }

    private static Map<ResourceKey<Level>, NovalisCollisionIdentity> read(FriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        if (size < 0 || size > 32) throw new IllegalArgumentException("Invalid count of original collision identities");
        Map<ResourceKey<Level>, NovalisCollisionIdentity> identities = new HashMap<>();
        for (int i = 0; i < size; i++) {
            ResourceKey<Level> level = ResourceKey.create(Registries.DIMENSION, buffer.readResourceLocation());
            var identity = new NovalisCollisionIdentity(buffer.readVarInt(), buffer.readUtf(64));
            if (!identity.original() || identities.putIfAbsent(level, identity) != null) {
                throw new IllegalArgumentException("Invalid original collision identity for a dimension");
            }
        }
        return identities;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
