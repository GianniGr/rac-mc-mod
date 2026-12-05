package com.github.giannigr.racmc.presentation.client.drone;

import com.github.giannigr.racmc.games.rac1.asset.drone.DroneArt;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.weapons.drone.DroneEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

/** Class-479 body and the original particle textures at the two measured trail joints. */
public final class DroneFlightRenderer extends EntityRenderer<DroneEntity> {
    private static final Rac1ItemTextureLease<ResourceLocation> BODY = Rac1ImportedItemDrawing.textures("drone_flight");
    private static final double SCALE = 1.15;
    private static DroneArt.Media sampled;
    private static DroneFit.Sample body;
    private static EffectGpuCatalog effects;
    // Keep ownership separate from the shared particles and other weapon-local leases.
    private static long effectGeneration = Long.MIN_VALUE + (79L << 32);

    public DroneFlightRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .12f;
    }

    @Override public ResourceLocation getTextureLocation(DroneEntity drone) {
        var media = DroneResources.get();
        return media == null ? ResourceLocation.withDefaultNamespace("missing")
                : BODY.get(media, Rac1ImportedItemDrawing.epoch(), media.drone().textures()).getFirst();
    }

    @Override public Vec3 getRenderOffset(DroneEntity drone, float partial) {
        return DroneClient.renderOffset(drone, partial);
    }

    @Override public void render(DroneEntity drone, float yaw, float partial, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        var art = DroneResources.get();
        if (art == null) return;
        if (sampled != art) prepare(art);
        float fade = Math.max(0, 1 - (drone.fadeVisualAge() + partial) / 10f);
        if (drone.phase() != DroneEntity.Phase.FADING) fade = 1;
        float pitch = Mth.lerp(partial, drone.xRotO, drone.getXRot());
        var facing = DroneFit.direction(yaw, pitch);
        poses.pushPose();
        try {
            poses.mulPose(facing);
            poses.scale((float) SCALE, (float) SCALE, (float) SCALE);
            var textures = BODY.get(art, Rac1ImportedItemDrawing.epoch(), art.drone().textures())
                    .toArray(ResourceLocation[]::new);
            if (fade == 1) {
                Rac1MeshRenderer.render(poses, buffers, art.drone().mesh(), body.vertices(), body.normals(),
                        textures, light, false);
            } else if (fade > 0) drawFade(art, poses, buffers, light, textures, Math.round(255 * fade));
        } finally {
            poses.popPose();
        }

        if (fade > 0) {
            var type = effects.type(ref(art, art.trail()), EffectMaterial.ADDITIVE);
            var out = buffers.getBuffer(type);
            Vec3 fromCamera = drone.getPosition(partial).add(getRenderOffset(drone, partial))
                    .subtract(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
            Vec3 travel = drone.position().subtract(new Vec3(drone.xo, drone.yo, drone.zo));
            if (travel.lengthSqr() < .0064)
                travel = DroneFit.vector(facing.transform(new Vector3f(.08f, 0, 0)));
            if (travel.lengthSqr() > .36) travel = travel.normalize().scale(.6);
            for (var anchor : body.trails()) {
                Vec3 end = DroneFit.vector(facing.transform(new Vector3f(anchor))).scale(SCALE);
                Vec3 start = end.subtract(travel);
                Vec3 width = travel.cross(fromCamera.add(end)).normalize().scale(.035);
                vertex(out, poses, start.subtract(width.scale(.15)), 0, 1, 0x18808080);
                vertex(out, poses, start.add(width.scale(.15)), 0, 0, 0x18808080);
                vertex(out, poses, end.add(width), 1, 0, (Math.round(170 * fade) << 24) | 0xb0b0b0);
                vertex(out, poses, end.subtract(width), 1, 1, (Math.round(170 * fade) << 24) | 0xb0b0b0);
            }
        }
        super.render(drone, yaw, partial, poses, buffers, light);
    }

    private static void drawFade(DroneArt.Media art, PoseStack poses, MultiBufferSource buffers, int light,
                                 ResourceLocation[] textures, int alpha) {
        var mesh = art.drone().mesh();
        for (var run : Rac1MeshRenderer.materialRuns(mesh.indices(), mesh.materials(), textures.length)) {
            if (run.slot() < 0) continue;
            var out = buffers.getBuffer(RenderType.entityTranslucent(textures[run.slot()]));
            var positions = body.vertices();
            var normals = body.normals();
            for (int triangle : run.triangles()) {
                // RenderType entity batches use quads; duplicate the last corner like the normal mesh pass.
                for (int i = 0; i < 4; i++) {
                    int index = mesh.indices()[triangle * 3 + Math.min(i, 2)], p = index * 3, uv = index * 2;
                    out.addVertex(poses.last(), positions[p], positions[p + 1], positions[p + 2])
                            .setColor(255, 255, 255, alpha).setUv(mesh.uvs()[uv], mesh.uvs()[uv + 1])
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                            .setNormal(poses.last(), normals[p], normals[p + 1], normals[p + 2]);
                }
            }
        }
    }

    static void bursts(RenderLevelStageEvent event, DroneArt.Media art, List<DroneClient.Burst> bursts, long tick) {
        if (sampled != art) prepare(art);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var camera = event.getCamera();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 right = DroneFit.vector(camera.rotation().transform(new Vector3f(1, 0, 0)));
        Vec3 up = DroneFit.vector(camera.rotation().transform(new Vector3f(0, 1, 0)));
        var spark = effects.type(ref(art, art.spark()), EffectMaterial.ADDITIVE);
        var puff = effects.type(ref(art, art.puff()), EffectMaterial.ADDITIVE);
        var poses = new PoseStack();
        for (var burst : bursts) {
            Vec3 point = burst.point().subtract(camera.getPosition());
            if (point.lengthSqr() > 48 * 48) continue;
            double age = tick - burst.started() + partial;
            if (age < 7) {
                int alpha = Math.round((float) (225 * (1 - age / 7)));
                var out = buffers.getBuffer(spark);
                card(out, poses, point.add(right.scale(.045 * age)).add(0, .025 * age, 0),
                        right, up, .09 + age * .023, alpha << 24 | 0xffca64);
                card(out, poses, point.subtract(right.scale(.045 * age)).add(0, .032 * age, 0),
                        right, up, .10, alpha << 24 | 0xffeed9);
            }
            if (age < 13) {
                int alpha = Math.round((float) (125 * (1 - age / 13)));
                card(buffers.getBuffer(puff), poses, point.add(0, .018 * age, 0),
                        right, up, .10 + .020 * age, alpha << 24 | 0xda8b65);
            }
        }
        buffers.endBatch(spark);
        buffers.endBatch(puff);
    }

    private static void card(VertexConsumer out, PoseStack poses, Vec3 point, Vec3 right, Vec3 up,
                             double radius, int color) {
        Vec3 x = right.scale(radius), y = up.scale(radius);
        vertex(out, poses, point.subtract(x).add(y), 0, 0, color);
        vertex(out, poses, point.add(x).add(y), 1, 0, color);
        vertex(out, poses, point.add(x).subtract(y), 1, 1, color);
        vertex(out, poses, point.subtract(x).subtract(y), 0, 1, color);
    }

    private static void vertex(VertexConsumer out, PoseStack poses, Vec3 point, float u, float v, int color) {
        out.addVertex(poses.last(), (float) point.x, (float) point.y, (float) point.z).setUv(u, v).setColor(color);
    }

    private static EffectAssetRef ref(DroneArt.Media art, DroneArt.Particle particle) {
        return new EffectAssetRef(art.sha1(), 1, EffectAssetRef.Bank.PARTICLE, particle.id());
    }

    private static void prepare(DroneArt.Media art) {
        invalidate();
        sampled = art;
        body = DroneFit.sample(art.drone(), 0, true);
        var textures = List.of(art.trail(), art.spark(), art.puff()).stream().distinct()
                .map(particle -> new EffectGpuCatalog.CpuTexture(ref(art, particle), particle.texture())).toList();
        effects = new EffectGpuCatalog(++effectGeneration, textures, List.of());
    }

    static void invalidate() {
        BODY.clear();
        if (effects != null) effects.close();
        effects = null;
        sampled = null;
        body = null;
    }
}
