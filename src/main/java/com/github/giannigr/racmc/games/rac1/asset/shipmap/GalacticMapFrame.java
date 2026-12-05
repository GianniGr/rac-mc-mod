package com.github.giannigr.racmc.games.rac1.asset.shipmap;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapAssets.Frame;
import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapAssets.Region;
import java.util.Arrays;

import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.word;

/**
 * Project the retail class 0x472 settled pose and its widget corner chains into a transparent
 * GUI layer. The fixed camera and reverse-open key are documented in ReRAC menus.md §3.
 */
final class GalacticMapFrame {
    private static final int WIDTH = 512;
    private static final float HORIZONTAL_TANGENT = 0.63f;
    private final int height;
    private final float verticalTangent;
    private final float[] depth;
    private final byte[] argb;

    private GalacticMapFrame(boolean pal) {
        height = pal ? 448 : 416;
        verticalTangent = HORIZONTAL_TANGENT * (pal ? 0.756f : 0.775f);
        depth = new float[WIDTH * height];
        argb = new byte[depth.length * 4];
    }

    static Frame project(Rac1AnimatedAsset asset, byte[] page, boolean pal) throws AssetFormatException {
        if (asset.skeleton().jointCount() != 5 || asset.textures().length != 1
                || asset.textures()[0].width() != 32 || asset.textures()[0].height() != 32
                || asset.mesh().triangleCount() == 0 || asset.mesh().triangleCount() > 1024)
            throw new AssetFormatException("Unexpected original menu frame mesh");
        var target = new GalacticMapFrame(pal);
        Region title = target.panel(asset, word(page, 0));
        Region list = target.panel(asset, word(page, 4));
        Region galaxy = target.panel(asset, word(page, 8));
        // W3 is retail controller hints; the Minecraft Screen owns its status/control region.
        Region portrait = target.panel(asset, word(page, 16));
        return new Frame(new Rac1Texture(WIDTH, target.height, target.argb), title, list, galaxy, portrait);
    }

    private Region panel(Rac1AnimatedAsset asset, int sequence) throws AssetFormatException {
        Rac1Animation animation = Arrays.stream(asset.animations())
                .filter(a -> a.name().equals("sequence_" + sequence)).findFirst()
                .orElseThrow(() -> new AssetFormatException("Missing original map frame sequence"));
        var chain = Rac1AnimationEvaluator.evaluateChain(asset.skeleton(), animation, 0);
        Vertex first = corner(asset, chain, 0), last = corner(asset, chain, 3);
        Region panel = new Region((int) first.x, (int) first.y + 1,
                (int) (last.x - first.x), (int) (last.y - first.y));
        if (panel.width() <= 0 || panel.height() <= 0 || panel.x() < 0 || panel.y() < 0
                || panel.x() + panel.width() > WIDTH || panel.y() + panel.height() > height)
            throw new AssetFormatException("Unexpected original map frame projection: " + panel);

        var mesh = asset.mesh();
        float[] positions = new float[mesh.vertexCount() * 3];
        var skin = Rac1AnimationEvaluator.evaluate(asset.skeleton(), animation, 0, 1);
        Rac1AnimationEvaluator.pose(mesh, skin, positions, new float[positions.length]);
        var projected = new Vertex[mesh.vertexCount()];
        for (int vertex = 0; vertex < projected.length; vertex++) {
            int at = vertex * 3, uv = vertex * 2;
            projected[vertex] = project(positions[at], positions[at + 1], positions[at + 2],
                    mesh.uvs()[uv], mesh.uvs()[uv + 1]);
        }
        for (int i = 0; i < mesh.indices().length; i += 3) {
            triangle(projected[mesh.indices()[i]], projected[mesh.indices()[i + 1]],
                    projected[mesh.indices()[i + 2]], asset.textures()[0]);
        }
        return panel;
    }

    private Vertex corner(Rac1AnimatedAsset asset, float[] pose, int chain) throws AssetFormatException {
        int[] joints = asset.attachmentChain(chain);
        if (joints.length == 0) throw new AssetFormatException("Missing original map frame corner");
        int at = joints[joints.length - 1] * 16;
        return project(pose[at + 12], pose[at + 13], pose[at + 14], 0, 0);
    }

    private Vertex project(float forward, float up, float right, float u, float v) throws AssetFormatException {
        // The shared importer changes (x,y,z) to (x,z,-y): +X is the menu camera's forward axis.
        if (!(forward > 0) || !Float.isFinite(forward) || !Float.isFinite(up) || !Float.isFinite(right))
            throw new AssetFormatException("Map frame point behind the menu camera");
        float invDepth = 1 / forward;
        return new Vertex(WIDTH / 2f * (1 + right * invDepth / HORIZONTAL_TANGENT),
                height / 2f * (1 - up * invDepth / verticalTangent), invDepth, u, v);
    }

    private void triangle(Vertex a, Vertex b, Vertex c, Rac1Texture texture) {
        float area = edge(a, b, c.x, c.y);
        if (Math.abs(area) < 0.0001f) return;
        int minX = Math.max(0, (int) Math.floor(Math.min(a.x, Math.min(b.x, c.x))));
        int minY = Math.max(0, (int) Math.floor(Math.min(a.y, Math.min(b.y, c.y))));
        int maxX = Math.min(WIDTH, (int) Math.ceil(Math.max(a.x, Math.max(b.x, c.x))));
        int maxY = Math.min(height, (int) Math.ceil(Math.max(a.y, Math.max(b.y, c.y))));
        for (int y = minY; y < maxY; y++) {
            for (int x = minX; x < maxX; x++) {
                float wa = edge(b, c, x + 0.5f, y + 0.5f) / area;
                float wb = edge(c, a, x + 0.5f, y + 0.5f) / area;
                float wc = 1 - wa - wb;
                if (wa < 0 || wb < 0 || wc < 0) continue;
                float da = wa * a.invDepth, db = wb * b.invDepth, dc = wc * c.invDepth;
                float z = da + db + dc;
                int pixel = y * WIDTH + x;
                if (z <= depth[pixel]) continue;
                float u = (da * a.u + db * b.u + dc * c.u) / z;
                float v = (da * a.v + db * b.v + dc * c.v) / z;
                int tx = Math.floorMod((int) Math.floor(u * texture.width()), texture.width());
                int ty = Math.floorMod((int) Math.floor(v * texture.height()), texture.height());
                int color = texture.pixel(tx, ty);
                if ((color >>> 24) == 0) continue;
                depth[pixel] = z;
                int offset = pixel * 4;
                argb[offset] = (byte) (color >>> 24);
                argb[offset + 1] = (byte) (color >>> 16);
                argb[offset + 2] = (byte) (color >>> 8);
                argb[offset + 3] = (byte) color;
            }
        }
    }

    private static float edge(Vertex a, Vertex b, float x, float y) {
        return (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x);
    }

    private record Vertex(float x, float y, float invDepth, float u, float v) {}
}
