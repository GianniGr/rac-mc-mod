package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Synthetic test faces exercising the production pose and sweep; not retail geometry. */
public final class ChairmanBridgeTriangleFixture {
    private ChairmanBridgeTriangleFixture() {}

    public static NovalisChairmanBridgeMedia.Geometry geometry() {
        double x = 173.753998, y = 174.733994, z = 40.785999;
        var a = new NovalisChairmanBridgePose.Half(869, Rac1LevelMobys.affine(x, y, z, 0, 0, 1.234524, 1, 1),
                1.234524);
        var b = new NovalisChairmanBridgePose.Half(870, Rac1LevelMobys.affine(x, y, z, 0, 0, -1.907069, 1, 1),
                -1.907069);
        return new NovalisChairmanBridgeMedia.Geometry(List.of(a, b), List.of(
                new Triangle(new Vec3(1, -.4, 0), new Vec3(2, -.4, 0), new Vec3(1, .4, 0))));
    }

    public static NovalisChairmanBridgeMedia.Endpoint endpoint(Rac1ExplosiveHits.Geometry receiver)
            throws AssetFormatException {
        var sample = geometry().frame(0);
        var faces = new ArrayList<Triangle>(120);
        for (var face : sample.faces()) {
            for (int i = 0; i < 60; i++) faces.add(face);
        }
        return new NovalisChairmanBridgeMedia.Endpoint(new NovalisChairmanBridgeMedia.Frame(sample.poses(), faces),
                receiver);
    }
}
