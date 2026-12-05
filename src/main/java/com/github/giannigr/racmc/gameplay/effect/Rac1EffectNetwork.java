package com.github.giannigr.racmc.gameplay.effect;

import com.github.giannigr.racmc.RacMcConstants;
import java.io.IOException;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server-to-client only, effects-owned payload. No ISO bytes or client-trigger request. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class Rac1EffectNetwork {
    private static Consumer<EffectSignal> receiver = ignored -> {};
    private Rac1EffectNetwork() {}
    public static void receiver(Consumer<EffectSignal> value) { receiver = value; }
    public record Packet(EffectSignal signal) implements CustomPacketPayload {
        public static final Type<Packet> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "effect_signal"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Packet> CODEC = new StreamCodec<>() {
            @Override public Packet decode(RegistryFriendlyByteBuf buffer) {
                try {
                    return new Packet(EffectSignalCodec.read(buffer.readByteArray(EffectSignalCodec.MAX_BYTES)));
                } catch (IOException failure) { throw new IllegalArgumentException("Invalid effect packet", failure); }
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, Packet packet) {
                try { buffer.writeByteArray(EffectSignalCodec.write(packet.signal())); }
                catch (IOException failure) { throw new IllegalArgumentException("Invalid effect packet", failure); }
            }
        };
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    /** Optional distinct channel: older observers cannot decode the new semantic on effect_signal. */
    public record DryBurstPacket(EffectSignal signal) implements CustomPacketPayload {
        public DryBurstPacket {
            if (signal.semantic() != EffectSignal.Semantic.BOMB_GLOVE_DRY_BURST)
                throw new IllegalArgumentException("Expected dry Bomb Glove burst");
        }
        public static final Type<DryBurstPacket> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "bomb_glove_dry_burst"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DryBurstPacket> CODEC =
                Packet.CODEC.map(packet -> new DryBurstPacket(packet.signal()), packet -> new Packet(packet.signal()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    /** Existing effect_signal v1 readers cannot decode the new semantic name. */
    public record AmmoBreakPacket(EffectSignal signal) implements CustomPacketPayload {
        public AmmoBreakPacket {
            if (signal.semantic() != EffectSignal.Semantic.CRATE_BREAK_AMMO)
                throw new IllegalArgumentException("Expected ammo crate break");
        }
        public static final Type<AmmoBreakPacket> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "ammo_crate_break"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AmmoBreakPacket> CODEC =
                Packet.CODEC.map(packet -> new AmmoBreakPacket(packet.signal()), packet -> new Packet(packet.signal()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record GoldWeaponPacket(EffectSignal signal) implements CustomPacketPayload {
        public GoldWeaponPacket {
            if (!signal.gold()) throw new IllegalArgumentException("Expected a Gold weapon effect");
        }
        public static final Type<GoldWeaponPacket> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "gold_weapon_effect"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GoldWeaponPacket> CODEC =
                Packet.CODEC.map(packet -> new GoldWeaponPacket(packet.signal()), packet -> new Packet(packet.signal()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(Packet.TYPE, Packet.CODEC, (packet, context) ->
                context.enqueueWork(() -> receiver.accept(packet.signal())));
        registrar.playToClient(DryBurstPacket.TYPE, DryBurstPacket.CODEC, (packet, context) ->
                context.enqueueWork(() -> receiver.accept(packet.signal())));
        registrar.playToClient(AmmoBreakPacket.TYPE, AmmoBreakPacket.CODEC, (packet, context) ->
                context.enqueueWork(() -> receiver.accept(packet.signal())));
        registrar.playToClient(GoldWeaponPacket.TYPE, GoldWeaponPacket.CODEC, (packet, context) ->
                context.enqueueWork(() -> receiver.accept(packet.signal())));
    }
    public static void send(ServerLevel level, EffectSignal signal) {
        if (!level.dimension().location().toString().equals(signal.dimension())) return;
        if (signal.gold()) {
            for (var player : level.players()) {
                if (player.distanceToSqr(signal.anchor().x(), signal.anchor().y(), signal.anchor().z()) > 128 * 128)
                    continue;
                var packet = player.connection.hasChannel(GoldWeaponPacket.TYPE)
                        ? new GoldWeaponPacket(signal) : legacyGoldPacket(signal, player);
                if (packet != null) PacketDistributor.sendToPlayer(player, packet);
            }
            return;
        }
        if (signal.semantic() == EffectSignal.Semantic.CRATE_BREAK_AMMO) {
            for (var player : level.players()) {
                if (player.distanceToSqr(signal.anchor().x(), signal.anchor().y(), signal.anchor().z()) > 128 * 128)
                    continue;
                var packet = ammoBreakPacket(signal, player.connection.hasChannel(AmmoBreakPacket.TYPE),
                        player.connection.hasChannel(Packet.TYPE));
                if (packet != null) PacketDistributor.sendToPlayer(player, packet);
            }
            return;
        }
        CustomPacketPayload packet = signal.semantic() == EffectSignal.Semantic.BOMB_GLOVE_DRY_BURST
                ? new DryBurstPacket(signal) : new Packet(signal);
        for (var player : level.players())
            if (player.distanceToSqr(signal.anchor().x(), signal.anchor().y(), signal.anchor().z()) <= 128 * 128
                    && (!(packet instanceof DryBurstPacket) || player.connection.hasChannel(DryBurstPacket.TYPE)))
                PacketDistributor.sendToPlayer(player, packet);
    }

    private static CustomPacketPayload legacyGoldPacket(EffectSignal signal, net.minecraft.server.level.ServerPlayer player) {
        if (signal.semantic() == EffectSignal.Semantic.BLASTER_RICOCHET) return null;
        var fallback = new EffectSignal(signal.semantic(), signal.dimension(), signal.lifecycle(),
                signal.sequence(), signal.serverTick(), signal.seed(), signal.op(), signal.anchor(), signal.impact());
        if (signal.semantic() == EffectSignal.Semantic.BOMB_GLOVE_DRY_BURST) {
            return player.connection.hasChannel(DryBurstPacket.TYPE) ? new DryBurstPacket(fallback) : null;
        }
        return player.connection.hasChannel(Packet.TYPE) ? new Packet(fallback) : null;
    }

    static CustomPacketPayload ammoBreakPacket(EffectSignal signal, boolean ammoChannel, boolean legacyChannel) {
        if (ammoChannel) return new AmmoBreakPacket(signal);
        if (!legacyChannel) return null;
        return new Packet(new EffectSignal(EffectSignal.Semantic.CRATE_BREAK_WOOD, signal.dimension(),
                signal.lifecycle(), signal.sequence(), signal.serverTick(), signal.seed(), signal.op(), signal.anchor()));
    }
}
