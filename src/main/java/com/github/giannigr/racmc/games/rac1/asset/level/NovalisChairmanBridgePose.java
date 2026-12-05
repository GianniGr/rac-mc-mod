package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismTrack;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.nio.ByteBuffer;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Class 746's two exact authored placements and its rigid source-space pose. */
public final class NovalisChairmanBridgePose {
    public static final int MOBY_CLASS = 746;
    public static final int FIRST_HALF = 869;
    public static final int SECOND_HALF = 870;
    private static final double MAX_PITCH = Float.intBitsToFloat(0x3f20d97c);
    private static final double PIVOT_OFFSET = 11;

    record Half(int row, Rac1LevelArt.Transform rest, double yaw) {
        /** The same placed transform applies to local art vertices and local contact geometry. */
        Rac1LevelArt.Transform sample(double raise) {
            if (!MechanismTrack.validProgress(raise)) {
                throw new IllegalArgumentException("Invalid Chairman bridge raise");
            }
            double pitch = raise * MAX_PITCH;
            double shift = PIVOT_OFFSET * Math.sin(pitch);
            return Rac1LevelMobys.affine(rest.x() + Math.cos(yaw) * shift, rest.y() + Math.sin(yaw) * shift,
                    rest.z() - PIVOT_OFFSET + PIVOT_OFFSET * Math.cos(pitch), 0, pitch, yaw, 1, 1);
        }
    }

    private NovalisChairmanBridgePose() {}

    static double worldRadius(Vec3 point) {
        return Math.hypot(point.x, point.z + PIVOT_OFFSET) * NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
    }

    static double pitchSpan(double oldRaise, double newRaise) {
        return Math.abs(oldRaise - newRaise) * MAX_PITCH;
    }

    static List<Half> readPair(ByteBuffer rows) throws AssetFormatException {
        return List.of(readHalf(rows, FIRST_HALF, 508, 1.234524), readHalf(rows, SECOND_HALF, 518, -1.907069));
    }

    private static Half readHalf(ByteBuffer rows, int row, int uid, double expectedYaw) throws AssetFormatException {
        var placement = Rac1MobyPlacement.decode(Rac1ArtLevel.NOVALIS, rows, row);
        var pose = placement.sourcePose();
        int at = row * Rac1LevelMobys.STRIDE;
        double yaw = rows.getFloat(at + 0x44);
        require(placement.classId() == MOBY_CLASS && rows.getInt(at + 0x0c) == uid
                && Math.abs(yaw - expectedYaw) < 1e-6
                && Math.abs(pose.x() - 173.753998) < 1e-5 && Math.abs(pose.y() - 174.733994) < 1e-5
                && Math.abs(pose.z() - 40.785999) < 1e-5
                && rows.getFloat(at + 0x1c) == 1 && rows.getFloat(at + 0x3c) == 0
                && rows.getFloat(at + 0x40) == 0 && (rows.getInt(at + 0x60) & 0x8000) == 0,
                "Unexpected Chairman bridge placement " + row);
        return new Half(row, pose, yaw);
    }
}
