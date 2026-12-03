package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.novalis.collision.mixin.ConfigurationServerAccess;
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
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Configuration must finish before the server admits an original-collision client to play. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisCollisionNetwork {
    private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type(id("original_collision").toString());
    private static final Map<Connection, Task> PENDING = new ConcurrentHashMap<>();
    private static volatile BiConsumer<Offer, IPayloadContext> clientHandler = (offer, context) ->
            context.disconnect(Component.literal("Original collision configuration is unavailable"));

    private NovalisCollisionNetwork() {}

    public record Offer(Map<ResourceKey<Level>, NovalisCollisionIdentity> identities) implements CustomPacketPayload {
        static final Type<Offer> TYPE = new Type<>(id("original_collision_offer"));
        static final StreamCodec<FriendlyByteBuf, Offer> CODEC = StreamCodec.of(
                (buffer, payload) -> write(buffer, payload.identities), buffer -> new Offer(read(buffer)));
        public Offer {
            identities = Map.copyOf(identities);
        }
        @Override public Type<Offer> type() { return TYPE; }
    }

    public record Confirm(Map<ResourceKey<Level>, NovalisCollisionIdentity> identities) implements CustomPacketPayload {
        static final Type<Confirm> TYPE = new Type<>(id("original_collision_confirm"));
        static final StreamCodec<FriendlyByteBuf, Confirm> CODEC = StreamCodec.of(
                (buffer, payload) -> write(buffer, payload.identities), buffer -> new Confirm(read(buffer)));
        public Confirm {
            identities = Map.copyOf(identities);
        }
        @Override public Type<Confirm> type() { return TYPE; }
    }

    public static void setClientHandler(BiConsumer<Offer, IPayloadContext> handler) {
        clientHandler = handler;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("original-collision-2").optional();
        registrar.configurationToClient(Offer.TYPE, Offer.CODEC,
                (offer, context) -> clientHandler.accept(offer, context));
        registrar.configurationToServer(Confirm.TYPE, Confirm.CODEC, NovalisCollisionNetwork::confirm);
    }

    @SubscribeEvent
    public static void configure(RegisterConfigurationTasksEvent event) {
        var listener = event.getListener();
        MinecraftServer server = ((ConfigurationServerAccess) listener).racmc$novalisServer();
        var identities = NovalisCollisionWorld.identities(server);
        if (!listener.hasChannel(Offer.TYPE) || !listener.hasChannel(Confirm.TYPE)) {
            if (!identities.isEmpty()) {
                listener.disconnect(Component.literal("This server requires a client with original collision support"));
            }
            return;
        }
        event.register(new Task(server, listener, identities));
    }

    private static void confirm(Confirm packet, IPayloadContext context) {
        Task task = PENDING.remove(context.connection());
        if (task == null || !packet.identities.equals(task.identities)) {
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
                        Map<ResourceKey<Level>, NovalisCollisionIdentity> identities)
            implements ICustomConfigurationTask {
        @Override public Type type() { return TASK; }

        @Override
        public void run(Consumer<CustomPacketPayload> sender) {
            Connection connection = listener.getConnection();
            PENDING.put(connection, this);
            sender.accept(new Offer(identities));
            CompletableFuture.delayedExecutor(NovalisCollisionMedia.LOAD_TIMEOUT_SECONDS + 5, TimeUnit.SECONDS).execute(() -> {
                if (PENDING.remove(connection, this) && connection.isConnected()) {
                    server.execute(() -> listener.disconnect(Component.literal("Original collision configuration timed out")));
                }
            });
        }
    }

    private static void write(FriendlyByteBuf buffer, Map<ResourceKey<Level>, NovalisCollisionIdentity> identities) {
        buffer.writeVarInt(identities.size());
        identities.forEach((level, identity) -> {
            buffer.writeResourceLocation(level.location());
            buffer.writeVarInt(identity.profile());
            buffer.writeUtf(identity.digest(), 64);
        });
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
