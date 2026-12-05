package com.github.giannigr.racmc.gameplay.gold;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Personal counts held in the existing Owners sets; their union retires placements globally. */
public final class Rac1GoldBoltProgress extends SavedData {
    private final Map<UUID, Set<UUID>> owned = new HashMap<>();
    private final Set<UUID> consumed = new HashSet<>();
    private final Set<UUID> reserved = new HashSet<>();
    private final Map<UUID, CollectorReservation> collecting = new HashMap<>();

    static Rac1GoldBoltProgress get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(Rac1GoldBoltProgress::new, Rac1GoldBoltProgress::load),
                "racmc_gold_bolts");
    }

    int count(UUID player) {
        return owned.getOrDefault(player, Set.of()).size();
    }

    /** Read-only lifetime collection for spending policies. Purchases never change pickup progress. */
    public static int collected(ServerLevel level, UUID player) {
        return get(level).count(player);
    }

    boolean consumed(UUID placement) {
        return consumed.contains(placement);
    }

    boolean owns(UUID profile, UUID placement) {
        return owned.getOrDefault(profile, Set.of()).contains(placement);
    }

    /** Server thread only; also serializes synchronous callbacks during veto and removal. */
    Reservation reserve(UUID placement) {
        return reserved.add(placement) ? new Reservation(placement) : null;
    }

    /** A second placement cannot enter the same profile's synchronous acceptance callback. */
    CollectorReservation reserveCollector(UUID profile) {
        var reservation = new CollectorReservation(profile);
        return collecting.putIfAbsent(profile, reservation) == null ? reservation : null;
    }

    final class CollectorReservation implements AutoCloseable {
        private final UUID profile;

        private CollectorReservation(UUID profile) {
            this.profile = profile;
        }

        @Override
        public void close() {
            collecting.remove(profile, this);
        }
    }

    final class Reservation implements AutoCloseable {
        private final UUID placement;
        private boolean closed;

        private Reservation(UUID placement) {
            this.placement = placement;
        }

        boolean commit(UUID player) {
            if (closed || !consumed.add(placement)) return false;
            owned.computeIfAbsent(player, ignored -> new HashSet<>()).add(placement);
            setDirty();
            return true;
        }

        /** Authored collectibles are shared sites with independent receipts for each profile. */
        boolean commitPersonal(UUID player) {
            if (closed || !owned.computeIfAbsent(player, ignored -> new HashSet<>()).add(placement)) return false;
            consumed.add(placement);
            setDirty();
            return true;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            reserved.remove(placement);
        }
    }

    static Rac1GoldBoltProgress load(CompoundTag tag, HolderLookup.Provider registries) {
        var progress = new Rac1GoldBoltProgress();
        for (Tag entry : tag.getList("Owners", Tag.TAG_COMPOUND)) {
            var owner = (CompoundTag) entry;
            if (!owner.hasUUID("Player")) continue;
            Set<UUID> bolts = progress.owned.computeIfAbsent(owner.getUUID("Player"), ignored -> new HashSet<>());
            for (Tag bolt : owner.getList("Bolts", Tag.TAG_INT_ARRAY)) {
                if (((IntArrayTag) bolt).size() != 4) continue;
                UUID placement = NbtUtils.loadUUID(bolt);
                bolts.add(placement);
                progress.consumed.add(placement);
            }
        }
        return progress;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var owners = new ListTag();
        owned.forEach((player, ids) -> {
            var owner = new CompoundTag();
            var bolts = new ListTag();
            ids.forEach(id -> bolts.add(NbtUtils.createUUID(id)));
            owner.putUUID("Player", player);
            owner.put("Bolts", bolts);
            owners.add(owner);
        });
        tag.put("Owners", owners);
        return tag;
    }
}
