package com.github.giannigr.racmc.story;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** One server-wide authority for personal story completion, unlocks and reward receipts. */
final class StoryProgress extends SavedData {
    private static final String DATA_ID = "racmc_story_progress";
    private static final Factory<StoryProgress> FACTORY = new Factory<>(StoryProgress::new, StoryProgress::load);
    private final Map<UUID, Map<ResourceLocation, StoryServer.Receipt>> players = new HashMap<>();

    static StoryProgress get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    Map<ResourceLocation, StoryServer.Receipt> receipts(UUID player) {
        return players.getOrDefault(player, Map.of());
    }

    void complete(Set<UUID> players, StoryMission mission, UUID run) {
        if (players.isEmpty()) return;
        var objectives = new HashSet<ResourceLocation>();
        mission.objectives().forEach(objective -> objectives.add(objective.id()));
        var receipt = new StoryServer.Receipt(run, objectives, mission.unlocks(), mission.rewards());
        for (UUID player : players) {
            this.players.computeIfAbsent(player, ignored -> new HashMap<>()).putIfAbsent(mission.id(), receipt);
        }
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        var owners = new ListTag();
        players.forEach((player, receipts) -> {
            var owner = new CompoundTag();
            owner.putUUID("player", player);
            var missions = new ListTag();
            receipts.forEach((id, receipt) -> {
                var mission = new CompoundTag();
                mission.putString("mission", id.toString());
                mission.putUUID("run", receipt.run());
                mission.put("objectives", writeIds(receipt.objectives()));
                mission.put("unlocks", writeIds(receipt.unlocks()));
                mission.put("rewards", writeIds(receipt.rewards()));
                missions.add(mission);
            });
            owner.put("missions", missions);
            owners.add(owner);
        });
        root.put("players", owners);
        return root;
    }

    private static StoryProgress load(CompoundTag root, HolderLookup.Provider registries) {
        var progress = new StoryProgress();
        for (Tag entry : root.getList("players", Tag.TAG_COMPOUND)) {
            var owner = (CompoundTag) entry;
            var receipts = progress.players.computeIfAbsent(owner.getUUID("player"), ignored -> new HashMap<>());
            for (Tag value : owner.getList("missions", Tag.TAG_COMPOUND)) {
                var mission = (CompoundTag) value;
                var id = ResourceLocation.parse(mission.getString("mission"));
                var receipt = new StoryServer.Receipt(mission.getUUID("run"), readIds(mission, "objectives"),
                        readIds(mission, "unlocks"), readIds(mission, "rewards"));
                if (receipts.putIfAbsent(id, receipt) != null) {
                    throw new IllegalArgumentException("Duplicate saved story receipt for " + id);
                }
            }
        }
        return progress;
    }

    private static ListTag writeIds(Set<ResourceLocation> ids) {
        var list = new ListTag();
        ids.stream().sorted().forEach(id -> list.add(StringTag.valueOf(id.toString())));
        return list;
    }

    private static Set<ResourceLocation> readIds(CompoundTag tag, String key) {
        var ids = new HashSet<ResourceLocation>();
        for (Tag value : tag.getList(key, Tag.TAG_STRING)) ids.add(ResourceLocation.parse(value.getAsString()));
        return ids;
    }
}
