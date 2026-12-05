package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import net.minecraft.world.phys.Vec3;

/** Both verified L01 builds agree on the MOBY placements and scene anchor. */
public enum NovalisNpcSite {
    GADGETRON(3, 11, 169.951279, 140.435928, 59.999546, -2.208912, 0, "Gadgetron"),
    PLUMBER(901, 774, 251.523941, 187.857452, 95.568916, -.635225, 0, "Plumber"),
    // The Chairman is a scene actor. Row 905 is the dropship that triggers scenes 3/4, not his model.
    CHAIRMAN(-1, 811, 179.573639, 204.673615, 39.999954, 0, 0, "Chairman");

    private final Rac1AuthoredObjects.Key key;
    private final int classId;
    private final Vec3 source;
    private final double yaw;
    private final int idleSequence;
    private final String label;

    NovalisNpcSite(int row, int classId, double x, double y, double z, double yaw, int idleSequence, String label) {
        this.key = row < 0 ? null : new Rac1AuthoredObjects.Key(Rac1ArtLevel.NOVALIS.number(), row);
        this.classId = classId;
        this.source = new Vec3(x, y, z);
        this.yaw = yaw;
        this.idleSequence = idleSequence;
        this.label = label;
    }

    public int row() { return key == null ? -1 : key.row(); }
    public int classId() { return classId; }
    public Vec3 source() { return source; }
    public Vec3 anchor() { return NovalisLevel.sourceToWorld(source.x, source.y, source.z); }
    public float facing() { return NovalisLevel.sourceToWorldYaw(yaw); }
    public int idleSequence() { return idleSequence; }
    public String label() { return label; }
}
