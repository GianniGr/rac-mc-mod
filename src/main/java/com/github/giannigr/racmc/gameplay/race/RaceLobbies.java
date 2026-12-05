package com.github.giannigr.racmc.gameplay.race;

import static com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby.Status.*;

import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby.Host;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby.Mode;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby.Reply;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby.Status;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby.View;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Host-bound consent and the private controls for a forming Friends race. */
final class RaceLobbies implements RilgarRaceLobby.Backend {
    private static final long FORMING_TICKS = 20 * 60;

    private final RaceServer race;
    private final Map<ResourceKey<Level>, Lobby> forming = new HashMap<>();

    RaceLobbies(RaceServer race) {
        this.race = race;
    }

    boolean forming(RaceCourse course) {
        return forming.containsKey(course.level());
    }

    @Override
    public Reply inspect(ServerPlayer player, Host host) {
        var course = race.course(player);
        if (course == null || !RaceServer.eligible(player)) return denied(INVALID_HOST);
        if (race.occupied(course)) return denied(BUSY);
        var lobby = matching(player, host);
        if (lobby == null) return denied(STALE);
        controls(player, lobby);
        return reply(OPEN, lobby);
    }

    @Override
    public Reply open(ServerPlayer player, Host host, Mode mode) {
        var course = race.course(player);
        if (course == null || !RaceServer.canStage(player)) return denied(INVALID_HOST);
        if (race.occupied(course)) return denied(BUSY);
        if (!course.raceGeometryReady(player.serverLevel())) return denied(ORIGINAL_UNAVAILABLE);
        var lobby = forming.get(course.level());
        if (lobby != null) {
            if (mode != Mode.FRIENDS || matching(player, host) == null) return denied(BUSY);
            return inspect(player, host);
        }
        var id = UUID.randomUUID();
        if (mode == Mode.SOLO) return denied(admission(race.admit(course, id, List.of(player), host)));
        lobby = new Lobby(course, player, host, id);
        forming.put(course.level(), lobby);
        controls(player, lobby);
        return reply(OPEN, lobby);
    }

    @Override
    public Reply join(ServerPlayer player, Host host, UUID lobbyId) {
        var lobby = matching(player, host);
        if (lobby == null || !lobby.id.equals(lobbyId) || !RaceServer.canStage(player)) return denied(STALE);
        if (race.occupied(lobby.course)) return denied(BUSY);
        if (!lobby.players.contains(player)) {
            if (lobby.players.size() == lobby.capacity()) return reply(FULL, lobby);
            lobby.players.add(player);
            controls(lobby.owner, lobby);
        }
        controls(player, lobby);
        return reply(JOINED, lobby);
    }

    @Override
    public Reply start(ServerPlayer player, Host host, UUID lobbyId) {
        var lobby = matching(player, host);
        if (lobby == null || !lobby.id.equals(lobbyId)) return denied(STALE);
        if (lobby.owner != player) return reply(NOT_OWNER, lobby);
        if (lobby.players.size() < 2) return reply(NOT_ENOUGH_RIDERS, lobby);
        for (var rider : lobby.players) {
            if (!authenticated(rider) || !lobby.host.canInteract(rider)) return reply(UNSAFE, lobby);
        }
        var status = admission(race.admit(lobby.course, lobby.id, List.copyOf(lobby.players), lobby.host));
        if (status == STARTED) forming.remove(lobby.course.level(), lobby);
        return reply(status, lobby);
    }

    @Override
    public Reply leave(ServerPlayer player, Host host, UUID lobbyId) {
        var lobby = matching(player, host);
        if (lobby == null || !lobby.id.equals(lobbyId) || !lobby.players.contains(player)) return denied(STALE);
        if (race.occupied(lobby.course)) return denied(BUSY);
        remove(lobby, player);
        player.sendSystemMessage(Component.translatable("command.racmc.rilgar.lobby.left"));
        return denied(LEFT);
    }

    Reply action(ServerPlayer player, UUID lobbyId, String action) {
        var lobby = forming.get(player.serverLevel().dimension());
        if (lobby == null || !lobby.id.equals(lobbyId)) return denied(STALE);
        return switch (action) {
            case "join" -> RilgarRaceLobby.join(player, lobby.host, lobbyId);
            case "start" -> RilgarRaceLobby.start(player, lobby.host, lobbyId);
            case "leave" -> RilgarRaceLobby.leave(player, lobby.host, lobbyId);
            default -> denied(STALE);
        };
    }

    void departed(ServerPlayer player) {
        for (var lobby : List.copyOf(forming.values())) {
            if (lobby.players.contains(player)) remove(lobby, player);
        }
    }

    void tick() {
        for (var lobby : List.copyOf(forming.values())) {
            if (lobby.expired()) close(lobby);
        }
    }

    void close() {
        forming.clear();
    }

    @Nullable
    private Lobby matching(ServerPlayer player, Host host) {
        var lobby = forming.get(player.serverLevel().dimension());
        if (lobby == null) return null;
        if (lobby.expired()) {
            close(lobby);
            return null;
        }
        return lobby.level == player.serverLevel() && lobby.hostId.equals(host.id())
                && lobby.host.canInteract(player) ? lobby : null;
    }

    private void remove(Lobby lobby, ServerPlayer player) {
        if (lobby.owner == player) close(lobby);
        else {
            lobby.players.remove(player);
            controls(lobby.owner, lobby);
        }
    }

    private void close(Lobby lobby) {
        if (!forming.remove(lobby.course.level(), lobby)) return;
        for (var rider : lobby.players) {
            if (authenticated(rider)) rider.sendSystemMessage(Component.translatable("command.racmc.rilgar.lobby.closed"));
        }
    }

    private static void controls(ServerPlayer player, Lobby lobby) {
        if (!authenticated(player) || !lobby.host.canInteract(player)) return;
        var message = Component.translatable("command.racmc.rilgar.lobby.forming",
                lobby.owner.getDisplayName(), lobby.players.size(), lobby.capacity());
        if (lobby.players.contains(player)) {
            if (player == lobby.owner && lobby.players.size() >= 2) message.append(button(lobby, "start"));
            message.append(button(lobby, "leave"));
        } else if (lobby.players.size() < lobby.capacity()) {
            message.append(button(lobby, "join"));
        }
        player.sendSystemMessage(message);
    }

    private static Component button(Lobby lobby, String verb) {
        return Component.translatable("command.racmc.rilgar.lobby." + verb + "_button")
                .withStyle(style -> style.withUnderlined(true).withClickEvent(
                        new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/racmc_rilgar lobby " + verb + " " + lobby.id)));
    }

    private static boolean authenticated(ServerPlayer player) {
        return player.server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private static Status admission(RaceServer.Start result) {
        return switch (result) {
            case STARTED -> STARTED;
            case BUSY -> BUSY;
            case MOUNT_DENIED -> MOUNT_DENIED;
            case ORIGINAL_UNAVAILABLE -> ORIGINAL_UNAVAILABLE;
            default -> UNSAFE;
        };
    }

    private static Reply denied(Status status) {
        return new Reply(status, null);
    }

    private static Reply reply(Status status, Lobby lobby) {
        return new Reply(status, new View(lobby.id, Mode.FRIENDS, lobby.owner.getUUID(),
                lobby.players.stream().map(ServerPlayer::getUUID).toList(), lobby.capacity()));
    }

    private static final class Lobby {
        final RaceCourse course;
        final ServerLevel level;
        final ServerPlayer owner;
        final Host host;
        final UUID id;
        final UUID hostId;
        final long deadline;
        final List<ServerPlayer> players = new ArrayList<>();

        Lobby(RaceCourse course, ServerPlayer owner, Host host, UUID id) {
            this.course = course;
            this.owner = owner;
            this.host = host;
            this.id = id;
            hostId = host.id();
            level = owner.serverLevel();
            deadline = level.getGameTime() + FORMING_TICKS;
            players.add(owner);
        }

        boolean expired() { return level.getGameTime() >= deadline; }
        int capacity() { return course.grid().size(); }
    }
}
