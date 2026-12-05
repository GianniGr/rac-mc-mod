package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.gameplay.weapons.BlasterAmmo;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

/** Optional server-to-client presentation. Neither message can change world or inventory contents. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class Rac1AmmoPresentationNetwork {
    public enum Art {
        BLASTER, BOMB_GLOVE;

        @Nullable
        public static Art of(ItemStack stack) {
            if (BlasterAmmo.matches(stack)) return BLASTER;
            if (BombGloveAmmoPickup.matches(stack)) return BOMB_GLOVE;
            return null;
        }
    }

    public record CrateOrigin(int itemId) implements CustomPacketPayload {
        public static final Type<CrateOrigin> TYPE = new Type<>(id("ammo_crate_origin"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CrateOrigin> CODEC = StreamCodec.of(
                (buffer, message) -> buffer.writeVarInt(message.itemId),
                buffer -> new CrateOrigin(buffer.readVarInt()));

        @Override public Type<CrateOrigin> type() { return TYPE; }
    }

    public record Take(Art art, ResourceLocation dimension, Vec3 origin, Vec3 endpoint,
                       int collectorId, UUID collectorUuid) implements CustomPacketPayload {
        public static final Type<Take> TYPE = new Type<>(id("ammo_crate_take"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Take> CODEC = StreamCodec.of(
                (buffer, message) -> {
                    buffer.writeEnum(message.art);
                    buffer.writeResourceLocation(message.dimension);
                    buffer.writeVec3(message.origin);
                    buffer.writeVec3(message.endpoint);
                    buffer.writeVarInt(message.collectorId);
                    buffer.writeUUID(message.collectorUuid);
                }, buffer -> new Take(buffer.readEnum(Art.class), buffer.readResourceLocation(),
                        buffer.readVec3(), buffer.readVec3(), buffer.readVarInt(), buffer.readUUID()));

        @Override public Type<Take> type() { return TYPE; }
    }

    public static Consumer<CrateOrigin> receiveOrigin = message -> {};
    public static Consumer<Take> receiveTake = message -> {};

    private Rac1AmmoPresentationNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(CrateOrigin.TYPE, CrateOrigin.CODEC, (message, context) -> receiveOrigin.accept(message));
        registrar.playToClient(Take.TYPE, Take.CODEC, (message, context) -> receiveTake.accept(message));
    }

    public static void pair(ServerPlayer observer, int itemId, Consumer<CustomPacketPayload> bundle) {
        if (hasChannel(observer, CrateOrigin.TYPE)) bundle.accept(new CrateOrigin(itemId));
    }

    public static boolean hasTakeChannel(ServerPlayer player) {
        return hasChannel(player, Take.TYPE);
    }

    public static void accepted(ItemEntity item, ServerPlayer collector, Art art) {
        if (!(item.level() instanceof ServerLevel level)) return;
        var message = new Take(art, level.dimension().location(), item.position(),
                new Vec3(collector.getX(), collector.getY(0.5), collector.getZ()),
                collector.getId(), collector.getUUID());
        var observers = level.getChunkSource().chunkMap.getPlayersWatching(item);
        for (var observer : observers) sendTake(observer, message);
        if (!observers.contains(collector)) sendTake(collector, message);
    }

    private static void sendTake(ServerPlayer player, Take message) {
        if (!hasTakeChannel(player)) return;
        try {
            PacketDistributor.sendToPlayer(player, message);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.debug("Optional ammo take presentation unavailable: {}", failure.toString());
        }
    }

    private static boolean hasChannel(ServerPlayer player, CustomPacketPayload.Type<?> type) {
        return player.connection != null && player.connection.getConnection().isConnected()
                && NetworkRegistry.hasChannel(player.connection, type.id());
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
