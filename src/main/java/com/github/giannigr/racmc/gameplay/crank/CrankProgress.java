package com.github.giannigr.racmc.gameplay.crank;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Only accepted progress is durable; run, owner and pending input are deliberately transient. */
final class CrankProgress extends SavedData {
    private static final Factory<CrankProgress> FACTORY = new Factory<>(CrankProgress::new, CrankProgress::load);
    private final Map<ResourceLocation, Double> progress = new HashMap<>();

    static CrankProgress get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "racmc_cranks");
    }

    double get(ResourceLocation id) {
        return progress.getOrDefault(id, 0.0);
    }

    void accept(ResourceLocation id, double value) {
        if (get(id) == value) return;
        if (value == 0) progress.remove(id);
        else progress.put(id, value);
        setDirty();
    }

    static CrankProgress load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new CrankProgress();
        if (tag.getInt("Version") != 1) return data;
        var values = tag.getCompound("Progress");
        for (String key : values.getAllKeys()) {
            var id = ResourceLocation.tryParse(key);
            double value = values.getDouble(key);
            if (id != null && values.contains(key, Tag.TAG_DOUBLE) && value > 0 && value <= 1) {
                data.progress.put(id, value);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var values = new CompoundTag();
        progress.forEach((id, value) -> values.putDouble(id.toString(), value));
        tag.putInt("Version", 1);
        tag.put("Progress", values);
        return tag;
    }
}
