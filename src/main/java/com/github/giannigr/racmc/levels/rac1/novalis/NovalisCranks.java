package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.gameplay.crank.CrankPlacement;
import java.util.Arrays;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Media-free L01 crank installation and links, keyed by zero-based source placements. */
public final class NovalisCranks {
    public static final List<CrankPlacement> PLACEMENTS = List.of(
            placement(296, 172.849899, 90.588112, 62, -1.005348,
                    new CrankPlacement.Camera(new Vec3(5.157265, 67.872501, 28.635111),
                            new Vec3(0, .070005, -1.129996), 1, 0), 683, 684),
            placement(297, 109.812523, 93.463760, 57, 1.226804,
                    new CrankPlacement.Camera(new Vec3(-42.992739, 68.802500, 38.625110),
                            new Vec3(0, .539987, 1.030006), 1, 1), 685, 686, 672));

    private NovalisCranks() {}

    public static ResourceLocation id(int sourcePlacement) {
        return ResourceLocation.fromNamespaceAndPath("racmc", "novalis/" + sourcePlacement);
    }

    private static CrankPlacement placement(int id, double x, double y, double z, double yaw,
            CrankPlacement.Camera camera, int... targets) {
        return new CrankPlacement(NovalisLevel.LEVEL.location(), id(id), NovalisLevel.sourceToWorld(x, y, z),
                NovalisLevel.sourceToWorldYaw(yaw), 1, new Vec3(1, 0, 0), new Vec3(0, 0, -1), .7875,
                Arrays.stream(targets).mapToObj(NovalisCranks::id).toList(), camera);
    }
}
