package com.github.giannigr.racmc.gameplay.weapons.mine;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Bounds live deployments even when a previous mine is saved in an unloaded chunk. */
final class MineGloveRoster extends SavedData {
    static final int CAP = 8;
    private final Map<UUID, ArrayDeque<UUID>> mines = new HashMap<>();

    static MineGloveRoster get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(MineGloveRoster::new, MineGloveRoster::load), "racmc_mine_glove");
    }

    UUID add(UUID owner, UUID mine) {
        var deployed = mines.computeIfAbsent(owner, key -> new ArrayDeque<>());
        deployed.addLast(mine);
        setDirty();
        return deployed.size() > CAP ? deployed.removeFirst() : null;
    }

    boolean contains(UUID owner, UUID mine) {
        var deployed = mines.get(owner);
        return deployed != null && deployed.contains(mine);
    }

    void remove(UUID owner, UUID mine) {
        var deployed = mines.get(owner);
        if (deployed == null || !deployed.remove(mine)) return;
        if (deployed.isEmpty()) mines.remove(owner);
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        var entries = new ListTag();
        for (var entry : mines.entrySet()) {
            for (UUID mine : entry.getValue()) {
                var row = new CompoundTag();
                row.putUUID("Owner", entry.getKey());
                row.putUUID("Mine", mine);
                entries.add(row);
            }
        }
        root.put("Mines", entries);
        return root;
    }

    static MineGloveRoster load(CompoundTag root, HolderLookup.Provider registries) {
        var roster = new MineGloveRoster();
        for (Tag tag : root.getList("Mines", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) tag;
            if (!row.hasUUID("Owner") || !row.hasUUID("Mine")) continue;
            var owner = row.getUUID("Owner");
            var mine = row.getUUID("Mine");
            if (!roster.contains(owner, mine)) roster.add(owner, mine);
        }
        roster.setDirty(false);
        return roster;
    }
}
