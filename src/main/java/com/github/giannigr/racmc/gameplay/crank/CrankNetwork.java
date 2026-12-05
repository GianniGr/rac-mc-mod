package com.github.giannigr.racmc.gameplay.crank;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class CrankNetwork {
    private static Consumer<CrankSnapshot> frames = frame -> {};
    private static Supplier<CrankRequest> attack = () -> null;
    private static Predicate<Player> clientTravel = player -> false;

    private CrankNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("crank-1").optional();
        registrar.playToServer(CrankRequest.TYPE, CrankRequest.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) receive(player, packet);
        });
        registrar.playToClient(CrankSnapshot.TYPE, CrankSnapshot.CODEC, (packet, context) -> frames.accept(packet));
    }

    public static void installClient(Consumer<CrankSnapshot> receiver, Supplier<CrankRequest> attackRequestFactory) {
        frames = Objects.requireNonNull(receiver);
        attack = Objects.requireNonNull(attackRequestFactory);
    }

    public static void installClientTravel(Predicate<Player> travel) {
        clientTravel = Objects.requireNonNull(travel);
    }

    public static boolean ownsClientTravel(Player player) {
        return clientTravel.test(player);
    }

    public static CrankRequest attackRequest() {
        return attack.get();
    }

    static void receive(ServerPlayer player, CrankRequest request) {
        if (supported(player)) CrankServer.request(player, request);
    }

    static boolean supported(ServerPlayer player) {
        return player.connection != null && player.connection.isAcceptingMessages()
                && player.connection.hasChannel(CrankRequest.TYPE) && player.connection.hasChannel(CrankSnapshot.TYPE);
    }

    static void send(ServerPlayer observer, CrankSnapshot frame) {
        if (supported(observer)) PacketDistributor.sendToPlayer(observer, frame);
    }
}
