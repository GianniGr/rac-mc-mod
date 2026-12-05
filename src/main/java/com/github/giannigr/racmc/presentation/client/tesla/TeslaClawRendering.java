package com.github.giannigr.racmc.presentation.client.tesla;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponDrawing;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.tesla.TeslaClawArt;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.content.item.TeslaClawItem;
import com.github.giannigr.racmc.gameplay.weapons.RangedPlayerPose;
import com.github.giannigr.racmc.gameplay.weapons.tesla.TeslaClawNetwork.Frame;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Source textures with Minecraft geometry and depth testing. Beam jitter is presentation only. */
public final class TeslaClawRendering extends BlockEntityWithoutLevelRenderer {
    private static final int CHAIN_POINTS = TeslaClawBeamJoin.CHAIN_POINTS;
    private static final Rac1ItemTextureLease<ResourceLocation> HELD_TEXTURE =
            Rac1ImportedItemDrawing.textures("tesla_claw_held");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO_TEXTURE =
            Rac1ImportedItemDrawing.textures("tesla_claw_ammo");
    private static EffectGpuCatalog effects;
    // The global world-FX catalog owns nonnegative generations of the same original textures.
    private static long effectGeneration = Long.MIN_VALUE;
    private final boolean ammo;
    private static TeslaClawArt.Media sampled;
    private static TeslaClawView.Sample idle;
    private static final Matrix4f[] HAND_FIT = new Matrix4f[2];
    private static float focalX, focalY;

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

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                               ItemStack stack, float partial, float equip, float swing) {
                // The fitted/authored hand view replaces the generic equip dip. Native camera bob remains.
                return !ammo;
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return !ammo && hand == InteractionHand.MAIN_HAND && entity instanceof Player player
                        && TeslaClawClient.beaming(player) ? HumanoidModel.ArmPose.BLOCK : null;
            }
        }, item));
    }

    static void clearTextures() {
        HELD_TEXTURE.clear();
        AMMO_TEXTURE.clear();
        sampled = null;
        idle = null;
        Arrays.fill(HAND_FIT, null);
        if (effects != null) {
            effects.close();
            effects = null;
        }
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                      MultiBufferSource buffers, int light, int overlay) {
        var media = TeslaClawResources.get();
        if (media == null) return;
        long epoch = Rac1ImportedItemDrawing.epoch();
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (ammo) {
                var art = media.ammo();
                var textures = AMMO_TEXTURE.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
                Rac1ImportedItemDrawing.fitGui(poses, art.mesh().positions());
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), textures, light, false);
            } else {
                var art = media.held();
                var held = poseItem(media, display, poses);
                if (held == null) return;
                boolean gui = display == ItemDisplayContext.GUI;
                if (gui) {
                    // Keep the authored grip up and show both the side and the claw in item slots.
                    poses.mulPose(TeslaClawView.aim(135, 18));
                    Rac1ImportedItemDrawing.fitGui(poses, held.vertices());
                }
                var textures = HELD_TEXTURE.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), held.vertices(), held.normals(), textures,
                        gui ? Rac1MeshRenderer.FULL_LIGHT : light, !gui && buffers instanceof MultiBufferSource.BufferSource);
                Rac1GoldWeaponDrawing.overlay(Rac1GoldWeaponDrawing.isGold(stack, display), Rac1GoldWeapon.TESLA_CLAW,
                        art, held.skin(), poses, buffers, gui ? Rac1MeshRenderer.FULL_LIGHT : light);
            }
        } finally {
            poses.popPose();
        }
    }

    private static TeslaClawView.Sample poseItem(TeslaClawArt.Media media, ItemDisplayContext display,
                                                  PoseStack poses) {
        var mc = Minecraft.getInstance();
        boolean third = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        boolean left = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        if (display.firstPerson()) {
            return firstPerson(media, RenderSystem.getProjectionMatrix(), left, mc.player, poses);
        }
        var neutral = neutral(media);
        if (third && Rac1BlasterClient.current() instanceof Player other) {
            float partial = Rac1BlasterClient.renderPartial(other);
            var look = RangedPlayerPose.look(other, partial);
            boolean aiming = (other.getMainArm() == HumanoidArm.LEFT) == left && TeslaClawClient.beaming(other);
            poses.mulPose(TeslaClawView.palmCorrection(poses.last().pose(),
                    aiming ? look.bodyYaw() + look.headYaw() : look.bodyYaw(), aiming ? look.pitch() : 12));
            poses.scale(TeslaClawView.PALM_SCALE, TeslaClawView.PALM_SCALE, TeslaClawView.PALM_SCALE);
            if (aiming) {
                TeslaClawClient.captureEmitter(other, poses.last().pose().transformPosition(new Vector3f(neutral.emitter())));
            }
        } else if (third) {
            poses.mulPose(TeslaClawView.aim(180, 12));
            poses.scale(TeslaClawView.PALM_SCALE, TeslaClawView.PALM_SCALE, TeslaClawView.PALM_SCALE);
        }
        return neutral;
    }

    static TeslaClawView.Sample firstPerson(TeslaClawArt.Media media, Matrix4fc projection, boolean left,
                                             Player player, PoseStack poses) {
        var neutral = neutral(media);
        if (focalX != projection.m00() || focalY != projection.m11()) {
            focalX = projection.m00();
            focalY = projection.m11();
            Arrays.fill(HAND_FIT, null);
        }
        int side = left ? 0 : 1;
        if (HAND_FIT[side] == null) HAND_FIT[side] = TeslaClawView.firstPerson(projection, left, neutral);
        if (HAND_FIT[side] == null) return null;
        poses.mulPose(HAND_FIT[side]);
        float age = player != null && (player.getMainArm() == HumanoidArm.LEFT) == left
                ? TeslaClawClient.drawAge() : Float.POSITIVE_INFINITY;
        var draw = media.held().animations()[0].sourceTiming().sourceSeconds();
        return age <= draw[draw.length - 1] ? TeslaClawView.pose(media.held(), 0, age) : neutral;
    }

    private static TeslaClawView.Sample neutral(TeslaClawArt.Media media) {
        if (sampled != media) {
            idle = TeslaClawView.pose(media.held(), 1, 0);
            sampled = media;
            Arrays.fill(HAND_FIT, null);
        }
        return idle;
    }

    static void drawBeam(RenderLevelStageEvent event, TeslaClawArt.Media media, Frame frame, long ticks,
                         TeslaClawBeamJoin.Join join, boolean localHand) {
        drawSegment(event, media, frame.start(), frame.end(), ticks, join, localHand, frame.gold(), true);
    }

    static void drawChain(RenderLevelStageEvent event, TeslaClawArt.Media media, Vec3 from, Vec3 to, long ticks) {
        drawSegment(event, media, from, to, ticks, null, false, true, false);
    }

    private static void drawSegment(RenderLevelStageEvent event, TeslaClawArt.Media media, Vec3 from, Vec3 to,
                                    long ticks, TeslaClawBeamJoin.Join join, boolean localHand, boolean gold,
                                    boolean atClaw) {
        Vec3 camera = event.getCamera().getPosition();
        Vec3 start = from.subtract(camera), end = to.subtract(camera);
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
        double length = ray.length();
        Vec3 axis = ray.scale(1 / length);
        Vec3 worldUp = Math.abs(axis.y) > .95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 side = axis.cross(worldUp).normalize();
        Vec3 up = side.cross(axis);
        Vec3[] chain = new Vec3[CHAIN_POINTS];
        Vec3[] outer = new Vec3[CHAIN_POINTS];
        for (int i = 0; i < CHAIN_POINTS - 1; i++) {
            double t = i / (double) (CHAIN_POINTS - 1);
            double along = length * t;
            boolean joining = join != null && join.covers(i, length);
            double taper = joining ? 0 : Math.sin(t * Math.PI) * Math.min(1, length / 4);
            double wave = Math.sin(phase * .35 + i * 1.13) * .075 * taper;
            Vec3 center = start.lerp(end, t);
            chain[i] = (joining ? join.point(center, along) : center).add(up.scale(wave));
            double winding = i * .995 - phase * .80;
            outer[i] = chain[i].add(side.scale(Math.cos(winding) * .38 * taper))
                    .add(up.scale(Math.sin(winding) * .42 * taper));
        }
        chain[CHAIN_POINTS - 1] = end;
        outer[CHAIN_POINTS - 1] = end;
        var core = buffers.getBuffer(coreType);
        ribbon(core, chain, .05, 0xeefefeff, phase);
        ribbon(core, outer, .034, beamColor(0xa04949ff, gold), phase);
        for (int arc = 0; arc < 4; arc++) {
            // Side arcs retain their accepted world origins; the checked near strip carries the join.
            Vec3 arcStart = arc < 2 ? start : end;
            Vec3[] points = new Vec3[5];
            double angle = (arc * 2.4) + Math.floor(phase / (arc % 2 == 0 ? 8 : 4)) * 1.7;
            Vec3 outward = side.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
            double sign = arc < 2 ? 1 : -1;
            for (int i = 0; i < points.length; i++) {
                points[i] = arcStart.add(axis.scale(sign * i * .11))
                        .add(outward.scale((i + (i % 2 == 0 ? 0 : .5)) * .095));
            }
            ribbon(core, points, .026, beamColor(0x965c5cff, gold), phase);
        }
        buffers.endBatch(coreType);
        var glow = buffers.getBuffer(glowType);
        ribbon(glow, chain, .16, beamColor(0x704040ff, gold), phase);
        ribbon(glow, outer, .11, beamColor(0x504040ff, gold), phase);
        buffers.endBatch(glowType);
        if (!atClaw) return;
        var claw = buffers.getBuffer(clawType);
        float glowRadius = localHand && join != null ? .08f : .23f;
        var horizontal = new Vector3f(glowRadius, 0, 0).rotate(event.getCamera().rotation());
        var vertical = new Vector3f(0, glowRadius, 0).rotate(event.getCamera().rotation());
        Vec3 x = new Vec3(horizontal.x, horizontal.y, horizontal.z);
        Vec3 y = new Vec3(vertical.x, vertical.y, vertical.z);
        Vec3 emitter = chain[0];
        quad(claw, emitter.subtract(x).add(y), emitter.add(x).add(y), emitter.add(x).subtract(y),
                 emitter.subtract(x).subtract(y), beamColor(0x915c5cff, gold), 0, 1);
        buffers.endBatch(clawType);
    }

    private static int beamColor(int argb, boolean gold) {
        // The source swaps the colored strips from blue 0x7f2020 to green 0x207f20 (GS byte order).
        return gold ? (argb & 0xffff0000) | (argb & 0xff) << 8 | (argb >>> 8 & 0xff) : argb;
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
