package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.mojang.serialization.Codec;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** The record is durable before generation. A stamp is serialized in the chunk that owns its blocks. */
public final class NovalisCollisionStorage {
    private static final long MAX_METADATA = 128;
    private static final long MAX_CHUNK_NBT = 32L * 1024 * 1024;
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, RacMcConstants.MOD_ID);
    static final Map<ResourceKey<Level>, Storage> LEVELS = registerLevels();
    private static final Storage NOVALIS = LEVELS.get(OriginalCollisionProfiles.NOVALIS.level());

    private static Map<ResourceKey<Level>, Storage> registerLevels() {
        Map<ResourceKey<Level>, Storage> levels = new LinkedHashMap<>();
        for (var profile : OriginalCollisionProfiles.ALL) {
            levels.computeIfAbsent(profile.level(), level -> {
                String name = level.location().getPath();
                String stamp = name + "_collision_profile";
                return new Storage(level, "racmc_" + name + "_collision", "racmc-" + name + "-collision-v",
                        RacMcConstants.MOD_ID + ":" + stamp,
                        ATTACHMENTS.register(stamp, () -> AttachmentType.builder(() -> "").serialize(Codec.STRING).build()));
            });
        }
        return java.util.Collections.unmodifiableMap(levels);
    }

    record Storage(ResourceKey<Level> level, String file, String prefix, String stampKey,
                   Supplier<AttachmentType<String>> attachment) {
        String header(int version) {
            return prefix + version + "\n";
        }

        Path regionDirectory(Path world) {
            return DimensionType.getStorageFolder(level, world).resolve("region");
        }
    }

    private NovalisCollisionStorage() {}

    public static void register(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }

    public static boolean owns(ChunkPos pos) {
        return OriginalCollisionProfiles.NOVALIS.footprint().owns(pos);
    }

    public static void stamp(ChunkAccess chunk, NovalisCollisionIdentity identity) {
        stamp(OriginalCollisionProfiles.NOVALIS, chunk, identity);
    }

    public static void stamp(OriginalCollisionProfile profile, ChunkAccess chunk, NovalisCollisionIdentity identity) {
        if (profile.version() != identity.profile() || !profile.digests().contains(identity.digest())) {
            throw new IllegalArgumentException("Collision identity does not belong to this terrain profile");
        }
        if (profile.footprint().owns(chunk.getPos())) {
            chunk.setData(LEVELS.get(profile.level()).attachment().get(), stamp(identity));
        }
    }

    private static String stamp(NovalisCollisionIdentity identity) {
        return identity.profile() + ":" + identity.digest();
    }

    static NovalisCollisionIdentity read(Path world) throws IOException {
        return read(world, NOVALIS);
    }

    static NovalisCollisionIdentity read(Path world, Storage storage) throws IOException {
        Path file = world.resolve(storage.file());
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return NovalisCollisionIdentity.NATIVE;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_METADATA) {
            throw new IOException("Invalid Novalis collision activation record");
        }
        String text = Files.readString(file, StandardCharsets.US_ASCII);
        int newline = text.indexOf('\n');
        if (!text.startsWith(storage.prefix()) || newline <= storage.prefix().length() || !text.endsWith("\n")) {
            throw new IOException("Unrecognized Novalis collision activation record");
        }
        try {
            int version = Integer.parseInt(text.substring(storage.prefix().length(), newline));
            if (version < 1 || !text.startsWith(storage.header(version))) {
                throw new IllegalArgumentException("Invalid collision activation version");
            }
            return new NovalisCollisionIdentity(version, text.substring(newline + 1, text.length() - 1));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid Novalis collision activation identity", invalid);
        }
    }

    static void activate(Path world, NovalisCollisionIdentity identity) throws IOException {
        activate(world, NOVALIS, identity);
    }

    static void activate(Path world, Storage storage, NovalisCollisionIdentity identity) throws IOException {
        Path marker = world.resolve(storage.file());
        if (!identity.original() || !Files.notExists(marker, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Novalis collision activation already exists or is invalid");
        }
        Path temporary = Files.createTempFile(world, storage.file(), ".tmp");
        try {
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                var bytes = StandardCharsets.US_ASCII.encode(storage.header(identity.profile()) + identity.digest() + "\n");
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            Files.move(temporary, marker, StandardCopyOption.ATOMIC_MOVE);
            if (!identity.equals(read(world, storage))) throw new IOException("Collision activation could not be verified");
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static Path regionDirectory(Path world) {
        return NOVALIS.regionDirectory(world);
    }

    static boolean hasRegionStorage(Path world) throws IOException {
        return hasRegionStorage(world, NOVALIS);
    }

    static boolean hasRegionStorage(Path world, Storage storage) throws IOException {
        Path region = storage.regionDirectory(world);
        if (Files.notExists(region, LinkOption.NOFOLLOW_LINKS)) return false;
        try (var entries = Files.list(region)) {
            return entries.findAny().isPresent();
        }
    }

    /** Check the bounded exterior under the world lock, before vanilla opens chunk storage for writing. */
    static void checkOwnership(Path world, NovalisCollisionIdentity identity) throws IOException {
        checkOwnership(world, NOVALIS, identity, OriginalCollisionProfiles.NOVALIS);
    }

    static void checkOwnership(Path world, Storage storage, NovalisCollisionIdentity identity,
            OriginalCollisionProfile profile) throws IOException {
        Path region = storage.regionDirectory(world);
        var footprints = OriginalCollisionProfiles.ALL.stream().filter(p -> p.level().equals(storage.level()))
                .map(OriginalCollisionProfile::footprint).distinct().toList();
        int minX = footprints.stream().mapToInt(OriginalCollisionProfile.Footprint::minChunkX).min().orElseThrow();
        int maxX = footprints.stream().mapToInt(OriginalCollisionProfile.Footprint::maxChunkX).max().orElseThrow();
        int minZ = footprints.stream().mapToInt(OriginalCollisionProfile.Footprint::minChunkZ).min().orElseThrow();
        int maxZ = footprints.stream().mapToInt(OriginalCollisionProfile.Footprint::maxChunkZ).max().orElseThrow();
        for (int rx = minX >> 5; rx <= maxX >> 5; rx++) {
            for (int rz = minZ >> 5; rz <= maxZ >> 5; rz++) {
                Path path = region.resolve("r." + rx + "." + rz + ".mca");
                if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) continue;
                try (var chunks = new NovalisRegionReader(path, region)) {
                    for (int x = Math.max(minX, rx << 5); x <= Math.min(maxX, (rx << 5) + 31); x++) {
                        for (int z = Math.max(minZ, rz << 5); z <= Math.min(maxZ, (rz << 5) + 31); z++) {
                            ChunkPos pos = new ChunkPos(x, z);
                            try (var stream = chunks.read(pos)) {
                                if (stream == null) continue;
                                var expected = profile != null && profile.footprint().owns(pos)
                                        ? identity : NovalisCollisionIdentity.NATIVE;
                                checkChunk(pos, NbtIo.read(stream, NbtAccounter.create(MAX_CHUNK_NBT)), storage, expected);
                            }
                        }
                    }
                }
            }
        }
    }

    static void checkChunk(ChunkPos pos, CompoundTag root, NovalisCollisionIdentity identity) throws IOException {
        checkChunk(pos, root, NOVALIS, identity);
    }

    private static void checkChunk(ChunkPos pos, CompoundTag root, Storage storage, NovalisCollisionIdentity identity)
            throws IOException {
        // Pre-1.18 vanilla encodes the status inside Level. Preserve unmarked legacy data.
        CompoundTag tag = root.contains("Level", Tag.TAG_COMPOUND) ? root.getCompound("Level") : root;
        String key = storage.stampKey();
        var attachments = tag.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
        boolean marked = attachments.contains(key);
        var status = ChunkStatus.byName(tag.getString("Status"));
        boolean generated = status != null && status.isOrAfter(ChunkStatus.NOISE);
        boolean placedCorrectly = tag.contains("xPos", Tag.TAG_INT) && tag.contains("zPos", Tag.TAG_INT)
                && tag.getInt("xPos") == pos.x && tag.getInt("zPos") == pos.z;
        boolean compatible = identity.original()
                ? placedCorrectly && ((generated && attachments.contains(key, Tag.TAG_STRING)
                        && attachments.getString(key).equals(stamp(identity)))
                        || (status != null && !generated && !marked && !hasBlocks(tag)))
                : !marked;
        if (!compatible) throw new IOException(storage.level().location() + " collision ownership mismatch at chunk " + pos);
    }

    private static boolean hasBlocks(CompoundTag tag) {
        for (var section : tag.getList("sections", Tag.TAG_COMPOUND)) {
            var palette = ((CompoundTag) section).getCompound("block_states").getList("palette", Tag.TAG_COMPOUND);
            for (var state : palette) {
                if (!"minecraft:air".equals(((CompoundTag) state).getString("Name"))) return true;
            }
        }
        return false;
    }
}
