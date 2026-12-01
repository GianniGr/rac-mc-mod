package com.github.giannigr.racmc.gold;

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

/** Per-profile ownership in this server's world, separate from the bolt wallet. */
final class Rac1GoldBoltProgress extends SavedData {
    private final Map<UUID, Set<UUID>> owned = new HashMap<>();

    static Rac1GoldBoltProgress get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(Rac1GoldBoltProgress::new, Rac1GoldBoltProgress::load),
                "racmc_gold_bolts");
    }

    Set<UUID> ownedBy(UUID player) {
        return owned.getOrDefault(player, Set.of());
    }

    boolean collect(UUID player, UUID bolt) {
        if (!owned.computeIfAbsent(player, ignored -> new HashSet<>()).add(bolt)) return false;
        setDirty();
        return true;
    }

    static Rac1GoldBoltProgress load(CompoundTag tag, HolderLookup.Provider registries) {
        var progress = new Rac1GoldBoltProgress();
        for (Tag entry : tag.getList("Owners", Tag.TAG_COMPOUND)) {
            var owner = (CompoundTag) entry;
            if (!owner.hasUUID("Player")) continue;
            Set<UUID> bolts = progress.owned.computeIfAbsent(owner.getUUID("Player"), ignored -> new HashSet<>());
            for (Tag bolt : owner.getList("Bolts", Tag.TAG_INT_ARRAY)) {
                if (((IntArrayTag) bolt).size() == 4) bolts.add(NbtUtils.loadUUID(bolt));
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
