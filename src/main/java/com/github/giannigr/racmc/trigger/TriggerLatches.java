package com.github.giannigr.racmc.trigger;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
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

    void accept(AuthoredTrigger.Site source) {
        accepted.putBoolean(key(source), true);
        setDirty();
    }

    private static String key(AuthoredTrigger.Site source) {
        return source.profile() + "|" + source.id();
    }
}
