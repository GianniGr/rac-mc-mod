package com.github.giannigr.racmc.client.taunter;

import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.taunter.TaunterMedia;
import com.github.giannigr.racmc.client.Rac1BlasterClient;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.item.weapon.RangedPlayerPose;
import com.github.giannigr.racmc.item.weapon.taunter.TaunterItem;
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

public final class TaunterRendering extends BlockEntityWithoutLevelRenderer {
    public static final ResourceLocation ITEM = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "taunter");
    private static final Rac1ItemTextureLease<ResourceLocation> MESH =
            Rac1ImportedItemDrawing.textures("taunter_held");
    private static final Rac1ItemTextureLease<ResourceLocation> EMBLEM = new Rac1ItemTextureLease<>(
            (index, texture) -> Rac1ClientTextures.registerClamped("taunter_emblem", texture),
            Rac1ClientTextures::release);
    private static TaunterMedia cachedMedia;
    private static TaunterView.Sample idle;
    private static TaunterView.Sample[] whistle;
    private static TaunterView.Sample[] framing;
    private static final Matrix4f[] HAND_FIT = new Matrix4f[2];
    private static float focalX, focalY;

    private TaunterRendering() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static void register(RegisterClientExtensionsEvent event) {
        BuiltInRegistries.ITEM.getOptional(ITEM).filter(TaunterItem.class::isInstance)
                .ifPresent(item -> event.registerItem(new IClientItemExtensions() {
                    private TaunterRendering renderer;

                    @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                        if (renderer == null) renderer = new TaunterRendering();
                        return renderer;
                    }

                    @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                            ItemStack stack, float partial, float equip, float swing) {
                        return true;
                    }

                    @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand,
                                                                      ItemStack stack) {
                        return hand == InteractionHand.MAIN_HAND && entity instanceof Player player
                                && TaunterClient.sounding(player) ? HumanoidModel.ArmPose.BLOCK : null;
                    }
                }, item));
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = TaunterResources.get(true);
        if (media == null) return;
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            long epoch = Rac1ImportedItemDrawing.epoch();
            if (display == ItemDisplayContext.GUI) {
                drawEmblem(media, epoch, poses, buffers);
                return;
            }
            prepare(media);
            var sample = idle;
            boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            if (display.firstPerson()) {
                sample = firstPerson(media, RenderSystem.getProjectionMatrix(), left, Minecraft.getInstance().player, poses);
            } else if (display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) {
                sample = thirdPerson(left, poses);
            } else {
                poses.mulPose(TaunterView.aim(180, 0));
                Rac1ImportedItemDrawing.fitGui(poses, idle.vertices());
            }
            if (sample == null) return;
            var art = media.held();
            var textures = MESH.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
            Rac1MeshRenderer.render(poses, buffers, art.mesh(), sample.vertices(), sample.normals(), textures, light,
                    buffers instanceof MultiBufferSource.BufferSource);
        } finally {
            poses.popPose();
        }
    }

    private static TaunterView.Sample thirdPerson(boolean left, PoseStack poses) {
        Player player = Rac1BlasterClient.current() instanceof Player model ? model : null;
        float yaw = 180, pitch = 10;
        boolean active = player != null && (player.getMainArm() == HumanoidArm.LEFT) == left && TaunterClient.sounding(player);
        if (player == null) {
            poses.mulPose(TaunterView.aim(yaw, pitch));
        } else {
            var look = RangedPlayerPose.look(player, Rac1BlasterClient.renderPartial(player));
            yaw = look.bodyYaw() + (active ? look.headYaw() : 0);
            pitch = active ? look.pitch() : pitch;
            poses.mulPose(TaunterView.palmCorrection(poses.last().pose(), yaw, pitch));
        }
        poses.scale(TaunterView.PALM_SCALE, TaunterView.PALM_SCALE, TaunterView.PALM_SCALE);
        var sample = active ? whistle(player) : idle;
        if (player != null && (player.getMainArm() == HumanoidArm.LEFT) == left) {
            var matrix = poses.last().pose();
            TaunterClient.capture(player, matrix.transformPosition(new Vector3f(sample.horn())),
                    matrix.transformDirection(new Vector3f(0, 0, 1)));
        }
        return sample;
    }

    static TaunterView.Sample firstPerson(TaunterMedia media, Matrix4fc projection, boolean left,
                                         Player player, PoseStack poses) {
        prepare(media);
        if (focalX != projection.m00() || focalY != projection.m11()) {
            focalX = projection.m00();
            focalY = projection.m11();
            Arrays.fill(HAND_FIT, null);
        }
        int side = left ? 0 : 1;
        if (HAND_FIT[side] == null) HAND_FIT[side] = TaunterView.firstPerson(projection, left, idle, framing);
        if (HAND_FIT[side] == null) return null;
        poses.mulPose(HAND_FIT[side]);
        return player != null && (player.getMainArm() == HumanoidArm.LEFT) == left && TaunterClient.sounding(player)
                ? whistle(player) : idle;
    }

    private static TaunterView.Sample whistle(Player player) {
        int frame = TaunterClient.whistleFrame(player, whistle.length);
        return whistle[frame];
    }

    private static void prepare(TaunterMedia media) {
        if (cachedMedia == media) return;
        idle = TaunterView.sample(media.held(), 1, 0);
        var times = media.held().animations()[3].sourceTiming().sourceSeconds();
        whistle = new TaunterView.Sample[times.length];
        for (int i = 0; i < times.length; i++) whistle[i] = TaunterView.sample(media.held(), 3, times[i]);
        framing = Arrays.copyOf(whistle, whistle.length + 1);
        framing[whistle.length] = idle;
        Arrays.fill(HAND_FIT, null);
        cachedMedia = media;
    }

    static void clear() {
        MESH.clear();
        EMBLEM.clear();
        cachedMedia = null;
        idle = null;
        whistle = null;
        framing = null;
        Arrays.fill(HAND_FIT, null);
    }

    private static void drawEmblem(TaunterMedia media, long epoch, PoseStack poses, MultiBufferSource buffers) {
        var texture = EMBLEM.get(media, epoch, new Rac1Texture[]{media.emblem()}).getFirst();
        var out = buffers.getBuffer(RenderType.text(texture));
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i < 2 ? 1 : 0;
            out.addVertex(poses.last(), u - .5f, .5f - v, 0).setColor(-1).setUv(u, v)
                    .setLight(Rac1MeshRenderer.FULL_LIGHT);
        }
    }
}
