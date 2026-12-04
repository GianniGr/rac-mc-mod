package com.github.giannigr.racmc.story;

import com.github.giannigr.racmc.novalis.NovalisNpcProgress;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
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
    static final String CHAIRMAN_BRIDGE = "novalis_chairman_bridge_action";
    static final String CHAIRMAN_BRIDGE_PHASE = "novalis_chairman_bridge_phase";
    private static final Factory<StoryProgress> FACTORY = new Factory<>(StoryProgress::new, StoryProgress::load);
    private final Map<UUID, Map<ResourceLocation, StoryServer.Receipt>> players = new HashMap<>();
    // Preserve malformed records as well; unreadable existing authority must not be reissued.
    private Tag chairmanBridge;
    private Tag chairmanBridgePhase;

    static StoryProgress get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    Map<ResourceLocation, StoryServer.Receipt> receipts(UUID player) {
        return players.getOrDefault(player, Map.of());
    }

    Optional<ChairmanBridgeAction> chairmanBridge() {
        return ChairmanBridgeAction.read(chairmanBridge);
    }

    Optional<ChairmanBridgePhase> chairmanBridgePhase() {
        return chairmanBridge().flatMap(action -> ChairmanBridgePhase.read(chairmanBridgePhase, action));
    }

    boolean advanceChairmanBridge(ChairmanBridgePhase previous) {
        if (previous.loweredTicks() == ChairmanBridgePhase.LOWERING_TICKS
                || chairmanBridgePhase().filter(previous::equals).isEmpty()) return false;
        chairmanBridgePhase = new ChairmanBridgePhase(previous.action(), previous.loweredTicks() + 1).save();
        setDirty();
        return true;
    }

    void complete(Set<UUID> players, StoryMission mission, UUID run, UUID actor, ChairmanBridgeAction bridge) {
        if (bridge != null && (!mission.equals(NovalisNpcProgress.CHAIRMAN) || !bridge.conversation().equals(run))) {
            throw new IllegalArgumentException("Invalid Chairman bridge action for story completion");
        }
        if (players.isEmpty()) return;
        var objectives = new HashSet<ResourceLocation>();
        mission.objectives().forEach(objective -> objectives.add(objective.id()));
        var receipt = new StoryServer.Receipt(run, objectives, mission.unlocks(), mission.rewards());
        for (UUID player : players) {
            var previous = this.players.computeIfAbsent(player, ignored -> new HashMap<>())
                    .putIfAbsent(mission.id(), receipt);
            if (previous == null && bridge != null && actor.equals(player)
                    && chairmanBridge == null && chairmanBridgePhase == null) {
                chairmanBridge = bridge.save();
                chairmanBridgePhase = new ChairmanBridgePhase(bridge, 0).save();
            }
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
        if (chairmanBridge != null) root.put(CHAIRMAN_BRIDGE, chairmanBridge.copy());
        if (chairmanBridgePhase != null) root.put(CHAIRMAN_BRIDGE_PHASE, chairmanBridgePhase.copy());
        return root;
    }

    static StoryProgress load(CompoundTag root, HolderLookup.Provider registries) {
        var progress = new StoryProgress();
        var bridge = root.get(CHAIRMAN_BRIDGE);
        if (bridge != null) progress.chairmanBridge = bridge.copy();
        var phase = root.get(CHAIRMAN_BRIDGE_PHASE);
        if (phase != null) progress.chairmanBridgePhase = phase.copy();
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
