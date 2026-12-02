package com.github.giannigr.racmc.gold.weapon;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.loot.Rac1BoltLedger;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Separate owner entitlement and tracked hands protocols. Neither carries a case quote or balance. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class Rac1GoldWeaponNetwork {
    private static BiConsumer<Self, IPayloadContext> selfReceiver = (packet, context) -> {};
    private static BiConsumer<Hands, IPayloadContext> handsReceiver = (packet, context) -> {};

    private Rac1GoldWeaponNetwork() {}

    public record Self(int ownedMask) implements CustomPacketPayload {
        private static final Type<Self> TYPE = payloadType("gold_weapon_self");
        static final StreamCodec<RegistryFriendlyByteBuf, Self> CODEC = StreamCodec.ofMember(
                (packet, buf) -> buf.writeVarInt(packet.ownedMask), buf -> new Self(buf.readVarInt()));

        public Self {
            int allowed = 0;
            for (var weapon : Rac1GoldWeapon.values()) allowed |= 1 << weapon.index();
            if ((ownedMask & ~allowed) != 0) throw new IllegalArgumentException("Invalid Gold weapon ownership mask");
        }

        public boolean owns(Rac1GoldWeapon weapon) { return (ownedMask & (1 << weapon.index())) != 0; }
        @Override public Type<Self> type() { return TYPE; }
    }

    public record Hands(ResourceLocation dimension, int entityId, UUID actor,
                        @Nullable Rac1GoldWeapon mainHand, @Nullable Rac1GoldWeapon offHand)
            implements CustomPacketPayload {
        private static final Type<Hands> TYPE = payloadType("gold_weapon_hands");
        static final StreamCodec<RegistryFriendlyByteBuf, Hands> CODEC = StreamCodec.ofMember(
                (packet, buf) -> {
                    buf.writeResourceLocation(packet.dimension);
                    buf.writeVarInt(packet.entityId);
                    buf.writeUUID(packet.actor);
                    writeHand(buf, packet.mainHand);
                    writeHand(buf, packet.offHand);
                }, buf -> new Hands(buf.readResourceLocation(), buf.readVarInt(), buf.readUUID(),
                        readHand(buf), readHand(buf)));

        public Hands {
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(actor);
            if (entityId < 0) throw new IllegalArgumentException("Invalid Gold weapon actor id");
        }

        private boolean empty() { return mainHand == null && offHand == null; }
        @Override public Type<Hands> type() { return TYPE; }
    }

    public static void install(BiConsumer<Self, IPayloadContext> onSelf, BiConsumer<Hands, IPayloadContext> onHands) {
        selfReceiver = Objects.requireNonNull(onSelf);
        handsReceiver = Objects.requireNonNull(onHands);
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var wire = event.registrar("gold-weapon-display-1").optional();
        wire.playToClient(Self.TYPE, Self.CODEC, (packet, context) -> selfReceiver.accept(packet, context));
        wire.playToClient(Hands.TYPE, Hands.CODEC, (packet, context) -> handsReceiver.accept(packet, context));
    }

    private static void send(ServerPlayer recipient, CustomPacketPayload packet) {
        var connection = recipient.connection;
        if (connection == null || connection.player != recipient || !connection.isAcceptingMessages()) return;
        try {
            if (connection.hasChannel(packet.type())) PacketDistributor.sendToPlayer(recipient, packet);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.warn("Gold weapon snapshot {} could not be sent to {}", packet.type().id(),
                    recipient.getUUID(), failure);
        }
    }

    private static void writeHand(RegistryFriendlyByteBuf buf, @Nullable Rac1GoldWeapon weapon) {
        buf.writeByte(weapon == null ? 0 : weapon.index() + 1);
    }

    @Nullable
    private static Rac1GoldWeapon readHand(RegistryFriendlyByteBuf buf) {
        int encoded = buf.readUnsignedByte();
        if (encoded == 0) return null;
        return Rac1GoldWeapon.byIndex(encoded - 1)
                .orElseThrow(() -> new IllegalArgumentException("Invalid displayed Gold weapon family"));
    }

    private static <T extends CustomPacketPayload> Type<T> payloadType(String path) {
        return new Type<>(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path));
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID)
    public static final class Sync {
        // Only actors with a nonempty display are cached; identities are discarded on logout.
        private static final Map<ServerPlayer, Hands> LAST = new IdentityHashMap<>();

        private Sync() {}

        static void purchased(ServerPlayer player, Rac1BoltLedger ledger) {
            self(player, ledger);
            update(player, ledger);
        }

        @SubscribeEvent
        public static void login(PlayerEvent.PlayerLoggedInEvent event) {
            snapshot(event);
        }

        @SubscribeEvent
        public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
            snapshot(event);
        }

        @SubscribeEvent
        public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            snapshot(event);
        }

        @SubscribeEvent
        public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
            LAST.remove(event.getEntity());
        }

        @SubscribeEvent
        public static void replaced(PlayerEvent.Clone event) {
            LAST.remove(event.getOriginal());
        }

        @SubscribeEvent
        public static void tick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                update(player, Rac1BoltLedger.get(player.serverLevel()));
            }
        }

        @SubscribeEvent
        public static void tracking(PlayerEvent.StartTracking event) {
            if (!(event.getEntity() instanceof ServerPlayer watcher)
                    || !(event.getTarget() instanceof ServerPlayer actor) || watcher == actor
                    || watcher.level() != actor.level()) return;
            var hands = displayed(actor, Rac1BoltLedger.get(actor.serverLevel()));
            if (!hands.empty()) send(watcher, hands);
        }

        private static void snapshot(PlayerEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                var ledger = Rac1BoltLedger.get(player.serverLevel());
                self(player, ledger);
                update(player, ledger);
            }
        }

        private static void self(ServerPlayer player, Rac1BoltLedger ledger) {
            send(player, new Self(ledger.goldWeaponMask(player.getUUID())));
        }

        private static void update(ServerPlayer actor, Rac1BoltLedger ledger) {
            var hands = displayed(actor, ledger);
            var previous = LAST.get(actor);
            if (hands.empty()) {
                if (previous == null) return;
                LAST.remove(actor);
            } else {
                if (hands.equals(previous)) return;
                LAST.put(actor, hands);
            }
            for (var watcher : actor.serverLevel().getChunkSource().chunkMap.getPlayersWatching(actor)) {
                if (watcher != actor && watcher.level() == actor.level()) send(watcher, hands);
            }
        }

        private static Hands displayed(ServerPlayer actor, Rac1BoltLedger ledger) {
            Rac1GoldWeapon main = null;
            Rac1GoldWeapon off = null;
            if (actor.isAlive() && !actor.isRemoved() && !actor.isSpectator()
                    && ledger.goldWeaponMask(actor.getUUID()) != 0) {
                main = displayedFamily(actor, actor.getMainHandItem(), ledger);
                off = displayedFamily(actor, actor.getOffhandItem(), ledger);
            }
            return new Hands(actor.level().dimension().location(), actor.getId(), actor.getUUID(), main, off);
        }

        @Nullable
        private static Rac1GoldWeapon displayedFamily(ServerPlayer actor, ItemStack stack, Rac1BoltLedger ledger) {
            if (stack.isEmpty()) return null;
            return Rac1GoldWeapon.byBaseItemId(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())
                    .filter(weapon -> ledger.ownsGoldWeapon(actor.getUUID(), weapon)).orElse(null);
        }
    }
}
