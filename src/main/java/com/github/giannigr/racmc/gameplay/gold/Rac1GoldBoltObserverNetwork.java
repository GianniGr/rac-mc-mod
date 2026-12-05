package com.github.giannigr.racmc.gameplay.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Optional, read-only world presentation. The owner feedback protocol is independent. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class Rac1GoldBoltObserverNetwork {
    private static BiConsumer<Player, Start> starts = (player, packet) -> {};
    private static BiConsumer<Player, End> ends = (player, packet) -> {};

    private Rac1GoldBoltObserverNetwork() {}

    sealed interface ObserverPacket extends CustomPacketPayload permits Start, End {}

    public record Key(ResourceLocation dimension, int entityId, UUID actor, UUID incarnation, long startTick) {
        public Key {
            if (entityId < 0 || startTick < 0 || startTick > Long.MAX_VALUE - Rac1GoldBoltNetwork.STAGE_TICKS) {
                throw new IllegalArgumentException("Invalid observed Gold Bolt stage key");
            }
        }

        public long endTick() {
            return startTick + Rac1GoldBoltNetwork.STAGE_TICKS;
        }

        public boolean matches(ResourceLocation dimension, int entityId, UUID actor) {
            return this.entityId == entityId && this.actor.equals(actor) && this.dimension.equals(dimension);
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeResourceLocation(dimension);
            buf.writeVarInt(entityId);
            buf.writeUUID(actor);
            buf.writeUUID(incarnation);
            buf.writeVarLong(startTick);
        }

        private static Key read(RegistryFriendlyByteBuf buf) {
            return new Key(buf.readResourceLocation(), buf.readVarInt(), buf.readUUID(), buf.readUUID(),
                    buf.readVarLong());
        }
    }

    public record Start(Key key, BlockPos site, Vec3 feet, float yaw, long serverTick) implements ObserverPacket {
        private static final Type<Start> TYPE = new Type<>(id("gold_bolt_observer_start"));
        static final StreamCodec<RegistryFriendlyByteBuf, Start> CODEC = StreamCodec.ofMember(
                (packet, buf) -> {
                    packet.key.write(buf);
                    buf.writeBlockPos(packet.site);
                    buf.writeDouble(packet.feet.x);
                    buf.writeDouble(packet.feet.y);
                    buf.writeDouble(packet.feet.z);
                    buf.writeFloat(packet.yaw);
                    buf.writeVarLong(packet.serverTick);
                }, buf -> new Start(Key.read(buf), buf.readBlockPos(),
                        new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readFloat(),
                        buf.readVarLong()));

        public Start {
            if (serverTick < key.startTick() || serverTick >= key.endTick() || !Float.isFinite(yaw)
                    || !Double.isFinite(feet.x) || !Double.isFinite(feet.y) || !Double.isFinite(feet.z)) {
                throw new IllegalArgumentException("Invalid observed Gold Bolt stage");
            }
            site = site.immutable();
        }

        @Override public Type<Start> type() { return TYPE; }
    }

    public record End(Key key) implements ObserverPacket {
        private static final Type<End> TYPE = new Type<>(id("gold_bolt_observer_end"));
        static final StreamCodec<RegistryFriendlyByteBuf, End> CODEC =
                StreamCodec.ofMember((packet, buf) -> packet.key.write(buf), buf -> new End(Key.read(buf)));

        @Override public Type<End> type() { return TYPE; }
    }

    public static void install(BiConsumer<Player, Start> onStart, BiConsumer<Player, End> onEnd) {
        starts = onStart;
        ends = onEnd;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var observers = event.registrar("gold-bolt-observers-1").optional();
        observers.playToClient(Start.TYPE, Start.CODEC, (packet, context) -> {
            if (context.connection().isConnected()) starts.accept(context.player(), packet);
        });
        observers.playToClient(End.TYPE, End.CODEC, (packet, context) -> {
            if (context.connection().isConnected()) ends.accept(context.player(), packet);
        });
    }

    static void tracking(ServerLevel level, ServerPlayer actor, ObserverPacket packet) {
        for (var watcher : level.getChunkSource().chunkMap.getPlayersWatching(actor)) {
            send(level, actor, watcher, packet);
        }
    }

    static void send(ServerLevel level, ServerPlayer actor, ServerPlayer watcher, ObserverPacket packet) {
        if (watcher == actor || !Rac1GoldBoltStage.present(watcher, level)) return;
        try {
            if (watcher.connection.hasChannel(packet.type())) PacketDistributor.sendToPlayer(watcher, packet);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.error("Could not send Gold Bolt observer payload {} to {}", packet.type().id(),
                    watcher.getUUID(), failure);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
