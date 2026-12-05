package com.github.giannigr.racmc.gameplay.race;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Server-side contract for the authenticated Rilgar host interaction. */
public final class RilgarRaceLobby {
    public enum Mode { SOLO, FRIENDS }
    public enum Status {
        OPEN, JOINED, LEFT, STARTED, INVALID_HOST, STALE, BUSY, NOT_OWNER,
        NOT_ENOUGH_RIDERS, FULL, UNSAFE, MOUNT_DENIED, ORIGINAL_UNAVAILABLE
    }

    /**
     * The host implementation must check the live booth/actor, reach and access for the supplied
     * player, including the correct level. The ID identifies that server-owned host instance.
     */
    public interface Host {
        UUID id();
        boolean canInteract(ServerPlayer player);
        Optional<ReturnSpot> returnSpot(ServerPlayer player);
    }

    public record ReturnSpot(Vec3 feet, float yaw) {
        public ReturnSpot {
            if (!RaceGate.finite(feet) || !Float.isFinite(yaw)) throw new IllegalArgumentException("Invalid return spot");
        }
    }

    public record View(UUID id, Mode mode, UUID owner, List<UUID> confirmed, int capacity) {
        public View {
            confirmed = List.copyOf(confirmed);
        }
    }

    public record Reply(Status status, @Nullable View view) {}

    interface Backend {
        Reply inspect(ServerPlayer player, Host host);
        Reply open(ServerPlayer player, Host host, Mode mode);
        Reply join(ServerPlayer player, Host host, UUID lobbyId);
        Reply start(ServerPlayer player, Host host, UUID lobbyId);
        Reply leave(ServerPlayer player, Host host, UUID lobbyId);
    }

    private static Function<MinecraftServer, Backend> backend = server -> null;

    private RilgarRaceLobby() {}

    static void install(Function<MinecraftServer, Backend> service) {
        backend = service;
    }

    public static boolean available(ServerPlayer player, Host host) {
        return access(player, host) != null;
    }

    public static Reply inspect(ServerPlayer player, Host host) {
        var service = access(player, host);
        return service == null ? unavailable() : service.inspect(player, host);
    }

    public static Reply open(ServerPlayer player, Host host, Mode mode) {
        var service = access(player, host);
        return service == null ? unavailable() : service.open(player, host, mode);
    }

    public static Reply join(ServerPlayer player, Host host, UUID lobbyId) {
        var service = access(player, host);
        return service == null ? unavailable() : service.join(player, host, lobbyId);
    }

    public static Reply start(ServerPlayer player, Host host, UUID lobbyId) {
        var service = access(player, host);
        return service == null ? unavailable() : service.start(player, host, lobbyId);
    }

    public static Reply leave(ServerPlayer player, Host host, UUID lobbyId) {
        var service = access(player, host);
        return service == null ? unavailable() : service.leave(player, host, lobbyId);
    }

    @Nullable
    private static Backend access(ServerPlayer player, Host host) {
        if (!player.server.isSameThread() || player.server.getPlayerList().getPlayer(player.getUUID()) != player
                || !host.canInteract(player)) return null;
        return backend.apply(player.server);
    }

    private static Reply unavailable() {
        return new Reply(Status.INVALID_HOST, null);
    }
}
