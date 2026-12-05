package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.Rgba;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Project P227's ordered, camera-centred commands and pack screen-facing quads. */
final class Rac1SkyBillboards {
    static final int VERTICES_PER_STAR = 6;

    record Run(int slot, int first, int count) {}

    private Rac1SkyBillboards() {}

    static List<Run> write(Rac1LevelSkyStars.Frame frame, Matrix4fc view, Matrix4fc projection,
                           int width, int height, ByteBuffer out) {
        var center = new Vector3f();
        var clip = new Vector4f();
        var runs = new ArrayList<Run>();
        // In homogeneous clip space the frustum padding is size * sec(fov/2) / tan(fov/2).
        double padX = Math.sqrt(1 + projection.m00() * projection.m00() + projection.m10() * projection.m10());
        double padY = Math.sqrt(1 + projection.m01() * projection.m01() + projection.m11() * projection.m11());
        int first = 0;
        int slot = -1;
        out.clear();
        for (var sprite : frame.sprites()) {
            var p = sprite.position();
            view.transformDirection(center.set(p.x(), p.z(), -p.y()));
            float forward = -center.z;
            if (forward <= 0) continue;
            projection.transform(clip.set(center, 1));
            if (clip.w <= 0 || Math.abs(clip.x) > clip.w + sprite.size() * padX
                    || Math.abs(clip.y) > clip.w + sprite.size() * padY) continue;
            float x = clip.x / clip.w;
            float y = clip.y / clip.w;
            // Rotate the two diagonal corner vectors in the source screen's y-down pixel space.
            float pixels = sprite.size() * Rac1LevelSkyStars.REFERENCE_HALF_DIAGONAL_SCALE / forward * (height / 416f);
            float c = (float) Math.cos(sprite.rotationRadians()) * pixels;
            float s = (float) Math.sin(sprite.rotationRadians()) * pixels;
            float ax = 2 * c / width;
            float ay = -2 * s / height * Rac1LevelSkyStars.BILLBOARD_Y_SCALE;
            float bx = -2 * s / width;
            float by = -2 * c / height * Rac1LevelSkyStars.BILLBOARD_Y_SCALE;
            if (!Float.isFinite(pixels) || !Float.isFinite(x) || !Float.isFinite(y)) continue;
            int next = out.position() / Rac1SkyPlan.VERTEX_BYTES;
            if (slot != sprite.textureSlot() && next != first) {
                runs.add(new Run(slot, first, next - first));
                first = next;
            }
            slot = sprite.textureSlot();
            var tint = sprite.tint();
            vertex(out, x + ax, y + ay, 0, 0, tint);
            vertex(out, x + bx, y + by, 1, 0, tint);
            vertex(out, x - bx, y - by, 0, 1, tint);
            vertex(out, x - bx, y - by, 0, 1, tint);
            vertex(out, x + bx, y + by, 1, 0, tint);
            vertex(out, x - ax, y - ay, 1, 1, tint);
        }
        int end = out.position() / Rac1SkyPlan.VERTEX_BYTES;
        if (end != first) runs.add(new Run(slot, first, end - first));
        out.flip();
        return runs;
    }

    private static void vertex(ByteBuffer out, float x, float y, float s, float t, Rgba tint) {
        out.putFloat(x).putFloat(y).putFloat(0).putFloat(s).putFloat(t)
                .put((byte) tint.r()).put((byte) tint.g()).put((byte) tint.b()).put((byte) tint.a());
    }
}
