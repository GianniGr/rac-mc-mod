package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisVisitAnchor.Phase;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisExteriorRoute.RoutePoint;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Source-backed checkpoint IDs. The save supplies no coordinates. */
enum PlanetCheckpoint {
    // Novalis class 805 rows 906–908, plus the separate Chairman receipt (row 905).
    NOVALIS_LANDING("novalis/landing", Phase.EXTERIOR,
            novalis(162.5, 136.39999390, 60), 1.57079637,
            novalisTrigger(164.98233032, 130.61619568, 61.75465012, 16.41983, 18.85520, 5.56504, 1.484164)),
    NOVALIS_CRATER("novalis/crater", Phase.EXTERIOR,
            novalis(159.50531006, 208.44345093, 40), -.25802854,
            novalisTrigger(159.50531006, 208.44345093, 40, 2, 8, 8, -.32233185)),
    NOVALIS_WATERWORKS("novalis/waterworks", Phase.EXTERIOR,
            novalis(254.51292419, 183.20472717, 95.578125), 2.52748823,
            novalisTrigger(254.51292419, 183.20472717, 95.57948303, 20, 3.5, 1, 0)),
    CHAIRMAN("novalis/chairman_checkpoint", Phase.EXTERIOR,
            novalis(162.5, 136.39999390, 60), 1.68162799, null),
    // Aridia class 805 row 709 / cuboid 0, near the Skid route.
    ARIDIA_CANYON("aridia/canyon", Phase.ARIDIA,
            AridiaLevel.sourceToWorld(191.26690674, 126.43125916, 25.25), -1.02873743,
            new Trigger(AridiaLevel.sourceToWorld(192.29801941, 126.48590851, 24.69413185),
                    12.20250, 6.93717, 10.37120628, .27899489));

    final String id;
    final RoutePoint pose;
    private final Phase phase;
    private final @Nullable Trigger trigger;

    PlanetCheckpoint(String id, Phase phase, Vec3 feet, double yaw, @Nullable Trigger trigger) {
        this.id = id;
        this.phase = phase;
        this.pose = new RoutePoint(feet, NovalisLevel.sourceToWorldYaw(yaw));
        this.trigger = trigger;
    }

    static @Nullable PlanetCheckpoint read(String id, Phase phase) {
        for (var site : values()) {
            if (site.id.equals(id) && (site.phase == phase
                    || site.phase == Phase.EXTERIOR && phase == Phase.LINKED_ROOM)) return site;
        }
        return null;
    }

    static @Nullable PlanetCheckpoint inside(Phase phase, Vec3 feet) {
        if (phase != Phase.EXTERIOR && phase != Phase.ARIDIA) return null;
        for (var site : values()) {
            if (site.phase == phase && site.trigger != null && site.trigger.contains(feet)) return site;
        }
        return null;
    }

    boolean appliesTo(Phase phase) {
        return this.phase == phase;
    }

    private static Vec3 novalis(double x, double y, double z) {
        return NovalisLevel.sourceToWorld(x, y, z);
    }

    private static Trigger novalisTrigger(double x, double y, double z, double u, double v, double height, double yaw) {
        double scale = NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
        return new Trigger(novalis(x, y, z), u * scale, v * scale, height * scale, yaw);
    }

    private record Trigger(Vec3 center, double u, double v, double height, double yaw) {
        boolean contains(Vec3 feet) {
            double x = feet.x - center.x;
            double y = center.z - feet.z;
            return Math.abs(feet.y - center.y) <= height
                    && Math.abs(x * Math.cos(yaw) + y * Math.sin(yaw)) <= u
                    && Math.abs(y * Math.cos(yaw) - x * Math.sin(yaw)) <= v;
        }
    }
}
