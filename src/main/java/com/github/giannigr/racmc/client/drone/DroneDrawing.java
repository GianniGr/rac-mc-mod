package com.github.giannigr.racmc.client.drone;

import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.drone.DroneArt;
import com.github.giannigr.racmc.client.Rac1BlasterClient;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.item.weapon.RangedPlayerPose;
import com.github.giannigr.racmc.item.weapon.drone.DroneDeviceItem;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Separate fit for the hand camera, world palm and GUI emblem. */
public final class DroneDrawing extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> HELD = Rac1ImportedItemDrawing.textures("drone_device");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO = Rac1ImportedItemDrawing.textures("drone_ammo");
    private static final Rac1ItemTextureLease<ResourceLocation> ICON = new Rac1ItemTextureLease<>(
            (i, texture) -> Rac1ClientTextures.registerClamped("drone_active_icon", texture), Rac1ClientTextures::release);
    private static final Matrix4f[] FIT = new Matrix4f[2];
    private static DroneArt.Media sampled;
    private static DroneFit.Sample neutral;
    private static float focalX;
    private static float focalY;

    private final boolean ammo;

    private DroneDrawing(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    public static void register(RegisterClientExtensionsEvent event, Item device, Item ammo) {
        registerItem(event, device, false);
        registerItem(event, ammo, true);
    }

    private static void registerItem(RegisterClientExtensionsEvent event, Item item, boolean ammo) {
        event.registerItem(new IClientItemExtensions() {
            private DroneDrawing renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new DroneDrawing(ammo);
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                               ItemStack stack, float partial, float equip, float swing) {
                // Native camera bob remains; the fitted device owns its short take-out and use.
                return !ammo;
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return !ammo && hand == InteractionHand.MAIN_HAND && entity instanceof Player player
                        && DroneClient.deployAge(player, 0) < 7 ? HumanoidModel.ArmPose.BLOCK : null;
            }
        }, item);
    }

    static void invalidate() {
        HELD.clear();
        AMMO.clear();
        ICON.clear();
        sampled = null;
        neutral = null;
        Arrays.fill(FIT, null);
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = DroneResources.get();
        if (media == null) return;
        long epoch = Rac1ImportedItemDrawing.epoch();
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (ammo) {
                var art = media.ammo();
                var textures = AMMO.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
                Rac1ImportedItemDrawing.fitGui(poses, art.mesh().positions());
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), textures, light, false);
            } else if (display == ItemDisplayContext.GUI) {
                drawIcon(media, epoch, poses, buffers);
            } else {
                if (!pose(media, display, poses)) return;
                var art = media.held();
                var textures = HELD.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
                var sample = neutral(media);
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), sample.vertices(), sample.normals(),
                        textures, light, buffers instanceof MultiBufferSource.BufferSource);
            }
        } finally {
            poses.popPose();
        }
    }

    private static boolean pose(DroneArt.Media art, ItemDisplayContext display, PoseStack poses) {
        var mc = Minecraft.getInstance();
        boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        if (display.firstPerson())
            return firstPerson(art, RenderSystem.getProjectionMatrix(), left, mc.player, partial, poses);
        if (display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) {
            if (Rac1BlasterClient.current() instanceof Player player) {
                partial = Rac1BlasterClient.renderPartial(player);
                var look = RangedPlayerPose.look(player, partial);
                boolean main = (player.getMainArm() == HumanoidArm.LEFT) == left;
                boolean aiming = main && DroneClient.deployAge(player, partial) < 7;
                poses.mulPose(DroneFit.palm(poses.last().pose(),
                        look.bodyYaw() + (aiming ? look.headYaw() : 0), look.pitch(), aiming));
                if (aiming) DroneClient.capturePalm(player, poses.last().pose().transformPosition(DroneFit.socket()));
            } else {
                poses.mulPose(DroneFit.direction(180, 13));
                poses.scale(DroneFit.PALM_SCALE, DroneFit.PALM_SCALE, DroneFit.PALM_SCALE);
            }
        } else {
            poses.mulPose(DroneFit.direction(225, 28));
            Rac1ImportedItemDrawing.fitGui(poses, neutral(art).vertices());
        }
        return true;
    }

    static boolean firstPerson(DroneArt.Media art, Matrix4fc projection, boolean left,
                               Player player, float partial, PoseStack poses) {
        var sample = neutral(art);
        if (focalX != projection.m00() || focalY != projection.m11()) {
            focalX = projection.m00();
            focalY = projection.m11();
            Arrays.fill(FIT, null);
        }
        int side = left ? 0 : 1;
        if (FIT[side] == null) FIT[side] = DroneFit.firstPerson(projection, left, sample);
        if (FIT[side] == null) return false;
        if (player != null && (player.getMainArm() == HumanoidArm.LEFT) == left
                && player.getMainHandItem().getItem() instanceof DroneDeviceItem) {
            float equip = Math.max(0, 1 - DroneClient.equipAge(partial) / 5);
            float use = (float) Math.sin(Math.PI * Math.min(1, DroneClient.deployAge(player, partial) / 6));
            poses.translate(0, -.16 * equip * equip + .04 * use, 0);
            poses.mulPose(Axis.XP.rotationDegrees(13 * equip - 4 * use));
        }
        poses.mulPose(FIT[side]);
        return true;
    }

    private static DroneFit.Sample neutral(DroneArt.Media media) {
        if (sampled != media) {
            sampled = media;
            neutral = DroneFit.sample(media.held(), 1, false);
            Arrays.fill(FIT, null);
        }
        return neutral;
    }

    private static void drawIcon(DroneArt.Media media, long epoch, PoseStack poses, MultiBufferSource buffers) {
        var texture = ICON.get(media, epoch, new Rac1Texture[]{media.activeIcon()}).getFirst();
        var out = buffers.getBuffer(RenderType.text(texture));
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i < 2 ? 1 : 0;
            out.addVertex(poses.last(), u - .5f, .5f - v, 0).setColor(-1).setUv(u, v)
                    .setLight(Rac1MeshRenderer.FULL_LIGHT);
        }
    }
}
