package com.github.giannigr.racmc.presentation.client.helga;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.content.helga.Helga;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Decision;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Offer;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Result;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** An offer can open only after local use of the exact tracked Helga. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class HelgaSaleClient implements HelgaSaleNetwork.ClientSink {
    private static final long OPEN_WINDOW = TimeUnit.SECONDS.toNanos(5);
    private static Intent expected;

    private record Scope(LocalPlayer player, ClientLevel level, ClientPacketListener connection, Helga actor) {
        boolean current(Minecraft game) {
            return game.player == player && game.level == level && game.getConnection() == connection
                    && connection.getConnection().isConnected()
                    && player.isAlive() && !player.isRemoved() && player.containerMenu == player.inventoryMenu
                    && game.gameMode != null && Helga.permitsSale(game.gameMode.getPlayerMode())
                    && actor.isAlive() && level.getEntity(actor.getId()) == actor;
        }

        boolean matches(Offer offer) {
            return actor.getId() == offer.actorId() && actor.getUUID().equals(offer.actorUuid());
        }
    }

    private record Intent(Scope scope, long started) {
        boolean current(Minecraft game) {
            return game.screen == null && System.nanoTime() - started < OPEN_WINDOW && scope.current(game);
        }
    }

    private HelgaSaleClient() {}

    @SubscribeEvent public static void onUse(PlayerInteractEvent.EntityInteract event) {
        if (!event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getTarget() instanceof Helga actor)) return;
        var game = Minecraft.getInstance();
        var connection = game.getConnection();
        if (event.isCanceled() || game.screen != null || game.player == null || event.getEntity() != game.player || game.level == null
                || connection == null || !connection.hasChannel(Decision.TYPE) || !connection.hasChannel(Offer.TYPE)
                || !connection.hasChannel(Result.TYPE)) return;
        var scope = new Scope(game.player, game.level, connection, actor);
        if (scope.current(game)) expected = new Intent(scope, System.nanoTime());
    }

    @Override public void offer(Offer offer) {
        var game = Minecraft.getInstance();
        if (game.screen instanceof HelgaSaleScreen review && review.matches(offer.token())) return;
        var intent = expected;
        if (intent == null || !intent.current(game) || !intent.scope().matches(offer)) {
            send(game.getConnection(), new Decision(offer.token(), false));
            return;
        }
        expected = null;
        var scope = intent.scope();
        var review = new HelgaSaleScreen(offer, () -> scope.current(game), scope.level()::getGameTime,
                decision -> send(scope.connection(), decision));
        game.setScreen(review);
        if (game.screen != review) send(scope.connection(), new Decision(offer.token(), false));
    }

    @Override public void result(Result result) {
        if (Minecraft.getInstance().screen instanceof HelgaSaleScreen review) review.result(result);
    }

    @SubscribeEvent public static void onTick(ClientTickEvent.Post event) {
        if (expected != null && !expected.current(Minecraft.getInstance())) expected = null;
    }

    @SubscribeEvent public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        expected = null;
        var game = Minecraft.getInstance();
        if (game.screen instanceof HelgaSaleScreen) game.setScreen(null);
    }

    private static void send(ClientPacketListener connection, Decision decision) {
        if (connection == null || connection != Minecraft.getInstance().getConnection()
                || !connection.getConnection().isConnected() || !connection.hasChannel(Decision.TYPE)) return;
        try {
            PacketDistributor.sendToServer(decision);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.warn("Helga sale decision could not be sent", failure);
        }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {}

        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> HelgaSaleNetwork.client(new HelgaSaleClient()));
        }
    }
}
