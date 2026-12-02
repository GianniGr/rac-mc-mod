package com.github.giannigr.racmc.race;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.ArrayList;
import java.util.function.BiConsumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class RaceNetwork {
    private static BiConsumer<Player, RaceView> receiver = (player, view) -> {};

    private RaceNetwork() {}

    public static void installClient(BiConsumer<Player, RaceView> listener) {
        receiver = listener;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(Frame.TYPE, Frame.CODEC, (frame, context) -> {
            if (context.connection().isConnected()) receiver.accept(context.player(), frame.view);
        });
    }

    static void send(ServerPlayer player, RaceView view) {
        if (player.connection != null && player.connection.isAcceptingMessages()
                && player.connection.hasChannel(Frame.TYPE)) {
            PacketDistributor.sendToPlayer(player, new Frame(view));
        }
    }

    record Frame(RaceView view) implements CustomPacketPayload {
        static final Type<Frame> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID,
                "race_view"));
        static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.ofMember(Frame::write, Frame::read);

        @Override public Type<Frame> type() { return TYPE; }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeResourceLocation(view.dimension());
            buf.writeEnum(view.phase());
            buf.writeVarInt(view.milliseconds());
            buf.writeVarInt(view.lap());
            buf.writeVarInt(view.laps());
            buf.writeVarInt(view.place());
            buf.writeVarInt(view.field());
            buf.writeVarInt(view.countdown());
            buf.writeEnum(view.warning());
            buf.writeVarInt(view.rivals().size());
            for (RaceView.Rival rival : view.rivals()) {
                buf.writeVarInt(rival.number());
                buf.writeDouble(rival.feet().x);
                buf.writeDouble(rival.feet().y);
                buf.writeDouble(rival.feet().z);
                buf.writeFloat(rival.yaw());
                buf.writeBoolean(rival.boosting());
            }
        }

        private static Frame read(RegistryFriendlyByteBuf buf) {
            var dimension = buf.readResourceLocation();
            var phase = buf.readEnum(RaceView.Phase.class);
            int milliseconds = buf.readVarInt(), lap = buf.readVarInt(), laps = buf.readVarInt();
            int place = buf.readVarInt(), field = buf.readVarInt(), countdown = buf.readVarInt();
            var warning = buf.readEnum(RaceView.Warning.class);
            int count = buf.readVarInt();
            if (count < 0 || count > 16) throw new IllegalArgumentException("Invalid race presentation count");
            var rivals = new ArrayList<RaceView.Rival>(count);
            for (int i = 0; i < count; i++) {
                rivals.add(new RaceView.Rival(buf.readVarInt(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                        buf.readFloat(), buf.readBoolean()));
            }
            return new Frame(new RaceView(dimension, phase, milliseconds, lap, laps, place, field, countdown,
                    warning, rivals));
        }
    }
}
