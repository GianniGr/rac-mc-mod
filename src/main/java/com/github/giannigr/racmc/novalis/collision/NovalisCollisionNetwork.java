package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.novalis.collision.mixin.ConfigurationServerAccess;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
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
    private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type(id("novalis_collision").toString());
    private static final Map<Connection, Task> PENDING = new ConcurrentHashMap<>();
    private static volatile BiConsumer<Offer, IPayloadContext> clientHandler = (offer, context) ->
            context.disconnect(Component.literal("Novalis collision configuration is unavailable"));

    private NovalisCollisionNetwork() {}

    public record Offer(NovalisCollisionIdentity identity) implements CustomPacketPayload {
        static final Type<Offer> TYPE = new Type<>(id("novalis_collision_offer"));
        static final StreamCodec<FriendlyByteBuf, Offer> CODEC = StreamCodec.of(
                (buffer, payload) -> write(buffer, payload.identity), buffer -> new Offer(read(buffer)));
        @Override public Type<Offer> type() { return TYPE; }
    }

    public record Confirm(NovalisCollisionIdentity identity) implements CustomPacketPayload {
        static final Type<Confirm> TYPE = new Type<>(id("novalis_collision_confirm"));
        static final StreamCodec<FriendlyByteBuf, Confirm> CODEC = StreamCodec.of(
                (buffer, payload) -> write(buffer, payload.identity), buffer -> new Confirm(read(buffer)));
        @Override public Type<Confirm> type() { return TYPE; }
    }

    public static void setClientHandler(BiConsumer<Offer, IPayloadContext> handler) {
        clientHandler = handler;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("novalis-collision-1").optional();
        registrar.configurationToClient(Offer.TYPE, Offer.CODEC,
                (offer, context) -> clientHandler.accept(offer, context));
        registrar.configurationToServer(Confirm.TYPE, Confirm.CODEC, NovalisCollisionNetwork::confirm);
    }

    @SubscribeEvent
    public static void configure(RegisterConfigurationTasksEvent event) {
        var listener = event.getListener();
        MinecraftServer server = ((ConfigurationServerAccess) listener).racmc$novalisServer();
        var identity = NovalisCollisionWorld.identity(server);
        if (!listener.hasChannel(Offer.TYPE) || !listener.hasChannel(Confirm.TYPE)) {
            if (identity.original()) {
                listener.disconnect(Component.literal("This server requires a client with original Novalis collision support"));
            }
            return;
        }
        event.register(new Task(server, listener, identity));
    }

    private static void confirm(Confirm packet, IPayloadContext context) {
        Task task = PENDING.remove(context.connection());
        if (task == null || !packet.identity.equals(task.identity)) {
            context.disconnect(Component.literal("Novalis collision identity does not match the server"));
            return;
        }
        context.finishCurrentTask(TASK);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        PENDING.values().removeIf(task -> task.server == event.getServer());
    }

    private record Task(MinecraftServer server, ServerConfigurationPacketListener listener, NovalisCollisionIdentity identity)
            implements ICustomConfigurationTask {
        @Override public Type type() { return TASK; }

        @Override
        public void run(Consumer<CustomPacketPayload> sender) {
            Connection connection = listener.getConnection();
            PENDING.put(connection, this);
            sender.accept(new Offer(identity));
            CompletableFuture.delayedExecutor(NovalisCollisionMedia.LOAD_TIMEOUT_SECONDS + 5, TimeUnit.SECONDS).execute(() -> {
                if (PENDING.remove(connection, this) && connection.isConnected()) {
                    server.execute(() -> listener.disconnect(Component.literal("Novalis collision configuration timed out")));
                }
            });
        }
    }

    private static void write(FriendlyByteBuf buffer, NovalisCollisionIdentity identity) {
        buffer.writeVarInt(identity.profile());
        buffer.writeUtf(identity.digest(), 64);
    }

    private static NovalisCollisionIdentity read(FriendlyByteBuf buffer) {
        return new NovalisCollisionIdentity(buffer.readVarInt(), buffer.readUtf(64));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
