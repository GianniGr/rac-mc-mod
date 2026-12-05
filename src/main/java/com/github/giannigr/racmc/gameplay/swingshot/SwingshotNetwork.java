package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class SwingshotNetwork {
    public static final int FORWARD = 1;
    public static final int BACK = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;

    /** Refreshes or cancels an existing native Use hold; contains no aim or motion coordinates. */
    public record Held(InteractionHand hand, int directions, boolean cancel) implements CustomPacketPayload {
        public static final Type<Held> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "swingshot_held"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Held> CODEC = StreamCodec.of(
                (buffer, held) -> buffer.writeEnum(held.hand).writeByte(held.directions).writeBoolean(held.cancel),
                buffer -> new Held(buffer.readEnum(InteractionHand.class), buffer.readUnsignedByte(), buffer.readBoolean()));

        public Held {
            if ((directions & ~(FORWARD | BACK | LEFT | RIGHT)) != 0 || cancel && directions != 0) {
                throw new IllegalArgumentException("Invalid Swingshot input");
            }
        }

        @Override
        public Type<Held> type() {
            return TYPE;
        }
    }

    private static Consumer<SwingshotFrame> frames = frame -> {};
    private static Predicate<Player> clientTravel = player -> false;

    private SwingshotNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("swingshot-1").optional();
        registrar.playToServer(Held.TYPE, Held.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) SwingshotServer.held(player, packet);
        });
        registrar.playToClient(SwingshotFrame.TYPE, SwingshotFrame.CODEC,
                (packet, context) -> frames.accept(packet));
    }

    public static void installClient(Consumer<SwingshotFrame> receiver, Predicate<Player> travel) {
        frames = Objects.requireNonNull(receiver);
        clientTravel = Objects.requireNonNull(travel);
    }

    public static boolean ownsClientTravel(Player player) {
        return clientTravel.test(player);
    }

    static boolean supported(ServerPlayer player) {
        return player.connection != null && player.connection.isAcceptingMessages()
                && player.connection.hasChannel(Held.TYPE) && player.connection.hasChannel(SwingshotFrame.TYPE);
    }

    static void send(ServerPlayer observer, SwingshotFrame frame) {
        if (observer.connection != null && observer.connection.isAcceptingMessages()
                && observer.connection.hasChannel(SwingshotFrame.TYPE)) {
            PacketDistributor.sendToPlayer(observer, frame);
        }
    }

}
