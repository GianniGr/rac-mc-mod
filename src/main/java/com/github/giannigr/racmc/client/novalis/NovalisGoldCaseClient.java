package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.novalis.NovalisGoldCaseGeometry.Target;
import com.github.giannigr.racmc.novalis.NovalisGoldCaseNetwork;
import com.github.giannigr.racmc.novalis.NovalisGoldCaseNetwork.Decision;
import com.github.giannigr.racmc.novalis.NovalisGoldCaseNetwork.Offer;
import com.github.giannigr.racmc.novalis.NovalisGoldCaseNetwork.Result;
import com.github.giannigr.racmc.novalis.NovalisGoldRoom;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** Present only replies to this client's current, explicit native case use. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class NovalisGoldCaseClient implements NovalisGoldCaseNetwork.ClientSink {
    private static final long OPEN_WINDOW = TimeUnit.SECONDS.toNanos(5);
    private Expected expected;

    private record Scope(LocalPlayer player, ClientLevel level, ClientPacketListener connection) {
        boolean current(Minecraft game) {
            return game.player == player && game.level == level && game.getConnection() == connection
                    && connection.getConnection().isConnected() && level.dimension().equals(NovalisGoldRoom.LEVEL)
                    && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                    && player.containerMenu == player.inventoryMenu;
        }
    }

    private record Expected(Scope scope, Target target, long started) {
        boolean current(Minecraft game) {
            return game.screen == null && scope.current(game) && System.nanoTime() - started < OPEN_WINDOW;
        }

        boolean matches(Minecraft game, Offer offer) {
            return current(game) && target.weapon() == offer.weapon() && target.hit().getBlockPos().equals(offer.pos())
                    && scope.level().getGameTime() < offer.expiresAt();
        }
    }

    private NovalisGoldCaseClient() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            var client = new NovalisGoldCaseClient();
            NovalisGoldCaseNetwork.client(client);
            NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, client::tick);
        });
    }

    private void tick(ClientTickEvent.Post event) {
        if (expected != null && !expected.current(Minecraft.getInstance())) expected = null;
    }

    @Override
    public void used(Player player, Target target) {
        var game = Minecraft.getInstance();
        var connection = game.getConnection();
        if (game.screen != null || game.player == null || player != game.player || game.level == null
                || connection == null || !connection.hasChannel(Decision.TYPE)) return;
        var scope = new Scope(game.player, game.level, connection);
        if (scope.current(game)) expected = new Expected(scope, target, System.nanoTime());
    }

    @Override
    public void offer(Offer packet) {
        var game = Minecraft.getInstance();
        if (game.screen instanceof NovalisGoldCaseScreen screen && screen.matches(packet.quoteId())) return;
        var intent = expected;
        if (intent == null || !intent.matches(game, packet)) {
            send(game.getConnection(), new Decision(packet.quoteId(), packet.weapon(), false));
            return;
        }
        expected = null;
        var scope = intent.scope();
        var screen = new NovalisGoldCaseScreen(packet, () -> scope.current(game), scope.level()::getGameTime,
                decision -> send(scope.connection(), decision));
        game.setScreen(screen);
        if (game.screen != screen) send(scope.connection(), new Decision(packet.quoteId(), packet.weapon(), false));
    }

    @Override
    public void result(Result packet) {
        if (Minecraft.getInstance().screen instanceof NovalisGoldCaseScreen screen) screen.result(packet);
    }

    private static void send(ClientPacketListener connection, Decision decision) {
        if (connection == null || connection != Minecraft.getInstance().getConnection()
                || !connection.getConnection().isConnected() || !connection.hasChannel(Decision.TYPE)) return;
        try {
            PacketDistributor.sendToServer(decision);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.warn("Gold Weapons case decision could not be sent", failure);
        }
    }
}
