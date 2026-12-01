package com.github.giannigr.racmc.client.tesla;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.Rac1Mesh;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.asset.tesla.TeslaClawArt;
import com.github.giannigr.racmc.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.effect.EffectMaterial;
import com.github.giannigr.racmc.item.weapon.tesla.TeslaClawNetwork.Frame;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** Source textures with Minecraft geometry and depth testing. Beam jitter is presentation only. */
public final class TeslaClawRendering extends BlockEntityWithoutLevelRenderer {
    private static final int CHAIN_POINTS = 20;
    private static final Rac1Mesh ICON = new Rac1Mesh(
            new float[]{-.5f, -.5f, 0, .5f, -.5f, 0, .5f, .5f, 0, -.5f, .5f, 0},
            new float[]{0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1},
            new float[]{0, 1, 1, 1, 1, 0, 0, 0}, new int[]{0, 1, 2, 0, 2, 3}, new int[]{0, 0});
    private static final Rac1ItemTextureLease<ResourceLocation> HELD_TEXTURE =
            Rac1ImportedItemDrawing.textures("tesla_claw_held");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO_TEXTURE =
            Rac1ImportedItemDrawing.textures("tesla_claw_ammo");
    private static final Rac1ItemTextureLease<ResourceLocation> ICON_TEXTURE =
            Rac1ImportedItemDrawing.textures("tesla_claw_icon");
    private static EffectGpuCatalog effects;
    // The global world-FX catalog owns nonnegative generations of the same original textures.
    private static long effectGeneration = Long.MIN_VALUE;
    private final boolean ammo;
    private TeslaClawArt.Media previous;
    private Rac1ImportedItemPose.Sample idle;

    private TeslaClawRendering(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    public static void register(RegisterClientExtensionsEvent event) {
        register(event, "tesla_claw", false);
        register(event, "tesla_claw_ammo", true);
    }

    private static void register(RegisterClientExtensionsEvent event, String key, boolean ammo) {
        var id = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
        BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> event.registerItem(new IClientItemExtensions() {
            private TeslaClawRendering renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new TeslaClawRendering(ammo);
                return renderer;
            }
        }, item));
    }

    static void clearTextures() {
        HELD_TEXTURE.clear();
        AMMO_TEXTURE.clear();
        ICON_TEXTURE.clear();
        if (effects != null) {
            effects.close();
            effects = null;
        }
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                      MultiBufferSource buffers, int light, int overlay) {
        var media = TeslaClawResources.get();
        if (media == null) {
            previous = null;
            idle = null;
            return;
        }
        long epoch = Rac1ImportedItemDrawing.epoch();
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (ammo) {
                var art = media.ammo();
                var textures = AMMO_TEXTURE.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
                Rac1ImportedItemDrawing.fitGui(poses, art.mesh().positions());
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), textures, light, false);
            } else if (display == ItemDisplayContext.GUI) {
                var textures = ICON_TEXTURE.get(media, epoch, new Rac1Texture[]{media.icons().getFirst()})
                        .toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(poses, buffers, ICON, textures, Rac1MeshRenderer.FULL_LIGHT, false);
            } else if (buffers instanceof MultiBufferSource.BufferSource source) {
                var held = media.held();
                if (previous != media) {
                    idle = Rac1ImportedItemPose.sample(held, 1, 0);
                    previous = media;
                }
                float age = TeslaClawClient.drawAge();
                var draw = held.animations()[0].sourceTiming().sourceSeconds();
                var pose = display.firstPerson() && age <= draw[draw.length - 1]
                        ? Rac1ImportedItemPose.sample(held, 0, age) : idle;
                var textures = HELD_TEXTURE.get(media, epoch, held.textures()).toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(poses, source, held.mesh(), pose.positions(), pose.normals(), textures, light);
            }
        } finally {
            poses.popPose();
        }
    }

    static void drawBeam(RenderLevelStageEvent event, TeslaClawArt.Media media, Frame frame, long ticks) {
        Vec3 camera = event.getCamera().getPosition();
        Vec3 start = frame.start().subtract(camera), end = frame.end().subtract(camera);
        Vec3 ray = end.subtract(start);
        if (ray.lengthSqr() < 1e-6 || start.lengthSqr() > 64 * 64) return;
        if (effects == null) {
            effects = new EffectGpuCatalog(++effectGeneration, List.of(
                    new EffectGpuCatalog.CpuTexture(ref(media, TeslaClawArt.BEAM_CORE), media.core()),
                    new EffectGpuCatalog.CpuTexture(ref(media, TeslaClawArt.BEAM_GLOW), media.glow()),
                    new EffectGpuCatalog.CpuTexture(ref(media, TeslaClawArt.CLAW_GLOW), media.claw())), List.of());
        }
        var coreType = effects.type(ref(media, TeslaClawArt.BEAM_CORE), EffectMaterial.ADDITIVE);
        var glowType = effects.type(ref(media, TeslaClawArt.BEAM_GLOW), EffectMaterial.ADDITIVE);
        var clawType = effects.type(ref(media, TeslaClawArt.CLAW_GLOW), EffectMaterial.ADDITIVE);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double phase = (ticks + partial) * 3;
        Vec3 axis = ray.normalize();
        Vec3 worldUp = Math.abs(axis.y) > .95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 side = axis.cross(worldUp).normalize();
        Vec3 up = side.cross(axis);
        Vec3[] chain = new Vec3[CHAIN_POINTS];
        Vec3[] outer = new Vec3[CHAIN_POINTS];
        for (int i = 0; i < CHAIN_POINTS; i++) {
            double t = i / (double) (CHAIN_POINTS - 1);
            double taper = Math.sin(t * Math.PI) * Math.min(1, ray.length() / 4);
            double wave = Math.sin(phase * .35 + i * 1.13) * .075 * taper;
            chain[i] = start.lerp(end, t).add(up.scale(wave));
            double winding = i * .995 - phase * .80;
            outer[i] = chain[i].add(side.scale(Math.cos(winding) * .38 * taper))
                    .add(up.scale(Math.sin(winding) * .42 * taper));
        }
        var core = buffers.getBuffer(coreType);
        ribbon(core, chain, .05, 0xeefefeff, phase);
        ribbon(core, outer, .034, 0xa04949ff, phase);
        for (int arc = 0; arc < 4; arc++) {
            Vec3 from = arc < 2 ? start : end;
            Vec3[] points = new Vec3[5];
            double angle = (arc * 2.4) + Math.floor(phase / (arc % 2 == 0 ? 8 : 4)) * 1.7;
            Vec3 outward = side.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
            double sign = arc < 2 ? 1 : -1;
            for (int i = 0; i < points.length; i++) {
                points[i] = from.add(axis.scale(sign * i * .11))
                        .add(outward.scale((i + (i % 2 == 0 ? 0 : .5)) * .095));
            }
            ribbon(core, points, .026, 0x965c5cff, phase);
        }
        buffers.endBatch(coreType);
        var glow = buffers.getBuffer(glowType);
        ribbon(glow, chain, .16, 0x704040ff, phase);
        ribbon(glow, outer, .11, 0x504040ff, phase);
        buffers.endBatch(glowType);
        var claw = buffers.getBuffer(clawType);
        var horizontal = new org.joml.Vector3f(.23f, 0, 0).rotate(event.getCamera().rotation());
        var vertical = new org.joml.Vector3f(0, .23f, 0).rotate(event.getCamera().rotation());
        Vec3 x = new Vec3(horizontal.x, horizontal.y, horizontal.z);
        Vec3 y = new Vec3(vertical.x, vertical.y, vertical.z);
        quad(claw, start.subtract(x).add(y), start.add(x).add(y), start.add(x).subtract(y),
                start.subtract(x).subtract(y), 0x915c5cff, 0, 1);
        buffers.endBatch(clawType);
    }

    private static EffectAssetRef ref(TeslaClawArt.Media media, int id) {
        return new EffectAssetRef(media.imageSha1(), 1, EffectAssetRef.Bank.FX, id);
    }

    private static void ribbon(VertexConsumer out, Vec3[] points, double width, int color, double phase) {
        for (int i = 1; i < points.length; i++) {
            Vec3 from = points[i - 1], to = points[i];
            Vec3 normal = to.subtract(from).cross(from.add(to)).normalize().scale(width);
            float u = (float) ((phase * .1 + i * .33) % .75);
            quad(out, from.subtract(normal), to.subtract(normal), to.add(normal), from.add(normal), color, u, u + .25f);
        }
    }

    private static void quad(VertexConsumer out, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color, float u, float v) {
        vertex(out, a, u, 0, color);
        vertex(out, b, v, 0, color);
        vertex(out, c, v, 1, color);
        vertex(out, d, u, 1, color);
    }

    private static void vertex(VertexConsumer out, Vec3 p, float u, float v, int color) {
        out.addVertex((float) p.x, (float) p.y, (float) p.z).setUv(u, v).setColor(color);
    }
}
