package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.SwingshotMedia;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.function.Function;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Vector3f;

/** Unworn original art shared by Creative, inventory, hotbar and other GUI slots. */
record SwingshotItemPreview(Piece body, Piece hook, float[] bounds) {
    record Piece(Object asset, Rac1Mesh mesh, Rac1Texture[] textures, Vector3f offset) {}

    static SwingshotItemPreview read(SwingshotMedia media, SwingshotItemRendering.Role role) {
        return switch (role) {
            case GADGET -> {
                var art = media.item();
                var idle = SwingshotPose.item(art, false, Float.POSITIVE_INFINITY);
                var body = piece(art, idle, new Vector3f());
                var hook = media.hook() == null ? null : piece(media.hook(),
                        SwingshotPose.hook(media.hook(), false, false, Float.POSITIVE_INFINITY), idle.joint());
                yield preview(body, hook);
            }
            case PULL -> preview(piece(media.pullTarget(), SwingshotPose.pullTarget(media.pullTarget(), 0, 0),
                    new Vector3f()), null);
            case SWING -> {
                var art = media.swingTarget();
                yield preview(new Piece(art, art.mesh(), art.textures(), new Vector3f()), null);
            }
        };
    }

    private static Piece piece(Rac1AnimatedAsset art, SwingshotPose.Sample sample, Vector3f offset) {
        return new Piece(art, new Rac1Mesh(sample.points(), sample.normals(), art.mesh().uvs(),
                art.mesh().indices(), art.mesh().materials()), art.textures(), offset);
    }

    private static SwingshotItemPreview preview(Piece body, Piece hook) {
        float[] bounds = Rac1ImportedItemPose.bounds(body.mesh().positions());
        if (hook != null) {
            var other = Rac1ImportedItemPose.bounds(hook.mesh().positions());
            float[] delta = {hook.offset().x, hook.offset().y, hook.offset().z};
            for (int axis = 0; axis < 3; axis++) {
                bounds[axis] = Math.min(bounds[axis], other[axis] + delta[axis]);
                bounds[axis + 3] = Math.max(bounds[axis + 3], other[axis + 3] + delta[axis]);
            }
        }
        return new SwingshotItemPreview(body, hook, bounds);
    }

    void draw(ItemDisplayContext display, PoseStack pose, MultiBufferSource buffers, int light,
              Function<Piece, ResourceLocation[]> textures) {
        pose.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(pose);
            pose.mulPose(Axis.XP.rotationDegrees(22));
            pose.mulPose(Axis.YP.rotationDegrees(35));
            if (display == ItemDisplayContext.GROUND) pose.scale(.55f, .55f, .55f);
            Rac1ImportedItemDrawing.fitGui(pose, bounds);
            int packedLight = display == ItemDisplayContext.GUI ? Rac1MeshRenderer.FULL_LIGHT : light;
            Rac1MeshRenderer.render(pose, buffers, body.mesh(), textures.apply(body), packedLight, false);
            if (hook != null) {
                var offset = hook.offset();
                pose.translate(offset.x, offset.y, offset.z);
                Rac1MeshRenderer.render(pose, buffers, hook.mesh(), textures.apply(hook), packedLight, false);
            }
        } finally {
            pose.popPose();
        }
    }
}
