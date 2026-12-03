package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.*;
import static com.github.giannigr.racmc.asset.level.Rac1LevelDecode.table;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.Rac1CrankRig;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.wad.WadFormatException;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Separate mechanism art; P141 scenery may still draw its original inert bolts. */
public record NovalisCrankArt(long generation, List<Instance> instances, Map<ClassKey, Mesh> meshes,
                              Map<TextureKey, List<Rac1Texture>> textures,
                              Map<Integer, Camera> cameras, Rac1CrankRig rig) {
    private static final Map<Integer, Integer> CLASSES = Map.of(
            296, 280, 297, 280, 683, 665, 684, 665, 685, 665, 686, 665, 672, 641);

    public NovalisCrankArt {
        instances = List.copyOf(instances);
        meshes = Map.copyOf(meshes);
        textures = Map.copyOf(textures);
        cameras = Map.copyOf(cameras);
    }

    /** Placement ordinals alone do not identify a Moby in an arbitrary scenery list. */
    public static boolean matches(Instance instance) {
        Integer clazz = CLASSES.get(instance.id());
        return instance.key().kind() == SceneryKind.MOBY
                && clazz != null && clazz == instance.key().id();
    }

    public static NovalisCrankArt read(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return read(Rac1LevelMedia.read(lease, Rac1ArtLevel.NOVALIS), lease);
    }

    static NovalisCrankArt read(Rac1LevelMedia source, Rac1MediaLease lease)
            throws AssetFormatException, IOException {
        var gameplay = source.gameplay();
        var placements = table(gameplay, 0x44, source.profile().mobys(), Rac1LevelMobys.STRIDE);
        var textures = new Rac1LevelTextures(source);
        var scenery = new Rac1LevelScenery(source, textures, new Rac1LevelLights(source));
        for (int id : CLASSES.keySet().stream().sorted().toList()) {
            lease.checkValid();
            int at = id * Rac1LevelMobys.STRIDE;
            int clazz = CLASSES.get(id);
            require(placements.getInt(at) == Rac1LevelMobys.STRIDE && placements.getInt(at + 0x18) == clazz,
                    "unexpected Novalis crank or target placement " + id);
            var key = new ClassKey(SceneryKind.MOBY, clazz);
            var mesh = scenery.meshes().get(key);
            if (mesh == null) {
                var entry = source.coreIndex().mobyClass(clazz);
                mesh = Rac1LevelMobys.mesh(scenery.blob(entry), entry, scenery, Rac1LevelMobys.tint(placements, at), -1);
                scenery.meshes().put(key, mesh);
            }
            int distance = placements.getInt(at + 0x20);
            require(distance >= 0 && distance <= 4096, "invalid crank draw distance");
            // These draws can leave the cells of their placed geometry.
            scenery.addInstance(id, key, Rac1LevelVisibility.ALWAYS_VISIBLE, distance,
                    Rac1LevelMobys.transform(placements, at), mesh, List.of());
        }
        var cameras = Map.of(296, readCamera(source, placements.getInt(296 * Rac1LevelMobys.STRIDE + 0x58), 0),
                297, readCamera(source, placements.getInt(297 * Rac1LevelMobys.STRIDE + 0x58), 1));
        var rig = Rac1CrankRig.read(source.assets());
        lease.checkValid();
        return new NovalisCrankArt(lease.generation(), scenery.instances(), scenery.meshes(),
                textures.textures(), cameras, rig);
    }

    private static Camera readCamera(Rac1LevelMedia source, int pvar, int expectedCuboid)
            throws AssetFormatException {
        var gameplay = source.gameplay();
        int table = gameplay.getInt(0x54), data = gameplay.getInt(0x58);
        long row = table + 8L * pvar;
        require(table > 0 && data > 0 && pvar >= 0 && fits(gameplay, row, 8), "missing crank camera parameters");
        int offset = gameplay.getInt((int) row);
        require(offset >= 0 && gameplay.getInt((int) row + 4) == 64 && fits(gameplay, data + (long) offset, 64),
                "invalid crank camera parameters");
        int parameters = data + offset;
        int cuboid = gameplay.getInt(parameters + 0x20);
        long at = gameplay.getInt(0x60) + 16L + cuboid * 0x80L;
        require(cuboid == expectedCuboid && gameplay.getInt(0x60) > 0 && fits(gameplay, at, 0x80),
                "missing crank camera cuboid");
        var record = slice(gameplay, (int) at, 0x80);
        double x = record.getFloat(0x30), y = record.getFloat(0x34), z = record.getFloat(0x38);
        double roll = record.getFloat(0x70), pitch = record.getFloat(0x74), yaw = record.getFloat(0x78);
        double start = gameplay.getFloat(parameters + 0x28), end = gameplay.getFloat(parameters + 0x2c);
        require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Math.abs(roll) <= Math.PI
                && Math.abs(pitch) <= Math.PI / 2 && Math.abs(yaw) <= Math.PI
                && start == 1 && (end == 0 || end == 1), "invalid crank camera transform or distance curve");
        return new Camera(x, y, z, roll, pitch, yaw, start, end);
    }

    /** Authored source Z-up centre, Euler angles in radians and Hermite parameters. */
    public record Camera(double x, double y, double z, double roll, double pitch, double yaw,
                         double startSlope, double endSlope) {}
}
