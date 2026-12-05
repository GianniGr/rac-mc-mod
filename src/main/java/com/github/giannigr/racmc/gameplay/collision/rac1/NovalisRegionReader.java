package com.github.giannigr.racmc.gameplay.collision.rac1;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFileVersion;

/** Ownership preflight must not open the region through vanilla's read/write storage. */
final class NovalisRegionReader implements AutoCloseable {
    private static final int SECTOR = 4096;
    private static final long MAX_EXTERNAL_SIZE = 32L * 1024 * 1024;
    private final RandomAccessFile file;
    private final Path directory;

    NovalisRegionReader(Path path, Path directory) throws IOException {
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS), "Invalid Novalis region");
        this.directory = directory;
        this.file = new RandomAccessFile(path.toFile(), "r");
    }

    DataInputStream read(ChunkPos pos) throws IOException {
        long length = file.length();
        if (length == 0) return null;
        require(length >= 2 * SECTOR, "Truncated Novalis region");
        int index = pos.getRegionLocalX() + 32 * pos.getRegionLocalZ();
        file.seek(index * 4L);
        int offset = file.readInt();
        if (offset == 0) return null;
        long start = (offset >>> 8) * (long) SECTOR;
        int allocation = (offset & 255) * SECTOR;
        require(start >= 2 * SECTOR && allocation >= SECTOR && start + 5 <= length,
                "Invalid Novalis chunk location");
        file.seek(start);
        int size = file.readInt();
        int compression = file.readUnsignedByte();
        require(size > 0 && size <= allocation - 4 && start + 4 + size <= length,
                "Invalid Novalis chunk length");
        RegionFileVersion version = RegionFileVersion.fromId(compression & 127);
        require(version != null, "Unknown Novalis chunk compression");
        InputStream input;
        if ((compression & 128) != 0) {
            Path external = directory.resolve("c." + pos.x + "." + pos.z + ".mcc");
            require(size == 1 && Files.isRegularFile(external, LinkOption.NOFOLLOW_LINKS)
                    && Files.size(external) <= MAX_EXTERNAL_SIZE, "Invalid external Novalis chunk");
            input = Files.newInputStream(external);
        } else {
            byte[] data = new byte[size - 1];
            file.readFully(data);
            input = new ByteArrayInputStream(data);
        }
        try {
            return new DataInputStream(version.wrap(input));
        } catch (IOException | RuntimeException failure) {
            input.close();
            throw failure;
        }
    }

    private static void require(boolean valid, String message) throws IOException {
        if (!valid) throw new IOException(message);
    }

    @Override public void close() throws IOException {
        file.close();
    }
}
