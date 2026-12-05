package com.github.giannigr.racmc.presentation.client.shifty;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Action;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Command;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Opened;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Reply;
import com.github.giannigr.racmc.content.shifty.ShiftySalesman;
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

/** Match an accepted server open to this buyer's real use of the exact tracked actor. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1ShiftyClient implements ShiftySaleNetwork.ClientSink {
    private static final long OPEN_WINDOW = TimeUnit.SECONDS.toNanos(5);
    private static Expected expected;

    private record Scope(LocalPlayer player, ClientLevel level, ClientPacketListener connection,
                         ShiftySalesman actor) {
        boolean current(Minecraft game) {
            return game.player == player && game.level == level && game.getConnection() == connection
                    && connection.getConnection().isConnected()
                    && player.isAlive() && !player.isRemoved() && player.containerMenu == player.inventoryMenu
                    && game.gameMode != null && ShiftySalesman.permitsSale(game.gameMode.getPlayerMode())
                    && !actor.isRemoved() && level.getEntity(actor.getId()) == actor;
        }

        boolean matches(Opened packet) {
            return actor.getId() == packet.entityId() && actor.getUUID().equals(packet.entityUuid());
        }
    }

    private record Expected(Scope scope, long started) {
        boolean current(Minecraft game) {
            return game.screen == null && System.nanoTime() - started < OPEN_WINDOW && scope.current(game);
        }
    }

    private Rac1ShiftyClient() {}

    @SubscribeEvent
    public static void onUse(PlayerInteractEvent.EntityInteract event) {
        if (!event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getTarget() instanceof ShiftySalesman actor)) return;
        Minecraft game = Minecraft.getInstance();
        if (game.screen != null || game.player == null || event.getEntity() != game.player
                || game.level == null || !supportsSale(game.getConnection())) return;
        var scope = new Scope(game.player, game.level, game.getConnection(), actor);
        if (scope.current(game)) expected = new Expected(scope, System.nanoTime());
    }

    @Override public void opened(Opened packet) {
        Minecraft game = Minecraft.getInstance();
        if (game.screen instanceof Rac1ShiftyScreen screen && screen.token().equals(packet.token())) return;
        var intent = expected;
        if (intent == null || !intent.current(game) || !intent.scope().matches(packet)) {
            send(game.getConnection(), new Command(packet.token(), 1, Action.CLOSE, null));
            return;
        }
        expected = null;
        var scope = intent.scope();
        var screen = new Rac1ShiftyScreen(packet.token(), () -> scope.current(game),
                scope.level()::getGameTime, command -> send(scope.connection(), command));
        game.setScreen(screen);
        if (game.screen == screen) screen.requestQuote();
        else send(scope.connection(), new Command(packet.token(), 1, Action.CLOSE, null));
    }

    @Override public void reply(Reply packet) {
        Minecraft game = Minecraft.getInstance();
        if (game.screen instanceof Rac1ShiftyScreen screen) screen.reply(packet);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (expected != null && !expected.current(Minecraft.getInstance())) expected = null;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        expected = null;
        Minecraft game = Minecraft.getInstance();
        if (game.screen instanceof Rac1ShiftyScreen) game.setScreen(null);
    }

    private static boolean supportsSale(ClientPacketListener connection) {
        return connection != null && connection.hasChannel(Command.TYPE)
                && connection.hasChannel(Opened.TYPE) && connection.hasChannel(Reply.TYPE);
    }

    private static void send(ClientPacketListener connection, Command command) {
        if (connection == null || connection != Minecraft.getInstance().getConnection()
                || !connection.getConnection().isConnected() || !connection.hasChannel(Command.TYPE)) return;
        try {
            PacketDistributor.sendToServer(command);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.warn("Shifty conversation command could not be sent", failure);
        }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {}

        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> ShiftySaleNetwork.client(new Rac1ShiftyClient()));
        }
    }
}
