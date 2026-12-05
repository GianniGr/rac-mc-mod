package com.github.giannigr.racmc.gameplay.weapons.doom;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

/** Server-thread deployment permits. An uncommitted spawn never ticks or deals damage. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class DoomDeployments {
    private static final Ledger<ServerLevel, ServerPlayer, Entity> PERMITS = new Ledger<>();
    private static final Map<ServerPlayer, ServerLevel> HELD = new IdentityHashMap<>();

    private DoomDeployments() {}

    static boolean reserve(ServerLevel level, ServerPlayer owner, Entity entity) {
        return DoomRules.active(owner, level) && PERMITS.admit(level, owner, entity, entity instanceof DoomBot);
    }

    static @Nullable ServerPlayer owner(ServerLevel level, Entity deployment) {
        var owner = PERMITS.owner(level, deployment);
        return owner != null && DoomRules.active(owner, level)
                && DoomRules.withinLeash(owner.position(), deployment.position()) ? owner : null;
    }

    static void release(Entity deployment) {
        if (deployment.level() instanceof ServerLevel level) PERMITS.release(level, deployment);
    }

    private static void forget(ServerPlayer owner) {
        PERMITS.forget(owner).forEach(Entity::discard);
        GloveOfDoomItem.cancel(owner);
        if (HELD.remove(owner) != null && DoomRules.active(owner, owner.serverLevel()))
            DoomCue.send(owner, DoomCue.Kind.EMPTY, owner.position());
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof DoomCanister || event.getEntity() instanceof DoomBot)
            release(event.getEntity());
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            PERMITS.unload(level);
            HELD.values().removeIf(world -> world == level);
        }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        PERMITS.clear();
        HELD.clear();
        GloveOfDoomItem.clearWindups();
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void changedLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void playerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isDeadOrDying() || player.isSpectator()) {
            forget(player);
            return;
        }
        GloveOfDoomItem.checkWindup(player);
        boolean ready = player.getMainHandItem().getItem() instanceof GloveOfDoomItem glove && glove.loaded(player);
        if (ready && HELD.put(player, player.serverLevel()) != player.serverLevel())
            DoomCue.send(player, DoomCue.Kind.READY, player.position());
        else if (!ready && HELD.remove(player) != null)
            DoomCue.send(player, DoomCue.Kind.EMPTY, player.position());
    }

    @SubscribeEvent public static void startedTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer watcher && event.getTarget() instanceof ServerPlayer owner
                && watcher.level() == owner.level() && HELD.get(owner) == owner.level())
            DoomCue.sendHeld(watcher, owner);
    }

    /** Entity and online player identity, rather than a reusable numeric ID, owns each permit. */
    static final class Ledger<L, O, E> {
        private record Permit<O>(O owner, boolean agent) {}
        private final Map<L, Map<E, Permit<O>>> levels = new IdentityHashMap<>();

        boolean admit(L level, O owner, E entity, boolean agent) {
            var admitted = levels.computeIfAbsent(level, ignored -> new IdentityHashMap<>());
            if (admitted.containsKey(entity)) return false;
            int ownerCount = 0;
            int levelCount = 0;
            for (var permit : admitted.values()) {
                if (permit.agent() != agent) continue;
                levelCount++;
                if (permit.owner() == owner) ownerCount++;
            }
            if (!DoomRules.belowCap(ownerCount, levelCount, agent)) return false;
            admitted.put(entity, new Permit<>(owner, agent));
            return true;
        }

        @Nullable O owner(L level, E entity) {
            var permit = levels.getOrDefault(level, Map.of()).get(entity);
            return permit == null ? null : permit.owner();
        }

        void release(L level, E entity) {
            var admitted = levels.get(level);
            if (admitted == null) return;
            admitted.remove(entity);
            if (admitted.isEmpty()) levels.remove(level);
        }

        List<E> forget(O owner) {
            var discarded = new ArrayList<E>();
            for (var admitted : levels.values()) admitted.entrySet().removeIf(entry -> {
                if (entry.getValue().owner() != owner) return false;
                discarded.add(entry.getKey());
                return true;
            });
            levels.values().removeIf(Map::isEmpty);
            return discarded;
        }

        void unload(L level) { levels.remove(level); }
        void clear() { levels.clear(); }
    }
}
