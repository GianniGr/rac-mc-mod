package com.github.giannigr.racmc.client.morph;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.morph.MorphORayMedia;
import com.github.giannigr.racmc.client.Rac1BlasterClient;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.item.weapon.RangedPlayerPose;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

final class MorphORayItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> HELD = Rac1ImportedItemDrawing.textures("morph_o_ray_held");
    private static final Rac1ItemTextureLease<ResourceLocation> EMBLEM = new Rac1ItemTextureLease<>(
            (index, texture) -> Rac1ClientTextures.registerClamped("morph_o_ray_active_emblem", texture),
            Rac1ClientTextures::release);
    private static final Matrix4f[] FIT = new Matrix4f[2];
    private static MorphORayMedia sampled;
    private static MorphORayView.Sample idle;
    private static float focalX, focalY;

    private MorphORayItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    static void register(RegisterClientExtensionsEvent event) {
        var id = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "morph_o_ray");
        BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> event.registerItem(new IClientItemExtensions() {
            private MorphORayItemRenderer renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new MorphORayItemRenderer();
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                             ItemStack stack, float partial, float equip, float swing) {
                return true; // Keep native bob, but skip the generic dip that would move the fitted emitter.
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return hand == InteractionHand.MAIN_HAND && entity instanceof Player player
                        && MorphORayClient.beaming(player) ? HumanoidModel.ArmPose.BLOCK : null;
            }
        }, item));
    }

    static void clear() {
        HELD.clear();
        EMBLEM.clear();
        sampled = null;
        idle = null;
        Arrays.fill(FIT, null);
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = MorphORayResources.get(true);
        if (media == null) return;
        long epoch = Rac1ImportedItemDrawing.epoch();
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (display == ItemDisplayContext.GUI) {
                var icon = EMBLEM.get(media, epoch, new Rac1Texture[]{media.emblem()}).getFirst();
                var out = buffers.getBuffer(RenderType.text(icon));
                for (int i = 0; i < 4; i++) {
                    float u = i == 1 || i == 2 ? 1 : 0;
                    float v = i < 2 ? 1 : 0;
                    out.addVertex(poses.last(), u - .5f, .5f - v, 0).setColor(-1).setUv(u, v)
                            .setLight(Rac1MeshRenderer.FULL_LIGHT);
                }
                return;
            }
            var sample = idle(media);
            boolean left = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
            if (display.firstPerson()) {
                if (!firstPerson(media, RenderSystem.getProjectionMatrix(), left, poses)) return;
                if (Minecraft.getInstance().player != null
                        && (Minecraft.getInstance().player.getMainArm() == HumanoidArm.LEFT) == left) {
                    sample = drawSample(media);
                }
            } else if (display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) {
                if (Rac1BlasterClient.current() instanceof Player other) {
                    var look = RangedPlayerPose.look(other, Rac1BlasterClient.renderPartial(other));
                    boolean aiming = (other.getMainArm() == HumanoidArm.LEFT) == left && MorphORayClient.beaming(other);
                    poses.mulPose(MorphORayView.palmCorrection(poses.last().pose(),
                            aiming ? look.bodyYaw() + look.headYaw() : look.bodyYaw(), aiming ? look.pitch() : 12));
                    poses.scale(MorphORayView.PALM_SCALE, MorphORayView.PALM_SCALE, MorphORayView.PALM_SCALE);
                    translateGrip(poses);
                    if (aiming) MorphORayClient.capture(other, poses.last().pose(), sample.emitter());
                } else {
                    poses.mulPose(MorphORayView.aim(180, 12));
                    poses.scale(MorphORayView.PALM_SCALE, MorphORayView.PALM_SCALE, MorphORayView.PALM_SCALE);
                    translateGrip(poses);
                }
            } else {
                poses.mulPose(MorphORayView.aim(180, 0));
                Rac1ImportedItemDrawing.fitGui(poses, sample.vertices());
            }
            var textures = HELD.get(media, epoch, media.held().textures()).toArray(ResourceLocation[]::new);
            Rac1MeshRenderer.render(poses, buffers, media.held().mesh(), sample.vertices(), sample.normals(),
                    textures, light, buffers instanceof MultiBufferSource.BufferSource);
        } finally {
            poses.popPose();
        }
    }

    static MorphORayView.Sample idle(MorphORayMedia media) {
        if (sampled != media) {
            idle = MorphORayView.idle(media.held());
            sampled = media;
            Arrays.fill(FIT, null);
        }
        return idle;
    }

    private static void translateGrip(PoseStack poses) {
        poses.translate(-MorphORayView.GRIP_X, -MorphORayView.GRIP_Y, -MorphORayView.GRIP_Z);
    }

    static MorphORayView.Sample drawSample(MorphORayMedia media) {
        float age = MorphORayClient.drawAge();
        return age >= 0 && age < .9f ? MorphORayView.pose(media.held(), 0, age) : idle(media);
    }

    static boolean firstPerson(MorphORayMedia media, Matrix4fc projection, boolean left, PoseStack poses) {
        var sample = idle(media);
        if (focalX != projection.m00() || focalY != projection.m11()) {
            focalX = projection.m00();
            focalY = projection.m11();
            Arrays.fill(FIT, null);
        }
        int hand = left ? 0 : 1;
        if (FIT[hand] == null) FIT[hand] = MorphORayView.firstPerson(projection, left, sample);
        if (FIT[hand] == null) return false;
        poses.mulPose(FIT[hand]);
        return true;
    }
}
