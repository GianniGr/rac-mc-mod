package com.github.giannigr.racmc.gameplay.trigger;

import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

final class TriggerLatches extends SavedData {
    private static final Factory<TriggerLatches> FACTORY = new Factory<>(TriggerLatches::new, TriggerLatches::load);
    private final CompoundTag accepted;

    private TriggerLatches() {
        this(new CompoundTag());
    }

    private TriggerLatches(CompoundTag accepted) {
        this.accepted = accepted;
    }

    static TriggerLatches get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "racmc_authored_trigger_latches");
    }

    static TriggerLatches load(CompoundTag tag, HolderLookup.Provider registries) {
        return tag.getInt("Version") == 1 ? new TriggerLatches(tag.getCompound("Accepted")) : new TriggerLatches();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version", 1);
        tag.put("Accepted", accepted.copy());
        return tag;
    }

    boolean contains(AuthoredTrigger.Site source) {
        return accepted.getBoolean(key(source));
    }

    boolean hasRecord(AuthoredTrigger.Site source) {
        return accepted.contains(key(source));
    }

    void accept(AuthoredTrigger.Site source) {
        accepted.putBoolean(key(source), true);
        setDirty();
    }

    void acceptPhase(AuthoredTrigger.Site source, List<AuthoredTrigger.Site> targets, int phase) {
        var entry = new CompoundTag();
        entry.putString("Targets", receiverKey(targets));
        entry.putInt("Phase", phase);
        accepted.put(key(source), entry);
        setDirty();
    }

    int phase(AuthoredTrigger.Site source, List<AuthoredTrigger.Site> targets) {
        if (!hasRecord(source)) return AuthoredTrigger.UNTRIGGERED;
        var entry = accepted.getCompound(key(source));
        return entry.getString("Targets").equals(receiverKey(targets))
                && entry.contains("Phase", Tag.TAG_INT) && entry.getInt("Phase") > 0
                ? entry.getInt("Phase") : AuthoredTrigger.INCOMPATIBLE_PHASE;
    }

    private static String receiverKey(List<AuthoredTrigger.Site> targets) {
        return String.join("|", targets.stream().map(target -> target.id().toString()).toList());
    }

    private static String key(AuthoredTrigger.Site source) {
        return source.profile() + "|" + source.id();
    }
}
