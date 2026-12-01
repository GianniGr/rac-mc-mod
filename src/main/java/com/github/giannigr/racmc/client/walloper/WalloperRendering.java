package com.github.giannigr.racmc.client.walloper;

import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.walloper.WalloperArt;
import com.github.giannigr.racmc.client.Rac1BlasterClient;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.item.weapon.walloper.WalloperItem;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

public final class WalloperRendering extends BlockEntityWithoutLevelRenderer {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("racmc", "walloper");
    private static final com.github.giannigr.racmc.client.render.Rac1ItemTextureLease<ResourceLocation> HELD =
            Rac1ImportedItemDrawing.textures("walloper_held");
    private static final com.github.giannigr.racmc.client.render.Rac1ItemTextureLease<ResourceLocation> ICON =
            Rac1ImportedItemDrawing.textures("walloper_icon");
    private static WalloperArt.Media sampled;
    private static WalloperView.Sample idle;

    private WalloperRendering() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static void register(RegisterClientExtensionsEvent event) {
        BuiltInRegistries.ITEM.getOptional(ID).ifPresent(item -> {
            if (!(item instanceof WalloperItem)) return;
            event.registerItem(new IClientItemExtensions() {
                private WalloperRendering renderer;

                @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (renderer == null) renderer = new WalloperRendering();
                    return renderer;
                }

                @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                        ItemStack stack, float partial, float equip, float swing) {
                    var action = arm == player.getMainArm() ? WalloperClient.action(player) : null;
                    pose.mulPose(WalloperView.firstPerson(RenderSystem.getProjectionMatrix(),
                            arm == HumanoidArm.LEFT, WalloperClient.age(player, action, partial), equip));
                    return true;
                }
            }, item);
        });
    }

    static void clearTextures() {
        HELD.clear();
        ICON.clear();
        WalloperFx.clear();
        WalloperForearm.clear();
        sampled = null;
        idle = null;
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = WalloperMedia.get();
        if (media == null) return;
        long epoch = Rac1ImportedItemDrawing.epoch();
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (display == ItemDisplayContext.GUI) {
                drawIcon(media, epoch, poses, buffers);
                return;
            }
            if (sampled != media) {
                idle = WalloperView.pose(media.held(), 1, 0);
                sampled = media;
            }
            boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            Player player = null;
            if (display.firstPerson()) {
                player = Minecraft.getInstance().player;
            } else if (display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) {
                if (Rac1BlasterClient.current() instanceof Player holder) player = holder;
                boolean slim = player instanceof AbstractClientPlayer client && client.getSkin().model() == PlayerSkin.Model.SLIM;
                poses.mulPose(WalloperView.thirdPerson(left, slim));
            } else {
                Rac1ImportedItemDrawing.fitGui(poses, idle.vertices());
            }
            boolean main = player != null && (player.getMainArm() == HumanoidArm.LEFT) == left;
            float partial = player == null ? 0 : display.firstPerson()
                    ? Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false)
                    : Rac1BlasterClient.renderPartial(player);
            float age = main ? WalloperClient.age(player, WalloperClient.action(player), partial) : Float.POSITIVE_INFINITY;
            var sample = WalloperView.at(media.held(), idle, age,
                    main ? WalloperClient.drawAge(player, partial) : Float.POSITIVE_INFINITY);
            if (display.firstPerson() && player instanceof AbstractClientPlayer local && !local.isInvisible()) {
                WalloperForearm.draw(local, left, poses, buffers, light, overlay);
            }
            var textures = HELD.get(media, epoch, media.held().textures()).toArray(ResourceLocation[]::new);
            Rac1MeshRenderer.render(poses, buffers, media.held().mesh(), sample.vertices(), sample.normals(),
                    textures, light, buffers instanceof MultiBufferSource.BufferSource);
            WalloperFx.draw(media, poses, buffers, sample.fist(), age, display.firstPerson());
        } finally {
            poses.popPose();
        }
    }

    private static void drawIcon(WalloperArt.Media media, long epoch, PoseStack pose, MultiBufferSource buffers) {
        var id = ICON.get(media, epoch, new Rac1Texture[]{media.itemIcon()}).getFirst();
        var out = buffers.getBuffer(RenderType.text(id));
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i < 2 ? 1 : 0;
            out.addVertex(pose.last(), u - .5f, .5f - v, 0).setColor(-1).setUv(u, v)
                    .setLight(Rac1MeshRenderer.FULL_LIGHT);
        }
    }
}
