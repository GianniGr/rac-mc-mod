package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import com.github.giannigr.racmc.gameplay.mechanism.MechanismTrack;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** L01 receiver tracks keyed by source placement, independently of live entities or chunk tracking. */
public final class NovalisMechanismTracks {
    // Solid gameplay proxies, in class-relative units. Neither draw meshes nor collision
    // faces are needed to load these. The door halves share a panel profile and meet at their
    // inner edges; the overhead receiver is stepped so its hinge does not fill the whole recess.
    private static final List<AABB> SLIDING_PANEL = List.of(new AABB(-2.35, -.82, 0, .02, -.01, 4.76));
    private static final List<AABB> PIVOTING_PANEL = List.of(
            new AABB(-.85, -.75, -.4, 1.3, .85, .45),
            new AABB(-.85, -.35, -3.4, 1.45, 2.15, -.4),
            new AABB(-.8, .45, -5.7, 1.45, 2.8, -3.4),
            new AABB(-.65, 1.15, -6.9, 1.3, 2.45, -5.7));

    public static final List<Receiver> RECEIVERS = List.of(
            slider(683, 296, 174.561996, 87.790001, 62, .610865, 1.1, 173, 87),
            slider(684, 296, 175, 87, 62, -2.530727, 1.1, 176.274002, 87.891998),
            slider(685, 297, 112.725998, 100.975998, 57, 2.879793, 1.25, 114.384003, 100.334999),
            slider(686, 297, 113, 102, 57, -.261799, 1.25, 111.292, 102.458),
            new Receiver(672, 641, 297, new MechanismTrack(pose(153.835007, 136, 66.815002, -.889769, 1),
                    Vec3.ZERO, Math.toRadians(75.745003), PIVOTING_PANEL)));

    private NovalisMechanismTracks() {}

    public record Receiver(int placement, int sourceClass, int crankPlacement, MechanismTrack track) {}

    private static Receiver slider(int placement, int crank, double x, double y, double z, double yaw,
                                   double scale, double endX, double endY) {
        return new Receiver(placement, 665, crank, new MechanismTrack(pose(x, y, z, yaw, scale),
                NovalisLevel.sourceToWorldDirection(endX - x, endY - y, 0)
                        .scale(NovalisLevel.BLOCKS_PER_SOURCE_UNIT), 0, SLIDING_PANEL));
    }

    private static MechanismTrack.Pose pose(double x, double y, double z, double yaw, double scale) {
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        return new MechanismTrack.Pose(NovalisLevel.sourceToWorld(x, y, z),
                NovalisLevel.sourceToWorldDirection(cos, sin, 0),
                NovalisLevel.sourceToWorldDirection(-sin, cos, 0),
                NovalisLevel.sourceToWorldDirection(0, 0, 1), scale * NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
    }
}
