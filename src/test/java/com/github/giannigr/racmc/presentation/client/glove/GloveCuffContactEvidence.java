package com.github.giannigr.racmc.presentation.client.glove;

import com.github.giannigr.racmc.presentation.client.bomb.GloveSkinCuff;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** CPU section of the indexed cuff against the stock 12-pixel, .25-dilated sleeve. */
public final class GloveCuffContactEvidence {
    private GloveCuffContactEvidence() {}

    public static void verify(float[] points, int[] indices, Matrix4fc palm, GloveSkinCuff.Profile cuff,
                              boolean left, boolean slim, String label) {
        int side = left ? -1 : 1;
        var transform = new Matrix4f().translate(slim ? side / 32f : 0, 0, 0)
                .rotateX((float) (-Math.PI / 2)).rotateY((float) Math.PI)
                .translate(side / 16f, .125f, -.625f).mul(palm);
        var mapped = new Vector3f[points.length / 3];
        for (int i = 0; i < mapped.length; i++) {
            int at = i * 3;
            mapped[i] = transform.transformPosition(new Vector3f(points[at], points[at + 1], points[at + 2])).mul(16);
        }
        float[] opening = slice(mapped, indices, cuff.cutY());
        float center = side * (cuff.offsetX() - (slim ? .5f : 1f));
        float halfWidth = (slim ? 1.75f : 2.25f) * cuff.width();
        float halfDepth = 2.25f * cuff.depth();
        assertTrue(opening[0] < center - halfWidth && opening[2] > center + halfWidth
                        && opening[1] < cuff.offsetZ() - halfDepth && opening[3] > cuff.offsetZ() + halfDepth,
                () -> label + " sleeve misses its cuff " + java.util.Arrays.toString(opening)
                        + " at " + center + "/" + cuff.offsetZ() + " radius " + halfWidth + "/" + halfDepth);
        assertTrue(cuff.cutY() < 9 && cuff.cutY() > 2.5f, "Distal skin and sleeve should end within the native arm");
    }

    private static float[] slice(Vector3f[] points, int[] indices, float y) {
        float[] box = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        for (int i = 0; i < indices.length; i += 3) for (int edge = 0; edge < 3; edge++) {
            var a = points[indices[i + edge]];
            var b = points[indices[i + (edge + 1) % 3]];
            float t = (y - a.y) / (b.y - a.y);
            if (!(t >= 0 && t <= 1)) continue;
            float x = a.x + (b.x - a.x) * t;
            float z = a.z + (b.z - a.z) * t;
            box[0] = Math.min(box[0], x);
            box[1] = Math.min(box[1], z);
            box[2] = Math.max(box[2], x);
            box[3] = Math.max(box[3], z);
        }
        return box;
    }
}
