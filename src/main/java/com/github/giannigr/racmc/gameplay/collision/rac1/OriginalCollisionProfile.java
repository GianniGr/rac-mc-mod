package com.github.giannigr.racmc.gameplay.collision.rac1;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.util.Objects;
import java.util.Set;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Level-local inputs to original terrain admission. Bump version when generation or the mesh changes. */
public record OriginalCollisionProfile(ResourceKey<Level> level, int version, Footprint footprint,
                                       Set<String> digests, Loader loader) {
    public OriginalCollisionProfile {
        Objects.requireNonNull(level);
        Objects.requireNonNull(footprint);
        Objects.requireNonNull(loader);
        digests = Set.copyOf(digests);
        if (version < 1 || digests.isEmpty() || digests.stream().anyMatch(digest -> !digest.matches("[0-9a-f]{64}"))) {
            throw new IllegalArgumentException("Invalid original collision profile identity");
        }
    }

    public OriginalCollisionProfile(ResourceKey<Level> level, int version, Footprint footprint,
            Set<String> digests, int sourceLevel, Rac1CollisionProfile sourceProfile) {
        this(level, version, footprint, digests, lease -> Rac1StaticCollision.load(lease, sourceLevel, sourceProfile));
    }

    @FunctionalInterface
    public interface Loader {
        Rac1StaticCollision.Result load(Rac1MediaLease lease) throws Exception;
    }

    public record Footprint(int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ, int minY, int maxY) {
        public Footprint {
            if (minChunkX > maxChunkX || minChunkZ > maxChunkZ || minY >= maxY) {
                throw new IllegalArgumentException("Invalid original collision footprint");
            }
        }

        public boolean owns(ChunkPos chunk) {
            return chunk.x >= minChunkX && chunk.x <= maxChunkX && chunk.z >= minChunkZ && chunk.z <= maxChunkZ;
        }

        public boolean contains(AABB bounds) {
            return bounds.minX >= minChunkX * 16.0 && bounds.maxX < (maxChunkX + 1.0) * 16
                    && bounds.minZ >= minChunkZ * 16.0 && bounds.maxZ < (maxChunkZ + 1.0) * 16
                    && bounds.minY >= minY && bounds.maxY < maxY;
        }
    }
}
