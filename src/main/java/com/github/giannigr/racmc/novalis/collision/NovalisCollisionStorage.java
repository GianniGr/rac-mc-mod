package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.mojang.serialization.Codec;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** The record is durable before generation. A stamp is serialized in the chunk that owns its blocks. */
public final class NovalisCollisionStorage {
    private static final String FILE = "racmc_novalis_collision";
    private static final String HEADER = "racmc-novalis-collision-v1\n";
    private static final String STAMP_ID = "novalis_collision_profile";
    private static final int MIN_X = -8;
    private static final int MAX_X = 8;
    private static final int MIN_Z = -13;
    private static final int MAX_Z = 5;
    private static final long MAX_METADATA = 128;
    private static final long MAX_CHUNK_NBT = 32L * 1024 * 1024;
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, RacMcConstants.MOD_ID);
    private static final java.util.function.Supplier<AttachmentType<String>> STAMP = ATTACHMENTS.register(STAMP_ID,
            () -> AttachmentType.builder(() -> "").serialize(Codec.STRING).build());

    private NovalisCollisionStorage() {}

    public static void register(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }

    public static boolean owns(ChunkPos pos) {
        return pos.x >= MIN_X && pos.x <= MAX_X && pos.z >= MIN_Z && pos.z <= MAX_Z;
    }

    static boolean contains(AABB bounds) {
        return bounds.minX >= (MIN_X + 1) * 16 && bounds.maxX < MAX_X * 16
                && bounds.minZ >= (MIN_Z + 1) * 16 && bounds.maxZ < MAX_Z * 16
                && bounds.minY >= 16 && bounds.maxY < 144;
    }

    public static void stamp(ChunkAccess chunk, NovalisCollisionIdentity identity) {
        chunk.setData(STAMP.get(), stamp(identity));
    }

    private static String stamp(NovalisCollisionIdentity identity) {
        return identity.profile() + ":" + identity.digest();
    }

    static NovalisCollisionIdentity read(Path world) throws IOException {
        Path file = world.resolve(FILE);
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return NovalisCollisionIdentity.NATIVE;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_METADATA) {
            throw new IOException("Invalid Novalis collision activation record");
        }
        String text = Files.readString(file, StandardCharsets.US_ASCII);
        if (!text.startsWith(HEADER) || !text.endsWith("\n")) {
            throw new IOException("Unrecognized Novalis collision activation record");
        }
        try {
            return new NovalisCollisionIdentity(NovalisCollisionIdentity.ORIGINAL,
                    text.substring(HEADER.length(), text.length() - 1));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid Novalis collision activation identity", invalid);
        }
    }

    static void activate(Path world, NovalisCollisionIdentity identity) throws IOException {
        if (!identity.original() || !Files.notExists(world.resolve(FILE), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Novalis collision activation already exists or is invalid");
        }
        Path temporary = Files.createTempFile(world, FILE, ".tmp");
        try {
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                var bytes = StandardCharsets.US_ASCII.encode(HEADER + identity.digest() + "\n");
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            Files.move(temporary, world.resolve(FILE), StandardCopyOption.ATOMIC_MOVE);
            if (!identity.equals(read(world))) throw new IOException("Novalis activation could not be verified");
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static Path regionDirectory(Path world) {
        return DimensionType.getStorageFolder(NovalisLevel.LEVEL, world).resolve("region");
    }

    static boolean hasRegionStorage(Path world) throws IOException {
        Path region = regionDirectory(world);
        if (Files.notExists(region, LinkOption.NOFOLLOW_LINKS)) return false;
        try (var entries = Files.list(region)) {
            return entries.findAny().isPresent();
        }
    }

    /** Check the bounded exterior under the world lock, before vanilla opens chunk storage for writing. */
    static void checkOwnership(Path world, NovalisCollisionIdentity identity) throws IOException {
        Path region = regionDirectory(world);
        for (int rx = MIN_X >> 5; rx <= MAX_X >> 5; rx++) {
            for (int rz = MIN_Z >> 5; rz <= MAX_Z >> 5; rz++) {
                Path path = region.resolve("r." + rx + "." + rz + ".mca");
                if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) continue;
                try (var chunks = new NovalisRegionReader(path, region)) {
                    for (int x = Math.max(MIN_X, rx << 5); x <= Math.min(MAX_X, (rx << 5) + 31); x++) {
                        for (int z = Math.max(MIN_Z, rz << 5); z <= Math.min(MAX_Z, (rz << 5) + 31); z++) {
                            ChunkPos pos = new ChunkPos(x, z);
                            try (var stream = chunks.read(pos)) {
                                if (stream != null) checkChunk(pos, NbtIo.read(stream, NbtAccounter.create(MAX_CHUNK_NBT)), identity);
                            }
                        }
                    }
                }
            }
        }
    }

    static void checkChunk(ChunkPos pos, CompoundTag root, NovalisCollisionIdentity identity) throws IOException {
        // Pre-1.18 vanilla encodes the status inside Level. Preserve unmarked legacy data.
        CompoundTag tag = root.contains("Level", Tag.TAG_COMPOUND) ? root.getCompound("Level") : root;
        String key = RacMcConstants.MOD_ID + ":" + STAMP_ID;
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
        if (!compatible) throw new IOException("Novalis collision ownership mismatch at chunk " + pos);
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
