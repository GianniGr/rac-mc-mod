package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Lift;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Phase;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Accepted task state and a single recipient's checked carry; no asset or geometry data. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class RilgarLiftNetwork {
    private static volatile BiConsumer<Player, Snapshot> receiver;
    private static volatile BiConsumer<Player, Baseline> baselineReceiver;
    private static volatile BiConsumer<Player, Cancellation> cancellationReceiver;

    private RilgarLiftNetwork() {}

    public record Row(long revision, State task) {
        public Row {
            if (revision < 0 || task == null) throw new IllegalArgumentException("Invalid lift row");
        }
    }

    public record Snapshot(long generation, long watch, long update, List<Row> rows, long carrySequence,
                           Vec3 carry) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(id("rilgar_lift_snapshot"));
        static final StreamCodec<FriendlyByteBuf, Snapshot> CODEC = StreamCodec.of(
                RilgarLiftNetwork::write, RilgarLiftNetwork::read);

        public Snapshot {
            rows = List.copyOf(rows);
            if (generation <= 0 || watch <= 0 || update < 0 || rows.size() != Lift.values().length || carrySequence < 0
                    || !(carry.lengthSqr() <= 1) || (carrySequence == 0) != carry.equals(Vec3.ZERO)) {
                throw new IllegalArgumentException("Invalid lift snapshot");
            }
        }

        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public record Request(long generation, long watch, long rejectedCarry) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("rilgar_lift_request"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.generation);
            buf.writeVarLong(value.watch);
            buf.writeVarLong(value.rejectedCarry);
        }, buf -> new Request(buf.readVarLong(), buf.readVarLong(), buf.readVarLong()));

        public Request {
            if (!(generation == 0 && watch == 0 && rejectedCarry == 0)
                    && !(generation > 0 && watch > 0 && rejectedCarry > 0)) {
                throw new IllegalArgumentException("Invalid lift request");
            }
        }

        @Override public Type<Request> type() { return TYPE; }
    }

    /** Sent only after vanilla acknowledges the exact corrective rebase. */
    public record Baseline(Snapshot snapshot, long rejectedCarry, long retiredThrough) implements CustomPacketPayload {
        public static final Type<Baseline> TYPE = new Type<>(id("rilgar_lift_baseline"));
        static final StreamCodec<FriendlyByteBuf, Baseline> CODEC = StreamCodec.of((buf, value) -> {
            write(buf, value.snapshot);
            buf.writeVarLong(value.rejectedCarry);
            buf.writeVarLong(value.retiredThrough);
        }, buf -> new Baseline(read(buf), buf.readVarLong(), buf.readVarLong()));

        public Baseline {
            if (snapshot.carrySequence != 0 || rejectedCarry <= 0 || retiredThrough < rejectedCarry) {
                throw new IllegalArgumentException("Invalid lift baseline");
            }
        }

        @Override public Type<Baseline> type() { return TYPE; }
    }

    /** A different producer rejected the connection's head. This notice carries no lift or player pose. */
    public record Cancellation(long generation, long watch, long update, long cause, long retiredThrough)
            implements CustomPacketPayload {
        public static final Type<Cancellation> TYPE = new Type<>(id("rilgar_lift_cancel"));
        static final StreamCodec<FriendlyByteBuf, Cancellation> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.generation);
            buf.writeVarLong(value.watch);
            buf.writeVarLong(value.update);
            buf.writeVarLong(value.cause);
            buf.writeVarLong(value.retiredThrough);
        }, buf -> new Cancellation(buf.readVarLong(), buf.readVarLong(), buf.readVarLong(),
                buf.readVarLong(), buf.readVarLong()));

        public Cancellation {
            if (generation <= 0 || watch <= 0 || update < 0 || cause <= 0 || retiredThrough < cause) {
                throw new IllegalArgumentException("Invalid lift cancellation");
            }
        }

        @Override public Type<Cancellation> type() { return TYPE; }
    }

    public record Ack(long generation, long watch, long sequence) implements CustomPacketPayload {
        public static final Type<Ack> TYPE = new Type<>(id("rilgar_lift_ack"));
        static final StreamCodec<FriendlyByteBuf, Ack> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.generation);
            buf.writeVarLong(value.watch);
            buf.writeVarLong(value.sequence);
        }, buf -> new Ack(buf.readVarLong(), buf.readVarLong(), buf.readVarLong()));
        @Override public Type<Ack> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("rilgar-lift-2").optional();
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC, (packet, context) -> {
            var sink = receiver;
            if (sink != null) sink.accept(context.player(), packet);
        });
        registrar.playToClient(Baseline.TYPE, Baseline.CODEC, (packet, context) -> {
            var sink = baselineReceiver;
            if (sink != null) sink.accept(context.player(), packet);
        });
        registrar.playToClient(Cancellation.TYPE, Cancellation.CODEC, (packet, context) -> {
            var sink = cancellationReceiver;
            if (sink != null) sink.accept(context.player(), packet);
        });
        registrar.playToServer(Request.TYPE, Request.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) RilgarLiftDistrict.request(player, packet);
        });
        registrar.playToServer(Ack.TYPE, Ack.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) RilgarLiftDistrict.acknowledge(player, packet);
        });
    }

    public static void receiver(BiConsumer<Player, Snapshot> sink, BiConsumer<Player, Baseline> reset,
                                BiConsumer<Player, Cancellation> cancel) {
        receiver = sink;
        baselineReceiver = reset;
        cancellationReceiver = cancel;
    }

    private static void write(FriendlyByteBuf buf, Snapshot snapshot) {
        buf.writeVarLong(snapshot.generation);
        buf.writeVarLong(snapshot.watch);
        buf.writeVarLong(snapshot.update);
        for (var row : snapshot.rows) {
            var state = row.task;
            buf.writeVarLong(row.revision);
            buf.writeByte(state.phase().ordinal());
            buf.writeByte((state.up() ? 1 : 0) | (state.cutaway() ? 2 : 0));
            buf.writeFloat(state.progress());
            buf.writeFloat(state.velocity());
            buf.writeFloat(state.fade());
            buf.writeByte(state.timer());
        }
        buf.writeVarLong(snapshot.carrySequence);
        if (snapshot.carrySequence != 0) buf.writeVec3(snapshot.carry);
    }

    private static Snapshot read(FriendlyByteBuf buf) {
        try {
            long generation = buf.readVarLong();
            long watch = buf.readVarLong();
            long update = buf.readVarLong();
            var rows = new ArrayList<Row>(Lift.values().length);
            for (var ignored : Lift.values()) {
                long revision = buf.readVarLong();
                int phase = buf.readUnsignedByte(), flags = buf.readUnsignedByte();
                if (phase >= Phase.values().length || flags > 3) throw new DecoderException("Invalid lift task flags");
                rows.add(new Row(revision, new State(Phase.values()[phase], (flags & 1) != 0, (flags & 2) != 0,
                        buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readUnsignedByte())));
            }
            long sequence = buf.readVarLong();
            return new Snapshot(generation, watch, update, rows, sequence, sequence == 0 ? Vec3.ZERO : buf.readVec3());
        } catch (IllegalArgumentException invalid) {
            throw new DecoderException("Invalid Rilgar lift state", invalid);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
