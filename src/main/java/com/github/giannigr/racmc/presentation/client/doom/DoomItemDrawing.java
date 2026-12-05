package com.github.giannigr.racmc.presentation.client.doom;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponDrawing;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.doom.DoomMedia;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.presentation.client.bomb.GloveSkinCuff;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Vector3f;

/** Native item contexts, with separate hand camera and body-palm geometry. */
public final class DoomItemDrawing extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> GLOVE = Rac1ImportedItemDrawing.textures("doom_glove");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO = Rac1ImportedItemDrawing.textures("doom_ammo");

    private static final float[] EQUIP = new float[2];
    private static final float[] PARTIAL = new float[2];
    private static DoomMedia sampled;
    private static Rac1ImportedItemPose.Sample idle;
    private static Vector3f idleSocket;
    private final boolean ammo;

    public static GloveSkinCuff.Profile skinCuff(boolean slim) {
        return DoomResources.get() == null ? null : cuffProfile(slim);
    }

    static GloveSkinCuff.Profile cuffProfile(boolean slim) {
        return new GloveSkinCuff.Profile(3.9f, 0, .85f, slim ? .56f : .48f, .40f);
    }

    private DoomItemDrawing(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    public static void register(RegisterClientExtensionsEvent event) {
        register(event, "glove_of_doom", false);
        register(event, "glove_of_doom_ammo", true);
    }

    private static void register(RegisterClientExtensionsEvent event, String key, boolean ammo) {
        var id = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
        BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> event.registerItem(new IClientItemExtensions() {
            private DoomItemDrawing renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new DoomItemDrawing(ammo);
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                               ItemStack stack, float partial, float equip, float swing) {
                if (ammo) return false;
                int side = arm == HumanoidArm.LEFT ? 0 : 1;
                EQUIP[side] = equip;
                PARTIAL[side] = partial;
                return true; // Keep vanilla camera bob/look lag, but use the glove's own hand fit.
            }
        }, item));
    }

    static void invalidate() {
        GLOVE.clear();
        AMMO.clear();
        sampled = null;
        idle = null;
        idleSocket = null;
        Arrays.fill(EQUIP, 0);
        Arrays.fill(PARTIAL, 0);
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                      MultiBufferSource buffers, int light, int overlay) {
        var media = DoomResources.get();
        if (media == null) return;
        long epoch = Rac1ImportedItemDrawing.epoch();
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (ammo) {
                var art = media.ammo();
                Rac1ImportedItemDrawing.fitGui(poses, art.mesh().positions());
                Rac1MeshRenderer.render(poses, buffers, art.mesh(),
                        AMMO.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new),
                        display == ItemDisplayContext.GUI ? Rac1MeshRenderer.FULL_LIGHT : light, false);
                return;
            }
            if (sampled != media) {
                sampled = media;
                idle = Rac1ImportedItemPose.sample(media.glove(), 1, 0);
                idleSocket = DoomGloveView.socket(media.glove(), 1, 0);
            }
            boolean gold = Rac1GoldWeaponDrawing.isGold(stack, display);
            if (display == ItemDisplayContext.GUI) drawGui(media, epoch, poses, buffers, gold);
            else drawGlove(media, display, poses, buffers, light, epoch, gold);
        } finally {
            poses.popPose();
        }
    }

    private static void drawGlove(DoomMedia media, ItemDisplayContext display, PoseStack poses,
                                   MultiBufferSource buffers, int light, long epoch, boolean gold) {
        boolean third = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        boolean first = display.firstPerson();
        boolean left = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        Player wearer = first ? Minecraft.getInstance().player
                : third && Rac1BlasterClient.current() instanceof Player p ? p : null;
        boolean slim = wearer instanceof AbstractClientPlayer avatar && avatar.getSkin().model() == PlayerSkin.Model.SLIM;
        boolean activeHand = wearer != null && (wearer.getMainArm() == HumanoidArm.LEFT) == left;
        int side = left ? 0 : 1;
        float partial = first ? PARTIAL[side] : wearer == null ? 0 : Rac1BlasterClient.renderPartial(wearer);
        var motion = activeHand ? DoomClient.motion(wearer, partial) : DoomGloveView.motion(-1, -1);
        var sample = idle;
        var socket = idleSocket;
        if (first) {
            float equip = Math.clamp(EQUIP[side], 0, 1);
            poses.mulPose(DoomGloveView.firstPerson(RenderSystem.getProjectionMatrix(), left, motion, equip));
            if (equip > .001f) {
                float[] times = media.glove().animations()[0].times();
                float at = (1 - equip) * times[times.length - 1];
                sample = Rac1ImportedItemPose.sample(media.glove(), 0, at);
                socket = DoomGloveView.socket(media.glove(), 0, at);
            }
        } else if (third) {
            poses.mulPose(DoomGloveView.inPalm(left, slim));
        } else {
            Rac1ImportedItemDrawing.fitGui(poses, idle.positions());
        }
        var art = media.glove();
        Rac1MeshRenderer.render(poses, buffers, art.mesh(), sample.positions(), sample.normals(),
                GLOVE.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new), light, false);
        Rac1GoldWeaponDrawing.overlay(gold, Rac1GoldWeapon.GLOVE_OF_DOOM, art, sample.skin(), poses, buffers, light);
        if (activeHand && DoomClient.showsCanister(wearer, partial)) {
            poses.translate(socket.x, socket.y, socket.z);
            if (first) DoomClient.captureHand(wearer, poses.last().pose(), RenderSystem.getProjectionMatrix());
            DoomEntityDrawing.canister(media, poses, buffers, light, DoomGloveView.carriedCanisterScale(first, slim));
        }
    }

    private static void drawGui(DoomMedia media, long epoch, PoseStack poses, MultiBufferSource buffers, boolean gold) {
        var art = media.glove();
        var textures = GLOVE.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
        Rac1ImportedItemDrawing.drawGui(poses, buffers, art.mesh(), idle.positions(), idle.normals(), textures);
        Rac1GoldWeaponDrawing.overlay(gold, Rac1GoldWeapon.GLOVE_OF_DOOM,
                art, idle.skin(), poses, buffers, Rac1MeshRenderer.FULL_LIGHT);
    }
}
