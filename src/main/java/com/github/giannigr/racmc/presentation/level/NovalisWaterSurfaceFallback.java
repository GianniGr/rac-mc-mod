package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Material;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.WaterLayer;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.WaterMotion;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelVisibility;
import com.github.giannigr.racmc.presentation.level.NovalisLevelScene.Part;
import com.github.giannigr.racmc.presentation.level.NovalisLevelWaterRender.Layer;
import com.github.giannigr.racmc.presentation.level.NovalisLevelWaterRender.Point;
import com.github.giannigr.racmc.presentation.level.NovalisLevelWaterRender.Surface;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisWaterVolume;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4dc;
import org.joml.Vector3d;

/** Covers bed-backed liquid where no nearby authored strip or ripple patch provides the surface. */
final class NovalisWaterSurfaceFallback {
    private static final double COVERAGE_HEIGHT = .75;
    private static final int SUBDIVISIONS = 2;

    private NovalisWaterSurfaceFallback() {}

    static List<Surface> prepare(NovalisWaterVolume water, List<Rac1LevelArt.Water> authored,
            Matrix4dc sourceToWorld, Vec3 origin, double blocksPerUnit) throws InterruptedException {
        if (authored.isEmpty()) return List.of();
        var texture = authored.getFirst().layers().getFirst().texture();
        var layers = List.of(new Layer(new WaterLayer(texture, 88, -.0016f, 1, 0),
                new Material(texture, false, false, 0, Alpha.BLEND, false)));
        var original = authoredSurfaces(authored, sourceToWorld);
        var fallback = new ArrayList<Surface>();
        for (var triangle : water.ceilings()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            var points = new ArrayList<Point>();
            appendUncovered(points, water, original, origin, triangle.a(), triangle.b(), triangle.c(), SUBDIVISIONS);
            if (!points.isEmpty()) {
                var bounds = new AABB(triangle.a(), triangle.b()).minmax(new AABB(triangle.c(), triangle.c()));
                var part = new Part(-1, bounds, Rac1LevelVisibility.ALWAYS_VISIBLE, 400 * blocksPerUnit);
                fallback.add(new Surface(part, List.copyOf(points), layers, WaterMotion.STATIC, 1, 0, 0, 0xff8b8b8b));
            }
        }
        return List.copyOf(fallback);
    }

    private static TriangleMesh authoredSurfaces(List<Rac1LevelArt.Water> authored, Matrix4dc sourceToWorld) {
        var faces = new ArrayList<Triangle>();
        for (var surface : authored) {
            var vertices = surface.vertices().stream().map(vertex -> {
                var position = sourceToWorld.transformPosition(new Vector3d(vertex.x(), vertex.y(),
                        (vertex.z0() + vertex.z1()) * .5));
                return new Vec3(position.x, position.y, position.z);
            }).toList();
            for (int i = 2; i < vertices.size(); i++) {
                var a = vertices.get(i - 2);
                var b = vertices.get(i - 1);
                var c = vertices.get(i);
                if (b.subtract(a).cross(c.subtract(a)).lengthSqr() > 1e-10) faces.add(new Triangle(a, b, c));
            }
        }
        return new TriangleMesh(faces);
    }

    private static void appendUncovered(List<Point> points, NovalisWaterVolume water, TriangleMesh original,
            Vec3 origin, Vec3 a, Vec3 b, Vec3 c, int remaining) {
        if (remaining > 0) {
            var ab = a.lerp(b, .5);
            var bc = b.lerp(c, .5);
            var ca = c.lerp(a, .5);
            appendUncovered(points, water, original, origin, a, ab, ca, remaining - 1);
            appendUncovered(points, water, original, origin, ab, b, bc, remaining - 1);
            appendUncovered(points, water, original, origin, ca, bc, c, remaining - 1);
            appendUncovered(points, water, original, origin, ab, bc, ca, remaining - 1);
            return;
        }
        var center = a.add(b).add(c).scale(1.0 / 3);
        if (!water.contains(center.add(0, -.01, 0)) || original.clip(center.add(0, COVERAGE_HEIGHT, 0),
                center.add(0, -COVERAGE_HEIGHT, 0)).isPresent()) return;
        var first = point(a, origin);
        if (!points.isEmpty()) {
            points.add(points.getLast());
            points.add(first);
        }
        points.add(first);
        points.add(point(b, origin));
        points.add(point(c, origin));
    }

    private static Point point(Vec3 world, Vec3 origin) {
        Vec3 local = world.subtract(origin);
        float y = (float) local.y;
        return new Point((float) local.x, y, y, (float) local.z,
                (float) (world.x * .2), (float) (-world.z * .2), 0);
    }
}
