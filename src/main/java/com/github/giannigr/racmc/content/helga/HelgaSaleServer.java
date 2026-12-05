package com.github.giannigr.racmc.content.helga;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Decision;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Offer;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Result;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Status;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.gameplay.shop.Rac1HelgaSale;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Server-thread authority for one review per authenticated buyer. One token is both session and quote. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class HelgaSaleServer {
    public static final int OFFER_TICKS = 200;
    private static final int REOPEN_TICKS = 10;
    private static final Map<MinecraftServer, HelgaSaleServer> SERVERS = new IdentityHashMap<>();
    private static final Component GREETING = Component.translatable("message.racmc.helga.greeting");
    private static final Comparator<Session> VIEWER_ORDER =
            Comparator.comparingLong(Session::openedAt).thenComparingInt(session -> session.buyer().getId());

    private record Session(ServerPlayer buyer, Helga actor, ServerLevel level, long openedAt, Offer offer, long revision) {
        Status invalidity() {
            if (!available(buyer, actor, level)) return Status.INVALID_SESSION;
            long now = level.getGameTime();
            return now < openedAt || now >= offer.expiresAt() ? Status.EXPIRED : null;
        }
    }

    private final Map<UUID, Session> sessions = new HashMap<>();

    private HelgaSaleServer() {}

    static synchronized HelgaSaleServer get(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Helga sale requires the server thread");
        return SERVERS.computeIfAbsent(server, ignored -> new HelgaSaleServer());
    }

    boolean open(ServerPlayer buyer, Helga actor) {
        var level = buyer.serverLevel();
        if (!available(buyer, actor, level) || !HelgaSaleNetwork.supported(buyer)) return false;
        long now = level.getGameTime();
        var old = sessions.get(buyer.getUUID());
        if (old != null && old.actor() == actor && old.invalidity() == null && now - old.openedAt() < REOPEN_TICKS) {
            return false;
        }
        var assessment = Rac1HelgaSale.assess(buyer);
        var offer = new Offer(UUID.randomUUID(), actor.getId(), actor.getUUID(), Rac1HelgaSale.PRICE,
                Rac1HelgaSale.QUANTITY, now + OFFER_TICKS, assessment.status());
        sessions.put(buyer.getUUID(), new Session(buyer, actor, level, now, offer, assessment.revision()));
        if (old != null) {
            if (old.actor() != actor) refreshViewer(old.actor());
            notifyInvalid(old, Status.INVALID_SESSION);
        }
        refreshViewer(actor);
        buyer.stopUsingItem();
        buyer.sendSystemMessage(GREETING);
        HelgaSaleNetwork.send(buyer, offer);
        return true;
    }

    Status decide(ServerPlayer buyer, Decision decision) {
        var session = sessions.get(buyer.getUUID());
        if (session == null || session.buyer() != buyer || !session.offer().token().equals(decision.token())) {
            return Status.INVALID_SESSION;
        }
        var invalidity = session.invalidity();
        // Consume before any inventory/balance operation, including upon a rejected confirmation.
        remove(session);
        if (invalidity != null) return invalidity;
        if (!decision.confirm()) return Status.CANCELLED;
        if (session.offer().status() != Status.OFFERED) return session.offer().status();
        return Rac1HelgaSale.confirm(buyer, session.revision());
    }

    private static boolean available(ServerPlayer buyer, Helga actor, ServerLevel level) {
        return buyer.serverLevel() == level && buyer.isAlive() && !buyer.isRemoved() && !buyer.hasDisconnected()
                && buyer.connection != null && buyer.connection.isAcceptingMessages()
                && level.getServer().getPlayerList().getPlayer(buyer.getUUID()) == buyer
                && Helga.permitsSale(buyer.gameMode.getGameModeForPlayer())
                && buyer.containerMenu == buyer.inventoryMenu
                && actor.getType() == RacMcEntities.HELGA.get() && actor.level() == level && actor.isAlive()
                && level.hasChunkAt(actor.blockPosition()) && level.mayInteract(buyer, actor.blockPosition())
                && level.getEntity(actor.getId()) == actor && level.getEntity(actor.getUUID()) == actor
                && buyer.canInteractWithEntity(actor, 0) && buyer.hasLineOfSight(actor);
    }

    private void refreshViewer(Helga actor) {
        // A shared pose follows the first active buyer; each buyer still has an independent offer.
        actor.watch(sessions.values().stream().filter(session -> session.actor() == actor && session.invalidity() == null)
                .min(VIEWER_ORDER).map(Session::buyer).orElse(null));
    }

    private void remove(Session session) {
        sessions.remove(session.buyer().getUUID(), session);
        refreshViewer(session.actor());
    }

    private static void notifyInvalid(Session session, Status status) {
        HelgaSaleNetwork.send(session.buyer(), new Result(session.offer().token(), status));
    }

    private void tick() {
        for (var iterator = sessions.values().iterator(); iterator.hasNext();) {
            var session = iterator.next();
            var status = session.invalidity();
            if (status != null) {
                iterator.remove();
                refreshViewer(session.actor());
                notifyInvalid(session, status);
            }
        }
    }

    private static synchronized HelgaSaleServer existing(MinecraftServer server) { return SERVERS.get(server); }

    private static void invalidate(ServerPlayer player, boolean notify) {
        var service = existing(player.server);
        if (service == null) return;
        var session = service.sessions.get(player.getUUID());
        if (session == null || session.buyer() != player) return;
        service.remove(session);
        if (notify) notifyInvalid(session, Status.INVALID_SESSION);
    }

    @SubscribeEvent public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player, false);
    }

    @SubscribeEvent public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player, true);
    }

    @SubscribeEvent public static void onTick(ServerTickEvent.Post event) {
        var service = existing(event.getServer());
        if (service != null) service.tick();
    }

    @SubscribeEvent public static synchronized void onStopped(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
    }
}
