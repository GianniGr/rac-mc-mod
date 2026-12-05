package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarLiftMedia.Definition;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Source;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarLiquid;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Lift;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server ownership of the exact admitted district, its durable task and accepted-frame delivery. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarLiftDistrict implements RilgarLiftLevel.Host {
    private static final String DATA_ID = "racmc_rilgar_district_lifts";
    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final AtomicLong NEXT_WATCH = new AtomicLong();
    private static final Map<ServerLevel, RilgarLiftDistrict> LEVELS = new IdentityHashMap<>();

    private final ServerLevel level;
    private final long generation = NEXT_GENERATION.incrementAndGet();
    private final RilgarLiftLevel lifts;
    private final StoredState saved;
    private final Map<ServerPlayer, RilgarLiftWatch> watching = new IdentityHashMap<>();
    private long update;

    private RilgarLiftDistrict(ServerLevel level, NovalisCollisionIdentity identity, List<Definition> definitions) {
        this.level = level;
        var storage = level.getDataStorage();
        var factory = new SavedData.Factory<>(
                () -> new StoredState(identity.digest(), new CompoundTag()), (tag, registries) -> StoredState.load(tag));
        var prior = storage.get(factory, DATA_ID);
        var file = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
                .resolve("data").resolve(DATA_ID + ".dat");
        if (prior == null && !Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Rilgar lift state could not be read");
        }
        saved = prior == null ? storage.computeIfAbsent(factory, DATA_ID) : prior;
        if (!saved.digest.equals(identity.digest())) throw new IllegalStateException("Rilgar lift state belongs to another admission");
        lifts = new RilgarLiftLevel(level, generation, definitions, saved.task, this);
    }

    public static void attach(ServerLevel level, NovalisCollisionIdentity identity, List<Definition> definitions) {
        if (!RilgarCollisionProfile.DISTRICT.level().equals(level.dimension())
                || identity.profile() != RilgarCollisionProfile.DISTRICT.version()
                || !RilgarCollisionProfile.DISTRICT.digests().contains(identity.digest())
                || LEVELS.containsKey(level) || !level.getServer().isSameThread()) {
            throw new IllegalArgumentException("Invalid Rilgar district admission");
        }
        LEVELS.put(level, new RilgarLiftDistrict(level, identity, definitions));
    }

    public static boolean carries(ServerPlayer player) {
        return LEVELS.containsKey(player.serverLevel());
    }

    public static boolean hasCurrentCarryScope(ServerPlayer player, Scope scope) {
        // LEVELS uses the live ServerLevel instance; each admission and watch mint new IDs.
        var district = LEVELS.get(player.serverLevel());
        var watch = district == null ? null : district.watching.get(player);
        return !player.isRemoved() && watch != null && !watch.correcting() && watch.scope.equals(scope);
    }

    @SubscribeEvent
    private static void tick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var district = LEVELS.get(level);
            if (district != null) {
                district.watching.keySet().removeIf(player -> player.isRemoved() || player.level() != level);
                district.completeBaselines();
                district.lifts.tick();
            }
        }
    }

    @SubscribeEvent
    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var district = LEVELS.remove(level);
            if (district != null) district.lifts.close();
        }
    }

    static void request(ServerPlayer player, RilgarLiftNetwork.Request request) {
        var district = LEVELS.get(player.serverLevel());
        if (district == null || !player.connection.hasChannel(RilgarLiftNetwork.Snapshot.TYPE)
                || !player.connection.hasChannel(RilgarLiftNetwork.Baseline.TYPE)) return;
        var watch = district.watching.get(player);
        if (request.rejectedCarry() != 0) {
            if (watch != null && district.generation == request.generation() && watch.scope.watch() == request.watch()
                    && loaded(player)) {
                ((PlatformMovement) player.connection).correctPlatformStep(watch.scope, request.rejectedCarry());
            }
            return;
        }
        long time = player.serverLevel().getGameTime();
        if (watch == null) {
            watch = new RilgarLiftWatch(new Scope(district.level.dimension(), Source.LIFT,
                    district.generation, NEXT_WATCH.incrementAndGet()), time);
            district.watching.put(player, watch);
        } else {
            if (watch.correcting() || time - watch.lastSubscribe < 20) return;
            watch.lastSubscribe = time;
        }
        PacketDistributor.sendToPlayer(player, district.snapshot(watch, district.rows(), 0, Vec3.ZERO));
    }

    static void acknowledge(ServerPlayer player, RilgarLiftNetwork.Ack ack) {
        var district = LEVELS.get(player.serverLevel());
        if (district != null && district.generation == ack.generation()) {
            var watch = district.watching.get(player);
            if (watch != null && watch.scope.watch() == ack.watch()) {
                watch.acknowledge(ack.sequence(), (PlatformMovement) player.connection);
            }
        }
    }

    public static boolean permitsScopedCarry(ServerPlayer player, Scope scope) {
        var district = LEVELS.get(player.serverLevel());
        if (district == null) return scope.source() != Source.LIFT;
        var watch = district.watching.get(player);
        if (watch != null && watch.correcting()) return false;
        return scope.source() == Source.LIFT ? hasCurrentCarryScope(player, scope)
                : player.connection.hasChannel(RilgarLiftNetwork.Cancellation.TYPE);
    }

    /** Called by the bridge only for the current scoped head or an exact retired head needing a fresh absolute rebase. */
    public static boolean correctPlatformCarry(ServerPlayer player, Scope owner, long sequence, long retiredThrough) {
        if (!permitsScopedCarry(player, owner)) return false;
        var district = LEVELS.get(player.serverLevel());
        var watch = district == null ? null : district.watching.get(player);
        if (watch != null && !watch.scope.equals(owner)) {
            // Same connection as the already-sent lift snapshots and the vanilla teleport.
            PacketDistributor.sendToPlayer(player, new RilgarLiftNetwork.Cancellation(
                    district.generation, watch.scope.watch(), district.update, sequence, retiredThrough));
        }
        rebase(player);
        if (watch != null) {
            watch.rebasing(sequence, retiredThrough, ((PlatformMovement) player.connection).platformTeleportId());
        }
        return true;
    }

    /** Called only for an exact retired lift receipt after vanilla accepted an absolute XYZ teleport. */
    public static boolean resumePlatformCarry(ServerPlayer player, Scope owner, long sequence, long retiredThrough,
                                               int teleportId) {
        if (!hasCurrentCarryScope(player, owner)) return false;
        LEVELS.get(player.serverLevel()).watching.get(player).rebasing(sequence, retiredThrough, teleportId);
        return true;
    }

    private static boolean loaded(ServerPlayer player) {
        var pos = player.chunkPosition();
        return player.serverLevel().getChunkSource().getChunkNow(pos.x, pos.z) != null;
    }

    private static void rebase(ServerPlayer player) {
        var feet = player.position();
        player.connection.teleport(feet.x, feet.y, feet.z, player.getYRot(), player.getXRot());
    }

    private void completeBaselines() {
        for (var entry : watching.entrySet()) {
            var player = entry.getKey();
            var watch = entry.getValue();
            if (!watch.correcting() || !loaded(player)) continue;
            var baseline = watch.baseline((PlatformMovement) player.connection, () -> rebase(player),
                    snapshot(watch, rows(), 0, Vec3.ZERO));
            if (baseline != null) PacketDistributor.sendToPlayer(player, baseline);
        }
    }

    @Override public Optional<List<AABB>> authoredHazards(AABB region) {
        return RilgarLiquid.liftHazards(level, region);
    }

    @Override public boolean canCarry(ServerPlayer player, Lift lift, RilgarLift.Frame predecessor) {
        var watch = watching.get(player);
        return watch != null && player.connection.isAcceptingMessages()
                && watch.canCarry((PlatformMovement) player.connection);
    }

    @Override public void committed(Lift lift, RilgarLift.Frame frame, Map<ServerPlayer, Vec3> playerCarry) {
        saved.task = lifts.save();
        saved.setDirty();
        update++;
        if (watching.isEmpty()) return;
        var rows = rows();
        for (var entry : watching.entrySet()) {
            var player = entry.getKey();
            var watch = entry.getValue();
            if (player.isRemoved() || player.level() != level || watch.correcting()) continue;
            var carry = playerCarry.getOrDefault(player, Vec3.ZERO);
            long sequence = 0;
            if (!carry.equals(Vec3.ZERO)) {
                sequence = ((PlatformMovement) player.connection).recordPlatformStep(watch.scope, carry);
                player.connection.resetPosition();
                level.getChunkSource().move(player);
            }
            PacketDistributor.sendToPlayer(player, snapshot(watch, rows, sequence, carry));
        }
    }

    private List<RilgarLiftNetwork.Row> rows() {
        return Arrays.stream(Lift.values()).map(lift -> {
            var frame = lifts.accepted(lift);
            return new RilgarLiftNetwork.Row(frame.revision(), frame.task());
        }).toList();
    }

    private RilgarLiftNetwork.Snapshot snapshot(RilgarLiftWatch watch, List<RilgarLiftNetwork.Row> rows, long sequence, Vec3 step) {
        return new RilgarLiftNetwork.Snapshot(generation, watch.scope.watch(), update, rows, sequence, step);
    }

    private static final class StoredState extends SavedData {
        final String digest;
        CompoundTag task;

        StoredState(String digest, CompoundTag task) {
            this.digest = digest;
            this.task = task;
        }

        static StoredState load(CompoundTag tag) {
            if (!tag.contains("Digest", Tag.TAG_STRING) || !tag.contains("Task", Tag.TAG_COMPOUND)
                    || tag.getCompound("Task").isEmpty()) return new StoredState("", new CompoundTag());
            return new StoredState(tag.getString("Digest"), tag.getCompound("Task"));
        }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Digest", digest);
            tag.put("Task", task.copy());
            return tag;
        }
    }
}
