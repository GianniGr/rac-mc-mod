package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Actor;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.ArrivalArtwork;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.CanopyGeometry;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.CaptionText;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Transform;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Vec3;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/** One renderer for all three compatible class rigs and all five original flight variants. */
final class ShipTravelScene implements AutoCloseable {
    private static final int[] QUAD_TRIANGLES = {0, 1, 2, 2, 1, 3};
    private static final int WHITE = 0xffffffff;

    private record Shell(Rac1Mesh mesh, int[] colors, int texture) {}

    private final ShipTravelMedia media;
    private final int shipClass;
    private final ShipTravelGraphics graphics;
    private final ShipTravelEffects effects = new ShipTravelEffects();
    private final List<Shell> sky;
    private final Rac1SkinnedMesh mesh;
    private final float[] positions;
    private final float[] normals;
    private final int hull;
    private final int trail;
    private final Optional<CanopyGeometry> canopy;
    private final int canopyTexture;
    private final ArrivalArtwork arrival;
    private final int planet;
    private final int caption;
    private final @Nullable Component captionText;
    private final float projectionAspect;
    private int posedVariant = -1;
    private int posedKey = -1;

    ShipTravelScene(ShipTravelMedia media, int shipClass, Rac1ArtLevel destination) throws IOException {
        this.media = media;
        this.shipClass = shipClass;
        arrival = media.arrival(destination);
        captionText = localizedCaption(arrival.captionText());
        projectionAspect = ShipTravelCamera.projectionAspect(media.ticksPerSecond());
        var rig = media.rig(shipClass);
        mesh = rig.mesh();
        positions = new float[mesh.positions().length];
        normals = new float[mesh.normals().length];
        graphics = new ShipTravelGraphics();
        try {
            sky = new ArrayList<>(media.sky().size());
            for (var shell : media.sky()) {
                var picture = shell.texture();
                int texture = picture.isPresent() ? graphics.upload(picture.get(), true) : 0;
                sky.add(new Shell(shell.mesh(), shell.vertexArgb(), texture));
            }
            hull = graphics.upload(rig.texture(), true);
            trail = graphics.upload(media.trailTexture(), false);
            canopy = media.canopyGeometry(shipClass);
            canopyTexture = canopy.isPresent() ? graphics.upload(media.canopyTexture(), false) : 0;
            planet = graphics.upload(arrival.planet(), false);
            caption = captionText == null ? graphics.upload(arrival.caption(), false) : 0;
        } catch (RuntimeException | Error failure) {
            graphics.close();
            throw failure;
        }
    }

    void enterTick(int variant, int tick) {
        if (tick == 0) effects.startShot();
        var actor = media.variant(variant).actor(tick, shipClass);
        effects.push(actor.trailFirst());
        effects.push(actor.trailSecond());
    }

    void render(ShipTravelClock.Frame frame, GuiGraphics gui, Font font) {
        var variant = media.variant(frame.variant());
        int tick = frame.tick();
        int next = Math.min(tick + 1, variant.endTickExclusive() - 1);
        var camera = ShipTravelCamera.sample(variant.camera(tick), variant.camera(next), frame.fraction());
        var scenery = variant.scenery(tick);
        var actor = variant.actor(tick, shipClass);
        if (posedVariant != frame.variant() || posedKey != tick / 2) {
            Rac1AnimationEvaluator.pose(mesh, actor.skinMatrices(), positions, normals);
            posedVariant = frame.variant();
            posedKey = tick / 2;
        }
        graphics.frame(() -> {
            drawSky(camera.project(projectionAspect, true), scenery.skyTransforms());
            Matrix4f view = camera.project(projectionAspect, false);
            scenery.planetQuad().ifPresent(quad -> drawPlanet(view, arrival.approachQuad(quad)));
            drawHull(view, actor);
            effects.trail(graphics, view, trail, shipClass == 533, Math.round(scenery.trailAlpha() * 128));
            canopy.ifPresent(geometry -> effects.canopy(graphics, view, canopyTexture,
                    matrix(actor.canopy()), camera.eye(), geometry));
            if (captionText == null && scenery.captionAlpha() > 0) drawCaption(scenery.captionAlpha());
            if (frame.black() > 0) {
                rectangle(-1, 1, 1, -1, alpha(frame.black()));
                graphics.draw(new Matrix4f(), 0, ShipTravelGraphics.Pass.OVER);
            }
        });
        if (captionText != null) {
            int opacity = Math.round(scenery.captionAlpha() * (1 - frame.black()) * 255);
            // Font treats the lowest alpha values as opaque for callers supplying RGB only.
            if (opacity > 3) {
                var box = ShipTravelGraphics.Viewport.fit(0, 0, gui.guiWidth(), gui.guiHeight());
                int height = captionCanvasHeight();
                float x = box.x() + box.width() * 32 / 512f;
                float y = box.y() + box.height() * (height - 72) / (float) height;
                float scale = box.height() * 24f / (height * font.lineHeight);
                var pose = gui.pose();
                pose.pushPose();
                try {
                    pose.translate(x, y, 0);
                    pose.scale(scale, scale, 1);
                    gui.drawString(font, captionText, 0, -font.lineHeight / 2, opacity << 24 | 0xffffff);
                } finally {
                    pose.popPose();
                }
            }
        }
    }

    static @Nullable Component localizedCaption(CaptionText caption) {
        return switch (caption) {
            case NONE -> null;
            case ARIDIA_GERMAN -> Component.translatableWithFallback("screen.racmc.ship_travel.aridia.de",
                    "Planet Aridia");
            case ARIDIA_SPANISH -> Component.translatableWithFallback("screen.racmc.ship_travel.aridia.es",
                    "Planeta Aridia");
        };
    }

    private void drawSky(Matrix4f view, List<Transform> transforms) {
        for (int i = 0; i < sky.size(); i++) {
            Shell shell = sky.get(i);
            var vertices = shell.mesh().positions();
            var uvs = shell.mesh().uvs();
            for (int v : shell.mesh().indices()) {
                int xyz = v * 3;
                graphics.vertex(vertices[xyz], vertices[xyz + 1], vertices[xyz + 2], uvs[v * 2],
                        uvs[v * 2 + 1], shell.colors()[v]);
            }
            graphics.draw(new Matrix4f(view).mul(matrix(transforms.get(i))), shell.texture(),
                    ShipTravelGraphics.Pass.OVER);
        }
    }

    private void drawPlanet(Matrix4f view, ShipTravelMedia.Quad quad) {
        Vec3[] corners = {quad.topLeft(), quad.topRight(), quad.bottomLeft(), quad.bottomRight()};
        for (int corner : QUAD_TRIANGLES) {
            var p = corners[corner];
            graphics.vertex(p.x(), p.y(), p.z(), corner & 1, corner >> 1, WHITE);
        }
        graphics.draw(view, planet, ShipTravelGraphics.Pass.OVER);
    }

    private void drawHull(Matrix4f view, Actor actor) {
        var origin = actor.position();
        var transform = new Matrix4f(view).translate(origin.x(), origin.y(), origin.z()).scale(actor.scale());
        var uvs = mesh.uvs();
        for (int v : mesh.indices()) {
            int xyz = v * 3;
            graphics.vertex(positions[xyz], positions[xyz + 1], positions[xyz + 2], uvs[v * 2],
                    uvs[v * 2 + 1], WHITE);
        }
        graphics.draw(transform, hull, ShipTravelGraphics.Pass.OPAQUE_HULL);
    }

    private void drawCaption(float opacity) {
        int height = captionCanvasHeight();
        float left = 2 * 32 / 512f - 1;
        float right = 2 * (32 + 256) / 512f - 1;
        float top = 1 - 2 * (height - 88) / (float) height;
        float bottom = 1 - 2 * (height - 88 + 32) / (float) height;
        rectangle(left, top, right, bottom, alpha(opacity) | 0xffffff);
        graphics.draw(new Matrix4f(), caption, ShipTravelGraphics.Pass.OVER);
    }

    private int captionCanvasHeight() {
        return media.ticksPerSecond() == 50 ? 448 : 416;
    }

    private void rectangle(float left, float top, float right, float bottom, int color) {
        for (int corner : QUAD_TRIANGLES) {
            int u = corner & 1;
            int v = corner >> 1;
            graphics.vertex(u == 0 ? left : right, v == 0 ? top : bottom, 0, u, v, color);
        }
    }

    private static int alpha(float opacity) {
        return Math.round(opacity * 255) << 24;
    }

    static Matrix4f matrix(Transform transform) {
        Vec3 x = transform.xAxis(), y = transform.yAxis(), z = transform.zAxis(), p = transform.origin();
        return new Matrix4f(x.x(), x.y(), x.z(), 0, y.x(), y.y(), y.z(), 0,
                z.x(), z.y(), z.z(), 0, p.x(), p.y(), p.z(), 1);
    }

    @Override public void close() {
        graphics.close();
    }
}
