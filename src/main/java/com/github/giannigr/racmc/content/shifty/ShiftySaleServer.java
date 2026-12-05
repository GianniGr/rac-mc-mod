package com.github.giannigr.racmc.content.shifty;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Command;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Opened;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Quote;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Reply;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Status;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShiftySale;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Private, server-thread conversation and single-use quote lifetime. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class ShiftySaleServer {
    public static final int SESSION_TICKS = 1200;
    private static final int REOPEN_TICKS = 10;
    private static final Map<MinecraftServer, ShiftySaleServer> SERVERS = new IdentityHashMap<>();
    private static final Comparator<Session> VIEWER_ORDER =
            Comparator.comparingLong((Session session) -> session.openedAt).thenComparingInt(session -> session.buyer.getId());

    private record Pending(Quote quote, long revision) {}

    private static final class Session {
        final UUID token = UUID.randomUUID();
        final ServerPlayer buyer;
        final ShiftySalesman actor;
        final ServerLevel level;
        final long openedAt;
        long nextSequence = 1;
        Pending pending;

        Session(ServerPlayer buyer, ShiftySalesman actor, long openedAt) {
            this.buyer = buyer;
            this.actor = actor;
            this.level = buyer.serverLevel();
            this.openedAt = openedAt;
        }
    }

    private final MinecraftServer server;
    private final Map<UUID, Session> sessions = new HashMap<>();

    private ShiftySaleServer(MinecraftServer server) { this.server = server; }

    static synchronized ShiftySaleServer get(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Shifty sale access off the server thread");
        return SERVERS.computeIfAbsent(server, ShiftySaleServer::new);
    }

    boolean open(ServerPlayer buyer, ShiftySalesman actor) {
        var level = buyer.serverLevel();
        if (buyer.server != server || !ShiftySaleNetwork.supported(buyer) || !available(buyer, actor, level)) return false;
        long now = now();
        var existing = sessions.get(buyer.getUUID());
        if (existing != null && valid(existing, now) && now - existing.openedAt < REOPEN_TICKS) return false;
        var session = new Session(buyer, actor, now);
        sessions.put(buyer.getUUID(), session);
        if (existing != null) {
            if (existing.actor != actor) refreshActor(existing.actor);
            sendClosed(existing);
        }
        refreshActor(actor);
        buyer.stopUsingItem();
        ShiftySaleNetwork.send(buyer, new Opened(session.token, actor.getId(), actor.getUUID()));
        return true;
    }

    Reply handle(ServerPlayer buyer, Command command) {
        var session = sessions.get(buyer.getUUID());
        if (session == null || session.buyer != buyer || !session.token.equals(command.token())) {
            return reply(command, Status.INVALID_SESSION);
        }
        long now = now();
        if (!valid(session, now)) {
            remove(session);
            return reply(command, Status.INVALID_SESSION);
        }
        if (command.sequence() != session.nextSequence) return reply(command, Status.STALE_REQUEST);
        session.nextSequence++;
        return switch (command.action()) {
            case QUOTE -> quote(session, command, now);
            case CONFIRM, CANCEL_QUOTE -> resolve(session, command, now);
            case CLOSE -> {
                remove(session);
                yield reply(command, Status.CLOSED);
            }
        };
    }

    private static Reply quote(Session session, Command command, long now) {
        session.pending = null;
        var assessment = Rac1ShiftySale.assess(session.buyer);
        if (assessment.status() != Status.QUOTED) return reply(command, assessment.status());
        var quote = new Quote(UUID.randomUUID(), Rac1ShiftySale.PRICE, Rac1ShiftySale.ROUNDS,
                Math.min(now + ShiftySaleNetwork.QUOTE_TICKS, session.openedAt + SESSION_TICKS));
        session.pending = new Pending(quote, assessment.revision());
        return new Reply(command.token(), command.sequence(), Status.QUOTED, quote);
    }

    private static Reply resolve(Session session, Command command, long now) {
        var pending = session.pending;
        if (pending == null || !pending.quote.id().equals(command.quoteId()) || now >= pending.quote.expiresAtGameTick()) {
            return reply(command, Status.STALE_QUOTE);
        }
        session.pending = null; // Consume before checking stock/balance, even on a failed confirmation.
        if (command.action() == ShiftySaleNetwork.Action.CANCEL_QUOTE) return reply(command, Status.CANCELLED);
        var status = Rac1ShiftySale.confirm(session.buyer, pending.revision);
        return status == Status.PURCHASED
                ? new Reply(command.token(), command.sequence(), status, pending.quote) : reply(command, status);
    }

    private static boolean available(ServerPlayer buyer, ShiftySalesman actor, ServerLevel level) {
        return buyer.serverLevel() == level && buyer.isAlive() && !buyer.isRemoved() && !buyer.hasDisconnected()
                && buyer.connection != null && buyer.connection.isAcceptingMessages()
                && level.getServer().getPlayerList().getPlayer(buyer.getUUID()) == buyer
                && ShiftySalesman.permitsSale(buyer.gameMode.getGameModeForPlayer()) && buyer.containerMenu == buyer.inventoryMenu
                && actor.level() == level && !actor.isRemoved() && level.hasChunkAt(actor.blockPosition())
                && level.getEntity(actor.getUUID()) == actor && level.getEntity(actor.getId()) == actor
                && buyer.canInteractWithEntity(actor, 0) && buyer.hasLineOfSight(actor);
    }

    private static boolean valid(Session session, long now) {
        return now >= session.openedAt && now - session.openedAt < SESSION_TICKS
                && available(session.buyer, session.actor, session.level);
    }

    private void tick() {
        long now = now();
        var invalid = sessions.values().stream().filter(session -> !valid(session, now)).toList();
        for (var session : invalid) {
            remove(session);
            sendClosed(session);
        }
    }

    private void remove(Session session) {
        sessions.remove(session.buyer.getUUID(), session);
        refreshActor(session.actor);
    }

    private void refreshActor(ShiftySalesman actor) {
        long now = now();
        // A shared pose follows the first active viewer; concurrent buyers still have private sale state.
        var target = sessions.values().stream().filter(session -> session.actor == actor && valid(session, now))
                .min(VIEWER_ORDER).map(session -> session.buyer).orElse(null);
        actor.setConversationTarget(target);
    }

    private long now() { return server.overworld().getGameTime(); }

    private static Reply reply(Command command, Status status) {
        return new Reply(command.token(), command.sequence(), status, null);
    }

    private static void sendClosed(Session session) {
        ShiftySaleNetwork.send(session.buyer, new Reply(session.token, 0, Status.INVALID_SESSION, null));
    }

    private static synchronized ShiftySaleServer existing(MinecraftServer server) { return SERVERS.get(server); }

    private static void invalidate(ServerPlayer player, boolean notify) {
        var service = existing(player.server);
        if (service == null) return;
        var session = service.sessions.get(player.getUUID());
        if (session == null || session.buyer != player) return;
        service.remove(session);
        if (notify) sendClosed(session);
    }

    @SubscribeEvent public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player, false);
    }

    @SubscribeEvent public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player, true);
    }

    @SubscribeEvent public static void onTick(ServerTickEvent.Post event) {
        var service = existing(event.getServer());
        if (service != null && !service.sessions.isEmpty()) service.tick();
    }

    @SubscribeEvent public static synchronized void onStopped(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
    }
}
