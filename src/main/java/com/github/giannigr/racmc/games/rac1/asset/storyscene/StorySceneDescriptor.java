package com.github.giannigr.racmc.games.rac1.asset.storyscene;

import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.util.List;
import java.util.Objects;

/** Expected directory and allocation bounds for one scene on one verified revision. */
public record StorySceneDescriptor(
        Rac1DiscRevision revision, int level, int scene, String name,
        int ticksPerSecond, int stride, int endTick, int chunkDirectoryOffset,
        List<Integer> actorClasses, List<ChunkRange> chunks, int sentinelSector,
        List<SpeechRange> speech, int speechRate) {
    public record ChunkRange(int sector, int sectors, int decodedBytes) {}
    /** Sector zero with zero sectors denotes an optional absent track. */
    public record SpeechRange(int sector, int sectors) {}

    public StorySceneDescriptor {
        Objects.requireNonNull(revision);
        actorClasses = List.copyOf(actorClasses);
        chunks = List.copyOf(chunks);
        speech = List.copyOf(speech);
        if (level < 0 || level >= Rac1LevelAssets.LEVEL_COUNT || scene < 0 || scene >= 15
                || ticksPerSecond < 1 || ticksPerSecond > 120 || stride < 2 || stride > 256
                || (stride & 1) != 0 || endTick < 1 || endTick > Short.MAX_VALUE
                || (chunkDirectoryOffset != 0x18 && chunkDirectoryOffset != 0x134)
                || chunks.size() != (endTick + stride - 1) / stride || chunks.size() > 70
                || actorClasses.size() > 32 || actorClasses.stream().anyMatch(id -> id < 0)
                || speech.size() != 5 || speechRate < 8000 || speechRate > 48000 || sentinelSector <= 0) {
            throw new IllegalArgumentException("Invalid story scene descriptor");
        }
        for (int i = 0; i < chunks.size(); i++) {
            ChunkRange chunk = chunks.get(i);
            int next = i + 1 == chunks.size() ? sentinelSector : chunks.get(i + 1).sector();
            if (chunk.sector() <= 0 || chunk.sectors() <= 0 || chunk.sectors() > 512
                    || (long) chunk.sector() + chunk.sectors() != next
                    || chunk.decodedBytes() < 20 || chunk.decodedBytes() > 1024 * 1024) {
                throw new IllegalArgumentException("Invalid story scene chunk range");
            }
        }
        for (SpeechRange range : speech) {
            if (range.sector() < 0 || range.sectors() < 0 || range.sectors() > 2048
                    || (range.sector() == 0) != (range.sectors() == 0)) {
                throw new IllegalArgumentException("Invalid story scene speech range");
            }
        }
    }

    public String displayName() {
        return name == null || name.isBlank() ? "L%02d S%d".formatted(level, scene) : name;
    }
}
