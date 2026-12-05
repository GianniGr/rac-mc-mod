package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelMobys.affine;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomProps;
import java.nio.ByteBuffer;
import java.util.List;

/** Level-loader ship and generated arms for the original reciprocal Novalis pads. */
final class NovalisLevelExtras {
    private static final int OUTER_PAD = 961;
    private static final int GOLD_PAD = 962;
    private static final int SHIP = 531;
    private static final int ARM = 315;

    private NovalisLevelExtras() {}

    static void read(Rac1LevelMedia source, Rac1LevelScenery scenery, ByteBuffer placements)
            throws AssetFormatException {
        NovalisRoomProps.verifyPads(source.gameplay(), placements);
        addShip(source, scenery);
        addArms(source, scenery, placements);
    }

    private static void addShip(Rac1LevelMedia source, Rac1LevelScenery scenery) throws AssetFormatException {
        // Level-loader spawn, not a row in the gameplay Moby table. ReRAC moby_update_catalogue.md.
        var gameplay = source.gameplay();
        int at = gameplay.getInt(0);
        require(at > 0 && fits(gameplay, at, 0x3c), "missing ship settings");
        double x = gameplay.getFloat(at + 0x2c), y = gameplay.getFloat(at + 0x30);
        double z = gameplay.getFloat(at + 0x34), yaw = gameplay.getFloat(at + 0x38);
        require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Double.isFinite(yaw)
                && x > 0, "invalid landed ship transform");
        var entry = source.coreIndex().mobyClass(SHIP);
        var key = new ClassKey(SceneryKind.MOBY, SHIP);
        var tint = new Rac1LevelMobys.Tint(64, 64, 64, 0);
        var mesh = Rac1LevelMobys.mesh(scenery.blob(entry), entry, scenery, tint, 1);
        scenery.meshes().put(key, mesh);
        scenery.addInstance(source.profile().mobys(), key, Rac1LevelVisibility.ALWAYS_VISIBLE, 255,
                affine(x, y, z, 0, 0, yaw, 1, 1), mesh, List.of());
    }

    private static void addArms(Rac1LevelMedia source, Rac1LevelScenery scenery, ByteBuffer placements)
            throws AssetFormatException {
        var entry = source.coreIndex().mobyClass(ARM);
        var key = new ClassKey(SceneryKind.MOBY, ARM);
        var tint = new Rac1LevelMobys.Tint(17, 17, 17, 4);
        var mesh = Rac1LevelMobys.mesh(scenery.blob(entry), entry, scenery, tint, -1);
        scenery.meshes().put(key, mesh);
        var gameplay = source.gameplay();
        int table = gameplay.getInt(0x54), data = gameplay.getInt(0x58);
        for (int parent = OUTER_PAD; parent <= GOLD_PAD; parent++) {
            int at = parent * Rac1LevelMobys.STRIDE;
            int pvar = placements.getInt(at + 0x58);
            require(table > 0 && data > 0 && pvar >= 0 && fits(gameplay, table + (long) pvar * 8, 8),
                    "missing pad arm pvars");
            int row = table + pvar * 8;
            int offset = gameplay.getInt(row), length = gameplay.getInt(row + 4);
            require(offset >= 0 && length == 0x50 && fits(gameplay, data + (long) offset, length),
                    "invalid pad arm pvar extent");
            var pose = slice(gameplay, data + offset, length);
            double spread = pose.getFloat(0x20), tilt = pose.getFloat(0x24);
            require(spread >= 0 && spread <= 1 && tilt >= 0 && tilt <= 1, "invalid pad arm pose");
            for (int arm = 0; arm < 3; arm++) {
                var transform = armTransform(placements.getFloat(at + 0x30), placements.getFloat(at + 0x34),
                        placements.getFloat(at + 0x38), placements.getFloat(at + 0x44), arm, spread, tilt);
                scenery.addInstance(source.profile().mobys() + 1 + (parent - OUTER_PAD) * 3 + arm, key,
                        Rac1LevelVisibility.ALWAYS_VISIBLE, 64, transform, mesh, List.of(), parent);
            }
        }
    }

    static Transform armTransform(double x, double y, double z, double padYaw, int arm, double spread, double tilt) {
        double yaw = padYaw + arm * (2 * Math.PI / 3);
        double pitch = Math.toRadians(-20);
        double distance = spread * 2.4 - 1.2;
        // The retail matrix stores the transformed +X axis as row zero. Our affine transforms
        // store one output coordinate per row, so the same direction is the first column.
        var radial = affine(0, 0, 0, 0, pitch, yaw, 1, 1);
        return affine(x + distance * radial.xx(), y + distance * radial.yx(), z - 0.4 + distance * radial.zx(),
                0, pitch - tilt * Math.PI / 3, yaw, 1, 1);
    }
}
