package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.CanopyGeometry;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.TrailPair;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Vec4;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Ship-local attachments and world-space ribbons, in source axes. */
final class ShipTravelEffects {
    private static final int TRAIL_SAMPLES = 32;
    private static final int TRAIL_MASK = TRAIL_SAMPLES - 1;
    private static final float TRAIL_HALF_WIDTH = .8f;
    private static final int[] TRIANGLE_CORNERS = {0, 1, 2, 2, 1, 3};

    private final Vector3f[][] trail = new Vector3f[2][TRAIL_SAMPLES];
    private int head = -1;
    private int count;
    private float[] canopyUv;

    ShipTravelEffects() {
        for (Vector3f[] side : trail) {
            for (int i = 0; i < side.length; i++) side[i] = new Vector3f();
        }
    }

    void startShot() {
        head = -1;
        count = 0;
    }

    void push(TrailPair sample) {
        head = (head + 1) & TRAIL_MASK;
        count = Math.min(count + 1, TRAIL_SAMPLES);
        var first = sample.left();
        var second = sample.right();
        trail[0][head].set(first.x(), first.y(), first.z());
        trail[1][head].set(second.x(), second.y(), second.z());
    }

    void trail(ShipTravelGraphics graphics, Matrix4f view, int picture, boolean redShip, int headAlpha) {
        int nearColor = headAlpha << 24 | (redShip ? 0x80c080 : 0x80a0c0);
        int farColor = redShip ? 0x308030 : 0x2058b0;
        for (int age = 0; age < count - 1; age++) {
            int older = (head - age - 1) & TRAIL_MASK;
            int newer = (older + 1) & TRAIL_MASK;
            Vector3f oldWidth = new Vector3f(trail[1][older]).sub(trail[0][older]);
            Vector3f newWidth = new Vector3f(trail[1][newer]).sub(trail[0][newer]);
            float olderAge = (age + 1) / (float) TRAIL_SAMPLES;
            float newerAge = age / (float) TRAIL_SAMPLES;
            int olderColor = tint(nearColor, farColor, olderAge);
            int newerColor = tint(nearColor, farColor, newerAge);
            for (Vector3f[] side : trail) {
                Vector3f tangent = new Vector3f(side[newer]).sub(side[older]);
                Vector3f nextTangent = age == 0 ? tangent
                        : new Vector3f(side[(newer + 1) & TRAIL_MASK]).sub(side[newer]);
                ribbon(graphics, side[older], side[newer], new Vector3f(oldWidth).cross(tangent),
                        new Vector3f(newWidth).cross(nextTangent), olderAge, newerAge, olderColor, newerColor);
                ribbon(graphics, side[older], side[newer], oldWidth, newWidth, olderAge, newerAge,
                        olderColor, newerColor);
            }
        }
        graphics.draw(view, picture, ShipTravelGraphics.Pass.TRAIL);
    }

    private static void ribbon(ShipTravelGraphics graphics, Vector3f older, Vector3f newer,
                               Vector3f oldWidth, Vector3f newWidth, float oldAge, float newAge,
                               int olderColor, int newerColor) {
        Vector3f a = radius(oldWidth, oldAge);
        Vector3f b = radius(newWidth, newAge);
        Vector3f[] corners = {new Vector3f(older).add(a), new Vector3f(older).sub(a),
                new Vector3f(newer).add(b), new Vector3f(newer).sub(b)};
        for (int corner : TRIANGLE_CORNERS) {
            Vector3f p = corners[corner];
            graphics.vertex(p.x, p.y, p.z, corner & 1, .5f, corner < 2 ? olderColor : newerColor);
        }
    }

    private static Vector3f radius(Vector3f direction, float age) {
        if (direction.lengthSquared() < 1e-10f) return new Vector3f();
        return new Vector3f(direction).normalize((1 - age * age) * TRAIL_HALF_WIDTH);
    }

    private static int tint(int near, int far, float age) {
        int abgr = 0;
        for (int bits = 0; bits < 32; bits += 8) {
            int a = (near >>> bits) & 255;
            int b = (far >>> bits) & 255;
            abgr |= (int) (a + (b - a) * age) << bits;
        }
        return gsTint(abgr);
    }

    static int gsTint(int abgr) {
        int alpha = Math.min(255, (abgr >>> 24) * 2);
        return (alpha << 24) | ((abgr & 255) << 16) | (abgr & 0x00ff00) | ((abgr >>> 16) & 255);
    }

    void canopy(ShipTravelGraphics graphics, Matrix4f view, int picture, Matrix4f socket,
                Vector3f eye, CanopyGeometry geometry) {
        var points = geometry.points();
        if (canopyUv == null) {
            // Flight freezes the first environment-map ST for its canopy for the rest of the trip.
            canopyUv = environmentUv(socket, eye, geometry);
        }
        var world = new Vector3f[points.size()];
        for (int i = 0; i < world.length; i++) world[i] = attached(socket, points.get(i));
        int tint = gsTint(geometry.packedGsRgba());
        for (var quad : geometry.quads()) {
            int[] vertices = {quad.a(), quad.b(), quad.c(), quad.d()};
            for (int corner : TRIANGLE_CORNERS) {
                int v = vertices[corner];
                Vector3f point = world[v];
                graphics.vertex(point.x, point.y, point.z, canopyUv[v * 2], canopyUv[v * 2 + 1], tint);
            }
        }
        graphics.draw(view, picture, ShipTravelGraphics.Pass.CANOPY);
    }

    static Vector3f attached(Matrix4f socket, Vec4 local) {
        // Use the source homogeneous lane for normals too, including a nonzero translation weight.
        var p = socket.transform(new Vector4f(local.x(), local.y(), local.z(), local.w()));
        return new Vector3f(p.x, p.y, p.z);
    }

    static float[] environmentUv(Matrix4f socket, Vector3f eye, CanopyGeometry geometry) {
        float[] uv = new float[geometry.points().size() * 2];
        for (int v = 0; v < geometry.points().size(); v++) {
            Vector3f ray = length(attached(socket, geometry.points().get(v)).sub(eye), 1);
            Vector3f normal = length(attached(socket, geometry.normals().get(v)), .1f);
            Vector3f reflected = length(ray.fma(-2 * normal.dot(ray), normal), 1);
            float divisor = 2 * (float) Math.sqrt(Math.max(1e-8f, 2 * (1 + reflected.z)));
            uv[v * 2] = .5f + reflected.x / divisor;
            uv[v * 2 + 1] = .5f + reflected.y / divisor;
        }
        return uv;
    }

    private static Vector3f length(Vector3f direction, float magnitude) {
        if (direction.lengthSquared() > 0) direction.normalize(magnitude);
        return direction;
    }
}
