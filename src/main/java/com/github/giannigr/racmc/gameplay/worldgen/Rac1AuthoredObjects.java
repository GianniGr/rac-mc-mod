package com.github.giannigr.racmc.gameplay.worldgen;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1MobyPlacement;
import com.github.giannigr.racmc.content.block.Rac1CrateBlock;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** Explicit, server-thread enrollment. Each save and dimension owns its own placement keys. */
public final class Rac1AuthoredObjects extends SavedData {
    private static final String KEY = "RacAuthoredKey";
    private static final String INCARNATION = "RacAuthoredIncarnation";
    private static final int UPDATES = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final String DATA_ID = "racmc_authored_objects";
    private static final Factory<Rac1AuthoredObjects> FACTORY =
            new Factory<>(Rac1AuthoredObjects::new, Rac1AuthoredObjects::load);

    public enum Policy { CRATE, FIXTURE_RESTOCK_CRATE, IMPACT_WALL }
    public enum Phase { INSTALLED, PRESENT, BROKEN, LOST }

    public record Key(int level, int row) {
        public Key {
            if (level < 0 || row < 0) throw new IllegalArgumentException("Invalid authored MOBY key");
        }

        public static Key moby(Rac1MobyPlacement placement) {
            return new Key(placement.level().number(), placement.row());
        }

        // The table name is part of the persisted key; this slice admits MOBY rows only.
        String storageKey() { return level + "/moby/" + row; }

        /** Stable ID used by the existing non-block ledgers; the ledgers still own their policies. */
        public UUID receiptId(ResourceLocation dimension) {
            return UUID.nameUUIDFromBytes((dimension + "/" + storageKey()).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** One native body plus its reserved local clearance, including the body cell. */
    public record Site(BlockPos anchor, BlockState body, List<BlockPos> clearance, Policy policy) {
        private static final Codec<Site> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(Site::anchor),
                BlockState.CODEC.fieldOf("body").forGetter(Site::body),
                BlockPos.CODEC.listOf().fieldOf("clearance").forGetter(Site::clearance),
                Codec.STRING.xmap(Policy::valueOf, Policy::name).fieldOf("policy").forGetter(Site::policy)
        ).apply(instance, Site::new));

        public Site {
            anchor = anchor.immutable();
            Objects.requireNonNull(policy);
            clearance = clearance.stream().map(BlockPos::immutable).distinct().toList();
            boolean crate = body.getBlock() instanceof Rac1CrateBlock block && !block.explosive();
            if (!body.hasBlockEntity() || (policy == Policy.IMPACT_WALL
                    ? body.getBlock() instanceof Rac1CrateBlock : !crate)
                    || !clearance.contains(BlockPos.ZERO) || clearance.size() > 16
                    || clearance.stream().anyMatch(pos -> pos.distManhattan(BlockPos.ZERO) > 4)) {
                throw new IllegalArgumentException("Invalid authored object footprint or native body");
            }
        }

        List<BlockPos> cells() { return clearance.stream().map(anchor::offset).toList(); }
    }

    public record Receipt(Site site, Phase phase, UUID incarnation) {
        private static final Codec<Receipt> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Site.CODEC.fieldOf("site").forGetter(Receipt::site),
                Codec.STRING.xmap(Phase::valueOf, Phase::name).fieldOf("phase").forGetter(Receipt::phase),
                UUIDUtil.CODEC.fieldOf("incarnation").forGetter(Receipt::incarnation)
        ).apply(instance, Receipt::new));
    }

    private static final Codec<Map<String, Receipt>> RECEIPTS = Codec.unboundedMap(Codec.STRING, Receipt.CODEC);
    private final Map<String, Receipt> receipts = new HashMap<>();
    private final Set<String> working = new HashSet<>();

    private static Rac1AuthoredObjects get(ServerLevel level) {
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("Authored object operation off server thread");
        }
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    public static boolean install(ServerLevel level, Key key, Site site) {
        var saved = get(level);
        String id = key.storageKey();
        var existing = saved.receipts.get(id);
        if (existing == null) {
            var cells = site.cells();
            if (saved.receipts.values().stream().anyMatch(entry ->
                    entry.site().cells().stream().anyMatch(cells::contains))) return false;
            existing = saved.store(id, site, Phase.INSTALLED, UUID.randomUUID());
        }
        return existing.phase() == Phase.INSTALLED && existing.site().equals(site)
                && saved.admit(level, id, existing);
    }

    public static Receipt inspect(ServerLevel level, Key key) {
        var saved = get(level);
        String id = key.storageKey();
        var entry = saved.receipts.get(id);
        if (entry != null && entry.phase() == Phase.PRESENT && !saved.working.contains(id)
                && loaded(level, entry.site().anchor()) && !matches(level, id, entry)) {
            return saved.store(id, entry.site(), Phase.LOST, entry.incarnation());
        }
        return entry;
    }

    /** Fixture-only, explicit, incarnation-checked reset after a genuine break and an empty area. */
    public static boolean restockFixture(ServerLevel level, Key key, UUID brokenIncarnation) {
        var saved = get(level);
        String id = key.storageKey();
        var entry = saved.receipts.get(id);
        if (entry == null || entry.phase() != Phase.BROKEN || !entry.incarnation().equals(brokenIncarnation)
                || entry.site().policy() != Policy.FIXTURE_RESTOCK_CRATE) return false;
        var area = new AABB(entry.site().anchor()).inflate(8);
        if (level.players().stream().anyMatch(player -> player.getBoundingBox().intersects(area))) return false;
        return saved.admit(level, id, entry);
    }

    private boolean admit(ServerLevel level, String id, Receipt entry) {
        var site = entry.site();
        var anchor = site.anchor();
        if (!working.add(id)) return false;
        try {
            var mesh = LevelTriangleMeshes.get(level).orElse(null);
            for (var cell : site.cells()) {
                var bounds = new AABB(cell);
                var chunk = loadedChunk(level, cell);
                if (chunk == null || !chunk.getBlockState(cell).isAir()
                        || mesh != null && mesh.overlaps(bounds.deflate(1e-6))
                        || !unoccupied(level, bounds, null)) {
                    return false;
                }
            }
            var floor = anchor.below();
            var floorChunk = loadedChunk(level, floor);
            if (floorChunk == null) return false;
            var support = floorChunk.getBlockState(floor);
            if (support.getBlock() instanceof FallingBlock || !support.isFaceSturdy(level, floor, Direction.UP)
                    || !placeInAir(level, loadedChunk(level, anchor), anchor, site.body())) return false;
            var entity = level.getBlockEntity(anchor);
            if (entity == null || level.getBlockState(anchor) != site.body()) {
                // A reentrant native replacement won the cell. Never overwrite it or adopt it.
                store(id, site, Phase.LOST, entry.incarnation());
                return false;
            }
            UUID incarnation = UUID.randomUUID();
            if (entity instanceof Rac1CrateBlockEntity crate) {
                crate.initializeReward();
                incarnation = crate.rewardId();
                crate.bindAuthoredKey(id);
            } else {
                entity.getPersistentData().putString(KEY, id);
                entity.getPersistentData().putUUID(INCARNATION, incarnation);
                entity.setChanged();
            }
            store(id, site, Phase.PRESENT, incarnation);
            return true;
        } finally {
            working.remove(id);
        }
    }

    public static boolean beginCrateBreak(ServerLevel level, Rac1CrateBlockEntity crate) {
        String id = crate.authoredKey();
        if (id.isEmpty()) return true;
        var saved = get(level);
        var entry = saved.receipts.get(id);
        return entry != null && entry.phase() == Phase.PRESENT
                && entry.site().policy() != Policy.IMPACT_WALL && entry.site().anchor().equals(crate.getBlockPos())
                && entry.incarnation().equals(crate.rewardId()) && matches(level, id, entry) && saved.working.add(id);
    }

    public static boolean isAuthoredFallingCrate(CompoundTag data) {
        return !data.getString(Rac1CrateBlockEntity.AUTHORED_KEY_TAG).isEmpty();
    }

    public static void finishCrateBreak(ServerLevel level, Rac1CrateBlockEntity crate, boolean removed) {
        String id = crate.authoredKey();
        if (id.isEmpty()) return;
        var saved = get(level);
        if (saved.working.remove(id) && removed) saved.retire(crate, Phase.BROKEN);
    }

    public static void crateFell(ServerLevel level, Rac1CrateBlockEntity crate) {
        if (!crate.authoredKey().isEmpty()) get(level).retire(crate, Phase.LOST);
    }

    private void retire(Rac1CrateBlockEntity crate, Phase phase) {
        String id = crate.authoredKey();
        var entry = receipts.get(id);
        if (entry != null && entry.phase() == Phase.PRESENT && entry.site().anchor().equals(crate.getBlockPos())
                && entry.incarnation().equals(crate.rewardId())) {
            store(id, entry.site(), phase, entry.incarnation());
        }
    }

    static boolean removeImpactWall(ServerLevel level, Key key, UUID incarnation, BlockPos hit) {
        var saved = get(level);
        String id = key.storageKey();
        var entry = saved.receipts.get(id);
        if (entry == null || entry.phase() != Phase.PRESENT || entry.site().policy() != Policy.IMPACT_WALL
                || !entry.incarnation().equals(incarnation) || !entry.site().anchor().equals(hit)
                || !loaded(level, hit) || !matches(level, id, entry) || !saved.working.add(id)) return false;
        try {
            if (!level.removeBlock(hit, false)) return false;
            saved.store(id, entry.site(), Phase.BROKEN, incarnation);
            return true;
        } finally {
            saved.working.remove(id);
        }
    }

    private static boolean matches(ServerLevel level, String id, Receipt entry) {
        var pos = entry.site().anchor();
        if (level.getBlockState(pos) != entry.site().body()) return false;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) return false;
        if (entity instanceof Rac1CrateBlockEntity crate) {
            return crate.authoredKey().equals(id) && entry.incarnation().equals(crate.rewardId());
        }
        var marker = entity.getPersistentData();
        return marker.getString(KEY).equals(id) && marker.hasUUID(INCARNATION)
                && marker.getUUID(INCARNATION).equals(entry.incarnation());
    }

    static boolean loaded(ServerLevel level, BlockPos pos) {
        return loadedChunk(level, pos) != null;
    }

    private static @Nullable LevelChunk loadedChunk(ServerLevel level, BlockPos pos) {
        return level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos) ? null
                : level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    /** Writes a checked cell in its resident chunk without replacing a block or its data. */
    static boolean placeInAir(ServerLevel level, @Nullable LevelChunk chunk, BlockPos pos, BlockState body) {
        return chunk != null && chunk.getBlockState(pos).isAir() && level.setBlock(pos, body, UPDATES);
    }

    public static boolean unoccupied(ServerLevel level, AABB bounds, @Nullable Entity admitted) {
        return level.getEntities(admitted, bounds, entity -> !entity.isSpectator()).isEmpty();
    }

    /** Include players whose bounding boxes have moved ahead of the entity section index. */
    public static boolean unoccupiedIncludingPlayers(ServerLevel level, AABB bounds, @Nullable Entity admitted) {
        return level.players().stream().noneMatch(player -> player != admitted && !player.isSpectator()
                && player.getBoundingBox().intersects(bounds)) && unoccupied(level, bounds, admitted);
    }

    /** Continuous authored sites reserve an exact volume without placing block carriers. */
    public static boolean clearOriginal(ServerLevel level, AABB bounds) {
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        if (mesh == null || !loadedArea(level, bounds) || mesh.overlaps(bounds)) return false;
        for (var cell : BlockPos.betweenClosed(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) {
            // Even non-colliding player edits are deliberate. Never hide them under an authored object.
            var chunk = loadedChunk(level, cell);
            if (chunk == null || !chunk.getBlockState(cell).isAir()) return false;
        }
        return true;
    }

    public static boolean loadedArea(ServerLevel level, AABB area) {
        var min = BlockPos.containing(area.minX, area.minY, area.minZ);
        var max = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        if (!loaded(level, min) || !loaded(level, max)) return false;
        for (int x = SectionPos.blockToSectionCoord(min.getX()); x <= SectionPos.blockToSectionCoord(max.getX()); x++) {
            for (int z = SectionPos.blockToSectionCoord(min.getZ()); z <= SectionPos.blockToSectionCoord(max.getZ()); z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    private Receipt store(String id, Site site, Phase phase, UUID incarnation) {
        var receipt = new Receipt(site, phase, incarnation);
        receipts.put(id, receipt);
        setDirty();
        return receipt;
    }

    private static Rac1AuthoredObjects load(CompoundTag tag, HolderLookup.Provider registries) {
        var result = new Rac1AuthoredObjects();
        result.receipts.putAll(RECEIPTS.parse(registries.createSerializationContext(NbtOps.INSTANCE),
                tag.getCompound("placements")).getOrThrow());
        return result;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("placements", RECEIPTS.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE),
                receipts).getOrThrow());
        return tag;
    }
}
