package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.u8;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.view;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Lift;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Route;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Verified original L05 class-877 hull and controls; use the same lease as baked terrain preparation. */
public final class RilgarLiftMedia {
    private static final String HULL = "c950f28f48472615d47e01afcd7a4652f00ebb0ca434f7d5c3413e44dc5e800e";
    private static final int CLASS = 877;
    private static final int VERTICES = 85;
    private static final int FACES = 152;
    private static final int VERTEX_BYTES = VERTICES * 8;

    private RilgarLiftMedia() {}

    /** In-memory binding to the same baked mesh instance that later attaches to the exact level. */
    public static final class Definition {
        private final Route route;
        private final List<Triangle> triangles;
        private final State initial;
        private final TriangleMesh baked;

        private Definition(Route route, List<Triangle> triangles, State initial, TriangleMesh baked) {
            this.route = route;
            this.triangles = triangles;
            this.initial = initial;
            this.baked = baked;
        }

        public Route route() { return route; }
        public List<Triangle> triangles() { return triangles; }
        public State initial() { return initial; }
        public TriangleMesh baked() { return baked; }
    }

    public static List<Definition> prepare(Rac1MediaLease lease, Rac1StaticCollision.Result baked) throws Exception {
        var digest = switch (lease.revision()) {
            case NTSC_U_V1_00 -> "a0226a173625fe984499a950411b09a7680ad9985c8d01e0d82049ef3ca2aca9";
            case PAL_V2_00 -> "10576504f52732850b2ec61444078262263a07b6cc2902ad4505f475c303ecc1";
            default -> throw new AssetFormatException("Unsupported class-877 media");
        };
        require(digest.equals(baked.geometrySha256()), "Unverified Rilgar lift baked geometry");
        var media = Rac1LevelMedia.read(lease, Rac1ArtLevel.RILGAR_RACE_COURSE);
        var blob = view(media.assets().classBlob(media.coreIndex().mobyClass(CLASS).offset()));
        List<Triangle> hull = hull(blob);
        var game = media.gameplay();
        var actors = Rac1LevelDecode.table(game, 0x44, media.profile().mobys(), Rac1LevelMobys.STRIDE);
        int cuboids = game.getInt(0x60);
        require(game.getInt(cuboids) > 73, "Missing class-877 yaw cuboids");
        int paths = game.getInt(0x70);
        require(game.getInt(paths) > 94, "Missing class-877 confinement path");
        int offsets = game.getInt(paths + 4);
        var splineData = slice(game, paths + offsets, game.getInt(paths + 8));
        require(splineData.getInt(game.getInt(paths + 16 + 4 * 94)) == 17, "Unexpected class-877 confinement path");
        var result = new ArrayList<Definition>();
        for (Lift id : Lift.values()) {
            var actor = slice(actors, id.row * Rac1LevelMobys.STRIDE, Rac1LevelMobys.STRIDE);
            require(actor.getInt(0xc) == id.uid && actor.getInt(0x18) == CLASS && actor.getFloat(0x1c) == 1
                    && actor.getFloat(0x3c) == 0 && actor.getFloat(0x40) == 0, "Unexpected class-877 placement");
            int entry = game.getInt(0x54) + actor.getInt(0x58) * 8;
            ByteBuffer pvar = slice(game, game.getInt(0x58) + game.getInt(entry), game.getInt(entry + 4));
            require(pvar.remaining() == 0x90 && pvar.getInt(0x68) == 94 && pvar.getInt(0x6c) == id.cuboid
                    && digest(pvar).equals(pvarDigest(id)), "Unverified class-877 controls");
            var cube = slice(game, cuboids + 16 + id.cuboid * 128, 128);
            var route = new Route(id, actor.getFloat(0x30), actor.getFloat(0x34),
                    pvar.getFloat(0x64), pvar.getFloat(0x60), actor.getFloat(0x44), cube.getFloat(0x78));
            require(actor.getFloat(0x38) == route.bottom() && matchesRetainedPlacement(route),
                    "Unexpected class-877 authored transform");
            result.add(new Definition(route, hull, State.initial(pvar.getFloat(0x70), pvar.getFloat(0x88)), baked.mesh()));
        }
        lease.checkValid();
        return List.copyOf(result);
    }

    private static List<Triangle> hull(ByteBuffer blob) throws AssetFormatException {
        int address = blob.getInt(0x10);
        var data = slice(blob, address, 16 + VERTEX_BYTES + FACES * 4);
        require(data.getInt(0) == 0 && data.getInt(4) == 0 && data.getInt(8) == FACES * 4
                && data.getInt(12) == VERTEX_BYTES && digest(data).equals(HULL)
                && blob.getFloat(0x24) == .1625f, "Unverified class-877 hull");
        var points = new ArrayList<Vec3>();
        double scale = blob.getFloat(0x24) * RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT / 1024;
        for (int i = 0; i < VERTICES; i++) {
            int at = 16 + i * 8;
            points.add(RilgarCourseTransform.sourceToWorldDirection(data.getShort(at),
                    data.getShort(at + 2), data.getShort(at + 4)).scale(scale));
        }
        var faces = new ArrayList<Triangle>();
        for (int i = 0; i < FACES; i++) {
            int at = 16 + VERTEX_BYTES + i * 4;
            int a = u8(data, at), b = u8(data, at + 1), c = u8(data, at + 2);
            require(a < VERTICES && b < VERTICES && c < VERTICES && u8(data, at + 3) == 31,
                    "Invalid class-877 face");
            faces.add(new Triangle(points.get(a), points.get(c), points.get(b)));
        }
        return List.copyOf(faces);
    }

    private static String pvarDigest(Lift lift) {
        return switch (lift) {
            case DISTRICT -> "0a9da639ceafe0b5ec6de5897ac8552088d62175692afd1608535916e99012bd";
            case PLAZA -> "d70a4bd3070d2e9a77d145a5e936ca7204837bf00c8b84b0f621b3aec373a9c6";
            case SEWER -> "d5580631dee8959784c3c7cef4cf883f6e526421d3a7b1bfe61595c2b4e1aae2";
        };
    }

    private static boolean matchesRetainedPlacement(Route route) {
        return switch (route.lift()) {
            case DISTRICT -> route.x() == 408.429993f && route.y() == 332.269989f
                    && route.signedTurn() == 3.114707708f;
            case PLAZA -> route.x() == 295 && route.y() == 260 && route.signedTurn() == -(float) Math.PI
                    && route.homeYaw() == (float) Math.PI / 2;
            case SEWER -> route.x() == 252.929993f && route.y() == 237.449997f
                    && route.signedTurn() == -2.369768381f;
        };
    }

    private static String digest(ByteBuffer data) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            sha.update(data.duplicate());
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
