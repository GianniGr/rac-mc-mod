package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.presentation.client.effect.EffectWorldRenderer;
import com.github.giannigr.racmc.presentation.client.effect.Rac1EffectClient;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Class 803's type-60 glint, using the original definition-53 texture and a depth-tested additive pass. */
public final class SwingshotTargetGlint {
    private static final int TEXTURE_DEFINITION = 53;
    private static final int TINT = EffectMaterial.rgba(0x60408080);
    private static final double FAR = 64;

    public record Anchor(Vec3 center, Vec3 across) {
        public Anchor turned(Matrix4fc visualDelta) {
            return new Anchor(center, new Vec3(visualDelta.transformDirection(across.toVector3f())).normalize());
        }
    }

    public record Material(RenderType type, int updatesPerSecond, int lifetime) {}

    private SwingshotTargetGlint() {}

    public static Material material() {
        var media = Rac1EffectClient.localPresentation();
        if (media == null || media.definitions().count() <= TEXTURE_DEFINITION) return null;
        var texture = new EffectAssetRef(media.sha1(), 1, EffectAssetRef.Bank.PARTICLE,
                media.definitions().firstTexture(TEXTURE_DEFINITION));
        var type = Rac1EffectClient.localType(media.generation(), texture, EffectMaterial.ADDITIVE);
        return type == null ? null : new Material(type, media.profile().hz(), media.profile().ticks(30));
    }

    /** The pose is centered at the rendered target, with no target rotation applied. */
    public static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, Material material,
                              Anchor anchor, double blocksPerUnit, double gameTick) {
        var relative = anchor.center().subtract(camera.getPosition());
        double range = (FAR + 1) * blocksPerUnit;
        if (relative.lengthSqr() > range * range) return;
        var forward = new Vec3(new Vector3f(0, 0, -1).rotate(camera.rotation()));
        double centerDepth = relative.dot(forward);
        double time = gameTick * material.updatesPerSecond() / 20;
        long spawn = (long) Math.floor(time) | 1;
        if (spawn > time) spawn -= 2;
        int life = material.lifetime();
        long seed = anchor.center().hashCode();
        for (; spawn >= 0 && time - spawn < life; spawn -= 2) {
            double age = time - spawn;
            var offset = anchor.across().scale(acrossOffset(spawn, age, life) * blocksPerUnit);
            double depth = centerDepth + offset.dot(forward);
            // A stable pseudorandom rotation per emission, independent of render FPS and other targets.
            long rotation = (spawn * 0x9e3779b97f4a7c15L + seed * 0x632be59bd9b4e019L) >>> 56;
            int alpha = (int) ((TINT & 255) * (1 - age / life));
            pose.pushPose();
            try {
                pose.translate(offset.x, offset.y, offset.z);
                pose.mulPose(camera.rotation());
                pose.scale((float) blocksPerUnit, (float) blocksPerUnit, (float) blocksPerUnit);
                EffectWorldRenderer.billboard(pose, buffers, material.type(), 1.25f * 210000,
                        rotation * Math.PI / 128, depth / blocksPerUnit, .25, FAR, (TINT & ~255) | alpha);
            } finally {
                pose.popPose();
            }
        }
    }

    static double acrossOffset(long spawn, double age, int life) {
        double side = (spawn & 4) == 0 ? 1 : -1;
        return side * (1 - 2 * age / life);
    }
}
