package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import io.netty.handler.codec.DecoderException;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Point-to-point quotes and decisions; client commands carry no prices or balances. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class NovalisGoldCaseNetwork {
    public enum Status {
        PURCHASED, ALREADY_OWNED, MISSING_BASE, SHORT_NORMAL, SHORT_GOLD, INVALID_BUYER, STALE, BLOCKED
    }

    public record Offer(UUID quoteId, Rac1GoldWeapon weapon, BlockPos pos, long expiresAt,
                        boolean owned, boolean hasBase, long normalBalance, int goldAvailable,
                        int normalPrice, int goldPrice) implements CustomPacketPayload {
        public static final Type<Offer> TYPE = new Type<>(id("novalis_gold_case_offer"));
        public static final StreamCodec<FriendlyByteBuf, Offer> CODEC = StreamCodec.of((buf, offer) -> {
            buf.writeUUID(offer.quoteId);
            buf.writeVarInt(offer.weapon.index());
            buf.writeBlockPos(offer.pos);
            buf.writeVarLong(offer.expiresAt);
            buf.writeBoolean(offer.owned);
            buf.writeBoolean(offer.hasBase);
            buf.writeVarLong(offer.normalBalance);
            buf.writeVarInt(offer.goldAvailable);
            buf.writeVarInt(offer.normalPrice);
            buf.writeVarInt(offer.goldPrice);
        }, buf -> new Offer(buf.readUUID(), readWeapon(buf), buf.readBlockPos(), buf.readVarLong(),
                buf.readBoolean(), buf.readBoolean(), buf.readVarLong(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt()));

        @Nullable
        public Status blockingStatus() {
            if (owned) return Status.ALREADY_OWNED;
            if (!hasBase) return Status.MISSING_BASE;
            if (normalBalance < normalPrice) return Status.SHORT_NORMAL;
            return goldAvailable < goldPrice ? Status.SHORT_GOLD : null;
        }

        @Override public Type<Offer> type() { return TYPE; }
    }

    public record Decision(UUID quoteId, Rac1GoldWeapon weapon, boolean confirm) implements CustomPacketPayload {
        public static final Type<Decision> TYPE = new Type<>(id("novalis_gold_case_decision"));
        public static final StreamCodec<FriendlyByteBuf, Decision> CODEC = StreamCodec.of((buf, decision) -> {
            buf.writeUUID(decision.quoteId);
            buf.writeVarInt(decision.weapon.index());
            buf.writeBoolean(decision.confirm);
        }, buf -> new Decision(buf.readUUID(), readWeapon(buf), buf.readBoolean()));

        @Override public Type<Decision> type() { return TYPE; }
    }

    /** A main-hand click at a non-block case; the server independently traces the target. */
    public record Use(Rac1GoldWeapon weapon) implements CustomPacketPayload {
        public static final Type<Use> TYPE = new Type<>(id("novalis_gold_case_use"));
        public static final StreamCodec<FriendlyByteBuf, Use> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeVarInt(packet.weapon.index()), buf -> new Use(readWeapon(buf)));

        @Override public Type<Use> type() { return TYPE; }
    }

    public record Result(UUID quoteId, Status status) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(id("novalis_gold_case_result"));
        public static final StreamCodec<FriendlyByteBuf, Result> CODEC = StreamCodec.of((buf, result) -> {
            buf.writeUUID(result.quoteId);
            buf.writeEnum(result.status);
        }, buf -> new Result(buf.readUUID(), buf.readEnum(Status.class)));

        @Override public Type<Result> type() { return TYPE; }
    }

    public interface ClientSink {
        void used(Player player, NovalisGoldCaseGeometry.Target target);
        void offer(Offer packet);
        void result(Result packet);
    }

    private static volatile ClientSink client;

    private NovalisGoldCaseNetwork() {}

    public static void client(ClientSink sink) {
        client = sink;
    }

    static void used(Player player, NovalisGoldCaseGeometry.Target target) {
        var sink = client;
        if (sink != null) sink.used(player, target);
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("novalis-gold-case-1").optional();
        registrar.playToServer(Decision.TYPE, Decision.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player && supported(player)) {
                var result = NovalisGoldCaseSale.decide(player, packet);
                if (result != null) send(player, result);
            }
        });
        registrar.playToServer(Use.TYPE, Use.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) NovalisGoldCaseSale.openOriginal(player, packet.weapon());
        });
        registrar.playToClient(Offer.TYPE, Offer.CODEC, (packet, context) -> {
            var sink = client;
            if (sink != null) sink.offer(packet);
        });
        registrar.playToClient(Result.TYPE, Result.CODEC, (packet, context) -> {
            var sink = client;
            if (sink != null) sink.result(packet);
        });
    }

    static boolean supported(ServerPlayer player) {
        var connection = player.connection;
        return connection != null && connection.isAcceptingMessages() && !player.hasDisconnected()
                && connection.hasChannel(Offer.TYPE) && connection.hasChannel(Decision.TYPE)
                && connection.hasChannel(Result.TYPE);
    }

    static boolean send(ServerPlayer player, CustomPacketPayload packet) {
        if (!supported(player)) return false;
        try {
            PacketDistributor.sendToPlayer(player, packet);
            return true;
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.warn("Gold Weapons case packet could not be sent to {}", player.getUUID(), failure);
            return false;
        }
    }

    private static Rac1GoldWeapon readWeapon(FriendlyByteBuf buf) {
        return Rac1GoldWeapon.byIndex(buf.readVarInt())
                .orElseThrow(() -> new DecoderException("Unknown Novalis Gold Weapons case"));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
