package com.github.giannigr.racmc.gameplay.worldgen;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltSites.Kind;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltStart.Search;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;

/** Search reports and irrevocable target choices, partitioned by a start's 32x32-chunk region. */
final class NaturalGoldBoltDecisions extends SavedData {
    private static final Factory<NaturalGoldBoltDecisions> FACTORY =
            new Factory<>(NaturalGoldBoltDecisions::new, NaturalGoldBoltDecisions::load);
    private final Map<Key, Progress> starts = new HashMap<>();

    record Key(ResourceLocation id, ChunkPos origin) {
        String file() {
            return "racmc_natural_gold_" + (origin.x >> 5) + "_" + (origin.z >> 5);
        }
    }

    record Finding(Kind kind, BlockPos pos) {
        static final Finding NONE = new Finding(Kind.NONE, null);
        static final Finding INCOMPLETE = new Finding(Kind.INCOMPLETE, null);
    }

    static final class Progress {
        final Map<ChunkPos, Finding> findings = new HashMap<>();
        Finding choice;
        boolean spent;
        // Loaded choices came from disk. Any new choice or consumption must be checkpointed.
        boolean durable;

        Finding decide(Search search) {
            Finding fallback = Finding.NONE;
            boolean allowsFallback = search.allowsFallback();
            for (var chunk : search.chunks()) {
                var report = findings.get(chunk);
                if (report == null) return null;
                if (report.kind() == Kind.INDOOR) return report;
                if (report.kind() == Kind.INCOMPLETE) allowsFallback = false;
                else if (report.kind().ordinal() > fallback.kind().ordinal()) fallback = report;
            }
            return allowsFallback ? fallback : Finding.NONE;
        }
    }

    static NaturalGoldBoltDecisions get(ServerLevel level, Key key) {
        return level.getDataStorage().computeIfAbsent(FACTORY, key.file());
    }

    Progress progress(Key key) {
        return starts.computeIfAbsent(key, unused -> new Progress());
    }

    void choose(Progress progress, Finding choice) {
        progress.choice = choice;
        progress.findings.clear();
        setDirty();
    }

    void spend(Progress progress) {
        progress.spent = true;
        progress.durable = false;
        setDirty();
    }

    void checkpoint(ServerLevel level, Key key) {
        var path = level.getServer().getWorldPath(LevelResource.ROOT).resolve("data").resolve(key.file() + ".dat");
        save(path.toFile(), level.registryAccess());
    }

    @Override
    public void save(File file, HolderLookup.Provider registries) {
        if (!isDirty()) return;
        var root = new CompoundTag();
        root.put("data", save(new CompoundTag(), registries));
        NbtUtils.addCurrentDataVersion(root);
        // Only this bounded partition is checkpointed. Both checkpoint and native save run on
        // the server thread; no asynchronous older snapshot can overwrite the chosen destination.
        try {
            IOUtilities.writeNbtCompressed(root, file.toPath());
            starts.values().forEach(progress -> progress.durable = progress.choice != null);
            setDirty(false);
        } catch (IOException e) {
            RacMcMod.LOGGER.error("Could not save natural Gold Bolt decisions {}", file, e);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var entries = new ListTag();
        starts.forEach((key, progress) -> {
            if (progress.choice == null && progress.findings.isEmpty()) return;
            var entry = new CompoundTag();
            entry.putString("id", key.id().toString());
            entry.putLong("origin", key.origin().toLong());
            if (progress.choice != null) {
                entry.put("choice", findingTag(progress.choice));
                entry.putBoolean("spent", progress.spent);
            } else {
                var reports = new ListTag();
                progress.findings.forEach((chunk, finding) -> {
                    var report = findingTag(finding);
                    report.putLong("chunk", chunk.toLong());
                    reports.add(report);
                });
                entry.put("reports", reports);
            }
            entries.add(entry);
        });
        tag.put("starts", entries);
        return tag;
    }

    private static NaturalGoldBoltDecisions load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new NaturalGoldBoltDecisions();
        for (Tag value : tag.getList("starts", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) value;
            var id = ResourceLocation.tryParse(entry.getString("id"));
            if (id == null) continue;
            var key = new Key(id, new ChunkPos(entry.getLong("origin")));
            var progress = data.progress(key);
            if (entry.contains("choice", Tag.TAG_COMPOUND)) {
                progress.choice = finding(entry.getCompound("choice"));
                progress.spent = entry.getBoolean("spent");
                progress.durable = true;
            } else {
                for (Tag reportTag : entry.getList("reports", Tag.TAG_COMPOUND)) {
                    var report = (CompoundTag) reportTag;
                    progress.findings.put(new ChunkPos(report.getLong("chunk")), finding(report));
                }
            }
        }
        return data;
    }

    private static CompoundTag findingTag(Finding finding) {
        var tag = new CompoundTag();
        tag.putString("kind", finding.kind().name());
        if (finding.pos() != null) tag.putLong("pos", finding.pos().asLong());
        return tag;
    }

    private static Finding finding(CompoundTag tag) {
        for (var kind : Kind.values()) {
            if (kind.name().equals(tag.getString("kind"))) {
                return new Finding(kind, tag.contains("pos", Tag.TAG_LONG) ? BlockPos.of(tag.getLong("pos")) : null);
            }
        }
        return Finding.NONE;
    }
}
