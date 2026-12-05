package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Positional receipt for one tracked cab and one recipient. Client replies cannot supply a pose. */
@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class RilgarTaxiRideNetwork {
    private RilgarTaxiRideNetwork() {}

    record Update(long generation, long watch, int entity, RilgarCabFrame frame, long predecessor,
                  long sequence, Vec3 carry) implements CustomPacketPayload {
        static final Type<Update> TYPE = new Type<>(id("rilgar_taxi_carry"));
        static final StreamCodec<FriendlyByteBuf, Update> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.generation);
            buf.writeVarLong(value.watch);
            buf.writeVarInt(value.entity);
            value.frame.write(buf);
            buf.writeVarLong(value.predecessor);
            buf.writeVarLong(value.sequence);
            if (value.sequence != 0) buf.writeVec3(value.carry);
        }, buf -> {
            long generation = buf.readVarLong(), watch = buf.readVarLong();
            int entity = buf.readVarInt();
            var frame = RilgarCabFrame.read(buf);
            long predecessor = buf.readVarLong(), sequence = buf.readVarLong();
            return new Update(generation, watch, entity, frame, predecessor, sequence,
                    sequence == 0 ? Vec3.ZERO : buf.readVec3());
        });

        Update {
            if (sequence < 0 || !validFields(generation, watch, entity, frame.revision(), predecessor, sequence == 0, carry)) {
                throw new IllegalArgumentException("Invalid standing taxi update");
            }
        }

        /** The recorder supplies the sequence after admission; all other wire fields can be checked up front. */
        static boolean validFields(long generation, long watch, int entity, long revision, long predecessor,
                                   boolean baseline, Vec3 carry) {
            return generation >= 0 && watch > 0 && entity > 0 && revision >= 0
                    && TaxiRoute.withinCarryReach(carry)
                    && baseline == carry.equals(Vec3.ZERO)
                    && (baseline ? predecessor == -1 : predecessor >= 0 && revision - 1 == predecessor);
        }

        @Override public Type<Update> type() { return TYPE; }
    }

    record Ack(long generation, long watch, long revision, long sequence, boolean accepted) implements CustomPacketPayload {
        static final Type<Ack> TYPE = new Type<>(id("rilgar_taxi_carry_ack"));
        static final StreamCodec<FriendlyByteBuf, Ack> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.generation);
            buf.writeVarLong(value.watch);
            buf.writeVarLong(value.revision);
            buf.writeVarLong(value.sequence);
            buf.writeBoolean(value.accepted);
        }, buf -> new Ack(buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readBoolean()));

        @Override public Type<Ack> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("rilgar-taxi-ride-1").optional();
        registrar.playToClient(Update.TYPE, Update.CODEC, (packet, context) ->
                RilgarStandingRide.receive(context.player(), packet));
        registrar.playToServer(Ack.TYPE, Ack.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) RilgarStandingRide.acknowledge(player, packet);
        });
    }

    static boolean available(ServerPlayer player) {
        var connection = player.connection;
        return connection != null && connection.isAcceptingMessages()
                && connection.hasChannel(Update.TYPE) && connection.hasChannel(Ack.TYPE);
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }
}
