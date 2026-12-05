package com.github.giannigr.racmc.gameplay.story;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpc;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcProgress;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcSite;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Server-thread entry points for trusted story adapters. No client or observer payloads. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class StoryServer {
    public enum Eligibility { ELIGIBLE, COMPLETED_HELPER, MISSING_PREREQUISITE }
    public enum ActionResult { REJECTED, ADVANCED, COMPLETED }

    /**
     * The grant itself for story-owned unlocks/rewards. A future external delivery adapter must
     * reconcile saved receipts using (player, mission, reward) as an idempotency key and commit
     * that key with the side effect in its destination authority. No arbitrary payout callback.
     */
    public record Receipt(UUID run, Set<ResourceLocation> objectives, Set<ResourceLocation> unlocks,
                          Set<ResourceLocation> rewards) {
        public Receipt {
            Objects.requireNonNull(run);
            objectives = Set.copyOf(objectives);
            unlocks = Set.copyOf(unlocks);
            rewards = Set.copyOf(rewards);
        }
    }

    private static final Map<MinecraftServer, StoryServer> SERVERS = new HashMap<>();
    private final MinecraftServer server;
    private final Map<UUID, Lobby> lobbies = new HashMap<>();
    private final Map<UUID, Run> runs = new HashMap<>();
    private final Map<UUID, UUID> activeByPlayer = new HashMap<>();
    private boolean acceptingAction;

    private StoryServer(MinecraftServer server) {
        this.server = server;
    }

    public static synchronized StoryServer get(MinecraftServer server) {
        requireServerThread(server);
        return SERVERS.computeIfAbsent(server, StoryServer::new);
    }

    @SubscribeEvent
    private static synchronized void stopped(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
    }

    /** Opening is the owner's opt-in. A solo uses the same start path with no invitees. */
    public Optional<UUID> open(ServerPlayer owner, StoryMission mission) {
        requireServerThread(server);
        UUID profile = owner.getUUID();
        if (acceptingAction || !live(owner) || activeByPlayer.containsKey(profile)
                || lobbies.values().stream().anyMatch(lobby -> lobby.owner.equals(profile))) return Optional.empty();
        UUID id = UUID.randomUUID();
        lobbies.put(id, new Lobby(profile, owner.serverLevel(), Objects.requireNonNull(mission)));
        return Optional.of(id);
    }

    public boolean invite(ServerPlayer owner, UUID id, UUID invitee) {
        requireServerThread(server);
        var lobby = lobbies.get(id);
        return !acceptingAction && lobby != null && lobby.owner.equals(owner.getUUID())
                && present(owner, lobby.level) && lobby.invited.add(Objects.requireNonNull(invitee));
    }

    public boolean optIn(ServerPlayer member, UUID id) {
        requireServerThread(server);
        var lobby = lobbies.get(id);
        UUID profile = member.getUUID();
        if (acceptingAction || lobby == null || !lobby.invited.contains(profile)
                || !present(member, lobby.level)) return false;
        lobby.optedIn.add(profile);
        return true;
    }

    /** Locks the roster and its personal credit roles. Busy or absent members block the whole start. */
    public boolean start(ServerPlayer owner, UUID id) {
        requireServerThread(server);
        var lobby = lobbies.get(id);
        if (acceptingAction || lobby == null || !lobby.owner.equals(owner.getUUID())
                || !present(owner, lobby.level)) return false;
        var roles = new HashMap<UUID, Eligibility>();
        for (UUID member : lobby.optedIn) {
            var player = server.getPlayerList().getPlayer(member);
            if (activeByPlayer.containsKey(member) || !present(player, lobby.level)) return false;
            roles.put(member, eligibility(member, lobby.mission));
        }
        lobbies.remove(id);
        runs.put(id, new Run(lobby, roles));
        roles.keySet().forEach(member -> activeByPlayer.put(member, id));
        return true;
    }

    /**
     * Explicit opt-out is separate from connectivity. Members who simply disconnect can return
     * with their current authenticated player object. The owner can close an abandoned run.
     */
    public boolean leave(ServerPlayer member, UUID id) {
        requireServerThread(server);
        if (acceptingAction || !live(member)) return false;
        UUID profile = member.getUUID();
        var lobby = lobbies.get(id);
        if (lobby != null) {
            if (lobby.owner.equals(profile)) return lobbies.remove(id, lobby);
            return lobby.optedIn.remove(profile);
        }
        var run = runs.get(id);
        if (run == null || !id.equals(activeByPlayer.get(profile))) return false;
        if (run.owner.equals(profile)) close(id, run);
        else activeByPlayer.remove(profile, id);
        return true;
    }

    /** Own pre-start or active membership role only; the active role is frozen. */
    public Optional<Eligibility> membership(ServerPlayer member, UUID id) {
        requireServerThread(server);
        UUID profile = member.getUUID();
        var lobby = lobbies.get(id);
        if (lobby != null && lobby.optedIn.contains(profile) && present(member, lobby.level)) {
            return Optional.of(eligibility(profile, lobby.mission));
        }
        var run = runs.get(id);
        return run != null && id.equals(activeByPlayer.get(profile)) && present(member, run.level)
                ? Optional.of(run.roster.get(profile)) : Optional.empty();
    }

    /** Own durable receipts only. No raw UUID read endpoint for an observer. */
    public Map<ResourceLocation, Receipt> receipts(ServerPlayer player) {
        requireServerThread(server);
        return live(player) ? Map.copyOf(StoryProgress.get(server).receipts(player.getUUID())) : Map.of();
    }

    /**
     * An action adapter supplies a stable event identity for retries, explicitly evidenced
     * participants, and the real synchronous acceptance operation. The operation must check
     * its own target, reach and unconsumed physical state; it returns true only for a new
     * accepted transition. Run-scoped deduplication is additional protection, not a global
     * physical-action ledger. Do not construct these inputs from client claims.
     *
     * Private pilot rule: credit eligible participants evidenced at the final accepted action
     * (including its actor), who are live and in this run's level on both sides of acceptance.
     * Earlier attendance alone does not count. Exact public participation/disconnect policy
     * remains open. A native action and the story save are not a cross-store transaction.
     */
    public ActionResult accept(ServerPlayer actor, UUID id, ResourceLocation objective, UUID event,
                               Set<ServerPlayer> participants, BooleanSupplier apply) {
        return accept(actor, id, objective, event, participants, apply, null);
    }

    /** A checked use of the current authored Chairman, through the ordinary solo story run. */
    public ActionResult acceptChairmanConversation(ServerPlayer actor, UUID id, NovalisNpc chairman) {
        requireServerThread(server);
        var run = runs.get(id);
        if (run == null || !run.mission.equals(NovalisNpcProgress.CHAIRMAN)
                || !run.roster.keySet().equals(Set.of(actor.getUUID()))
                || chairman.site() != NovalisNpcSite.CHAIRMAN) return ActionResult.REJECTED;
        var identity = bridgeInstallation(run.level);
        var bridge = identity == null ? null : new ChairmanBridgeAction(identity, id);
        return accept(actor, id, NovalisNpcProgress.CHAIRMAN.objectives().getFirst().id(), chairman.getUUID(), Set.of(),
                () -> chairman.available(actor), bridge);
    }

    /** Read this world's accepted action, independently of any player's online presence or receipts. */
    public Optional<ChairmanBridgeAction> chairmanBridgeAction(ServerLevel level) {
        requireServerThread(server);
        var identity = bridgeInstallation(level);
        return identity == null ? Optional.empty() : StoryProgress.get(server).chairmanBridge()
                .filter(action -> action.installation().equals(identity));
    }

    /** A phase is authoritative only alongside its checked action in this world's snapshot. */
    public Optional<ChairmanBridgePhase> chairmanBridgePhase(ServerLevel level) {
        requireServerThread(server);
        var identity = bridgeInstallation(level);
        return identity == null ? Optional.empty() : StoryProgress.get(server).chairmanBridgePhase()
                .filter(phase -> phase.action().installation().equals(identity));
    }

    /** Commit the pending request after one checked, paired endpoint clearance. */
    public boolean deployChairmanBridge(ServerLevel level, ChairmanBridgePhase previous) {
        requireServerThread(server);
        var identity = bridgeInstallation(level);
        return previous.action().installation().equals(identity) && StoryProgress.get(server).deployChairmanBridge(previous);
    }

    private NovalisCollisionIdentity bridgeInstallation(ServerLevel level) {
        if (level.getServer() != server || !level.dimension().equals(NovalisLevel.LEVEL)) return null;
        var prepared = NovalisCollisionWorld.activeOriginal(level).orElse(null);
        return prepared != null && NovalisExteriorProfile.hasChairmanBridge(prepared.identity())
                && prepared.chairmanBridge() != null ? prepared.identity() : null;
    }

    private ActionResult accept(ServerPlayer actor, UUID id, ResourceLocation objective, UUID event,
                                Set<ServerPlayer> participants, BooleanSupplier apply, ChairmanBridgeAction bridge) {
        requireServerThread(server);
        var run = runs.get(id);
        if (acceptingAction || run == null || !canAct(actor, id, run)
                || !run.objective().id().equals(objective) || run.events.contains(Objects.requireNonNull(event))) {
            return ActionResult.REJECTED;
        }
        var witnessed = new HashSet<>(Set.copyOf(participants));
        witnessed.add(actor);
        witnessed.removeIf(player -> !earns(player, id, run));
        acceptingAction = true;
        try {
            if (!apply.getAsBoolean()) return ActionResult.REJECTED;
            run.events.add(event);
            if (!canAct(actor, id, run)) return ActionResult.REJECTED;
            if (run.actions + 1 < run.objective().acceptedActions()) {
                run.actions++;
                return ActionResult.ADVANCED;
            }
            if (run.step + 1 < run.mission.objectives().size()) {
                run.step++;
                run.actions = 0;
                return ActionResult.ADVANCED;
            }

            var recipients = new HashSet<UUID>();
            for (var player : witnessed) {
                if (earns(player, id, run)) recipients.add(player.getUUID());
            }
            StoryProgress.get(server).complete(recipients, run.mission, id, actor.getUUID(), bridge);
            close(id, run);
            return ActionResult.COMPLETED;
        } finally {
            acceptingAction = false;
        }
    }

    private Eligibility eligibility(UUID member, StoryMission mission) {
        var receipts = StoryProgress.get(server).receipts(member);
        if (receipts.containsKey(mission.id())) return Eligibility.COMPLETED_HELPER;
        return receipts.keySet().containsAll(mission.prerequisites())
                ? Eligibility.ELIGIBLE : Eligibility.MISSING_PREREQUISITE;
    }

    private boolean canAct(ServerPlayer player, UUID id, Run run) {
        UUID profile = player.getUUID();
        return id.equals(activeByPlayer.get(profile)) && present(player, run.level)
                && run.roster.get(profile) != Eligibility.MISSING_PREREQUISITE;
    }

    private boolean earns(ServerPlayer player, UUID id, Run run) {
        return run.roster.get(player.getUUID()) == Eligibility.ELIGIBLE && canAct(player, id, run);
    }

    private void close(UUID id, Run run) {
        runs.remove(id);
        run.roster.keySet().forEach(player -> activeByPlayer.remove(player, id));
    }

    private boolean live(ServerPlayer player) {
        return player != null && player.server == server && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && player.connection != null && player.connection.isAcceptingMessages()
                && server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private boolean present(ServerPlayer player, ServerLevel level) {
        return live(player) && player.serverLevel() == level;
    }

    private static void requireServerThread(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Story access off the server thread");
    }

    private static final class Lobby {
        final UUID owner;
        final ServerLevel level;
        final StoryMission mission;
        final Set<UUID> invited = new HashSet<>();
        final Set<UUID> optedIn = new HashSet<>();

        Lobby(UUID owner, ServerLevel level, StoryMission mission) {
            this.owner = owner;
            this.level = level;
            this.mission = mission;
            optedIn.add(owner);
        }
    }

    private static final class Run {
        final UUID owner;
        final ServerLevel level;
        final StoryMission mission;
        final Map<UUID, Eligibility> roster;
        final Set<UUID> events = new HashSet<>();
        int step;
        int actions;

        Run(Lobby lobby, Map<UUID, Eligibility> roster) {
            owner = lobby.owner;
            level = lobby.level;
            mission = lobby.mission;
            this.roster = Map.copyOf(roster);
        }

        StoryMission.Objective objective() {
            return mission.objectives().get(step);
        }
    }
}
