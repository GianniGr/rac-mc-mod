package com.github.giannigr.racmc.gameplay.race;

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
    private static BiConsumer<Player, RaceScene> publicReceiver = (player, scene) -> {};

    private RaceNetwork() {}

    public static void installClient(BiConsumer<Player, RaceView> listener, BiConsumer<Player, RaceScene> observer) {
        receiver = listener;
        publicReceiver = observer;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional()
                .playToClient(Frame.TYPE, Frame.CODEC, (frame, context) -> {
                    if (context.connection().isConnected()) receiver.accept(context.player(), frame.view);
                })
                .playToClient(Scene.TYPE, Scene.CODEC, (scene, context) -> {
                    if (context.connection().isConnected()) publicReceiver.accept(context.player(), scene.view);
                });
    }

    static void send(ServerPlayer player, RaceView view) {
        if (player.connection != null && player.connection.isAcceptingMessages()
                && player.connection.hasChannel(Frame.TYPE)) {
            PacketDistributor.sendToPlayer(player, new Frame(view));
        }
    }

    static void sendPublic(ServerPlayer player, RaceScene scene) {
        if (player.connection != null && player.connection.isAcceptingMessages()
                && player.connection.hasChannel(Scene.TYPE)) {
            PacketDistributor.sendToPlayer(player, new Scene(scene));
        }
    }

    record Frame(RaceView view) implements CustomPacketPayload {
        static final Type<Frame> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID,
                "race_view_v2"));
        static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.ofMember(Frame::write, Frame::read);

        @Override public Type<Frame> type() { return TYPE; }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeResourceLocation(view.dimension());
            buf.writeUUID(view.raceId());
            buf.writeEnum(view.phase());
            buf.writeVarInt(view.milliseconds());
            buf.writeVarInt(view.lap());
            buf.writeVarInt(view.laps());
            buf.writeVarInt(view.place());
            buf.writeVarInt(view.field());
            buf.writeVarInt(view.countdown());
            buf.writeEnum(view.warning());
            buf.writeEnum(view.prize());
            buf.writeVarInt(view.bolts());
            buf.writeBoolean(view.hostOrigin());
        }

        private static Frame read(RegistryFriendlyByteBuf buf) {
            var dimension = buf.readResourceLocation();
            var raceId = buf.readUUID();
            var phase = buf.readEnum(RaceView.Phase.class);
            int milliseconds = buf.readVarInt(), lap = buf.readVarInt(), laps = buf.readVarInt();
            int place = buf.readVarInt(), field = buf.readVarInt(), countdown = buf.readVarInt();
            var warning = buf.readEnum(RaceView.Warning.class);
            var prize = buf.readEnum(RaceView.Prize.class);
            return new Frame(new RaceView(dimension, raceId, phase, milliseconds, lap, laps, place, field, countdown,
                    warning, prize, buf.readVarInt(), buf.readBoolean()));
        }
    }

    record Scene(RaceScene view) implements CustomPacketPayload {
        static final Type<Scene> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID,
                "race_scene"));
        static final StreamCodec<RegistryFriendlyByteBuf, Scene> CODEC = StreamCodec.ofMember(Scene::write, Scene::read);

        @Override public Type<Scene> type() { return TYPE; }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeResourceLocation(view.dimension());
            buf.writeUUID(view.raceId());
            buf.writeVarLong(view.sequence());
            buf.writeVarLong(view.gameTick());
            buf.writeVarInt(view.elapsedTicks());
            buf.writeVarInt(view.racers().size());
            for (var racer : view.racers()) {
                buf.writeVarInt(racer.slot());
                buf.writeVarInt(racer.boardId());
                buf.writeDouble(racer.feet().x);
                buf.writeDouble(racer.feet().y);
                buf.writeDouble(racer.feet().z);
                buf.writeFloat(racer.yaw());
            }
        }

        private static Scene read(RegistryFriendlyByteBuf buf) {
            var dimension = buf.readResourceLocation();
            var raceId = buf.readUUID();
            long sequence = buf.readVarLong();
            long gameTick = buf.readVarLong();
            int elapsed = buf.readVarInt();
            int count = buf.readVarInt();
            if (count < 0 || count > RaceScene.GRID_SIZE) throw new IllegalArgumentException("Invalid racer count");
            var racers = new ArrayList<RaceScene.Racer>(count);
            for (int i = 0; i < count; i++) {
                racers.add(new RaceScene.Racer(buf.readVarInt(), buf.readVarInt(),
                        new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readFloat()));
            }
            return new Scene(new RaceScene(dimension, raceId, sequence, gameTick, elapsed, racers));
        }
    }
}
