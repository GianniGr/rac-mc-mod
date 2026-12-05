package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Archive;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;

/** Level 03 gameplay section 0x74: three open, downhill, two-point grind paths. */
public final class KerwanCableMedia {
    private static final int ROWS = 3;

    private KerwanCableMedia() {}

    public static List<KerwanCableLayout.Route> prepare(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) throws Exception {
        if (profile != KerwanLevel.ORIGINAL_COLLISION) return List.of();
        return prepareFromSource(profile, collision, Rac1LevelReader.select(
                Rac1ArtLevel.KERWAN.number(), Slice.SERVER_COLLISION, lease));
    }

    public static List<KerwanCableLayout.Route> prepareFromSource(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1LevelReader.Source source) throws Exception {
        if (profile != KerwanLevel.ORIGINAL_COLLISION) return List.of();
        source.verifyKerwanCableSource();
        var routes = fit(profile, collision.mesh(), source.grindPaths());
        source.lease().checkValid();
        return routes;
    }

    static List<KerwanCableLayout.Route> fit(OriginalCollisionProfile profile, TriangleMesh mesh,
            ByteBuffer gameplay, String verifiedEdition) throws AssetFormatException, IOException {
        var archive = new Archive(LevelId.rac1(Rac1ArtLevel.KERWAN), verifiedEdition);
        return fit(profile, mesh, Rac1GrindPathSource.decode(archive, gameplay));
    }

    private static List<KerwanCableLayout.Route> fit(OriginalCollisionProfile profile, TriangleMesh mesh,
            Optional<Rac1GrindPathSource.Table> paths) throws AssetFormatException, IOException {
        var table = paths
                .orElseThrow(() -> new AssetFormatException("RaC1 level: Missing Kerwan cable table."));
        require(table.paths().size() == ROWS, "Unexpected Kerwan cable table");
        var routes = new ArrayList<KerwanCableLayout.Route>(ROWS);
        for (var path : table.paths()) {
            require(!path.closed() && path.vertices().size() == 2, "Invalid open Kerwan cable spline");
            Vec3 from = worldPoint(path.vertices().getFirst().position());
            Vec3 to = worldPoint(path.vertices().getLast().position());
            Vec3 center = worldPoint(path.sphere().centre());
            double radius = path.sphere().radius() * KerwanLevel.BLOCKS_PER_SOURCE_UNIT;
            require(radius > 0 && radius < 128, "Invalid Kerwan cable contact sphere");
            routes.add(KerwanCableLayout.fit(profile, mesh, path.key().index(), from, to, center, radius));
        }
        return List.copyOf(routes);
    }

    private static Vec3 worldPoint(Point point) throws AssetFormatException {
        var source = new Vec3(point.x(), point.y(), point.z());
        require(Rac1CollisionProfile.Transform.bounded(source), "Invalid Kerwan cable position");
        return KerwanLevel.sourceToWorld(source.x, source.y, source.z);
    }
}
