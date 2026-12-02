package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import net.minecraft.Util;

public final class NovalisCollisionMedia {
    public static final long LOAD_TIMEOUT_SECONDS = 90;
    private static final String SUPPORTED_GEOMETRY =
            "27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e";

    public record Prepared(NovalisCollisionIdentity identity, TriangleMesh mesh) {}

    @FunctionalInterface
    public interface Source {
        Rac1MediaLease lease() throws IOException;
    }

    private NovalisCollisionMedia() {}

    public static Prepared load(Source source) throws Exception {
        try (var lease = source.lease()) {
            var collision = Rac1StaticCollision.load(lease, NovalisLevel.SOURCE_LEVEL_ID, NovalisLevel.EXTERIOR_COLLISION);
            if (!SUPPORTED_GEOMETRY.equals(collision.geometrySha256())) {
                throw new IOException("Verified Novalis collision is not supported by this terrain profile");
            }
            if (collision.solidBounds().filter(NovalisCollisionStorage::contains).isEmpty()) {
                throw new IOException("Original Novalis collision lies outside its supported exterior");
            }
            lease.checkValid();
            return new Prepared(new NovalisCollisionIdentity(NovalisCollisionIdentity.ORIGINAL,
                    collision.geometrySha256()), collision.mesh());
        }
    }

    static Prepared await(Source source) throws Exception {
        var load = Util.backgroundExecutor().submit(() -> load(source));
        try {
            return load.get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            load.cancel(true);
        }
    }
}
