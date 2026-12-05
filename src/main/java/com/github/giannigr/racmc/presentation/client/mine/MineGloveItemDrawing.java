package com.github.giannigr.racmc.presentation.client.mine;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponDrawing;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.games.rac1.asset.mine.MineGloveArt;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.presentation.client.bomb.GloveSkinCuff;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveItem;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveStock;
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
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Source geometry for the ordinary item rendering entry points. */
public final class MineGloveItemDrawing extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> GLOVE = Rac1ImportedItemDrawing.textures("mine_glove_held");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO = Rac1ImportedItemDrawing.textures("mine_glove_ammo");
    private static MineGloveArt.Media sampled;
    private static Sample neutral;
    private static final float[] EQUIP = new float[2];
    private static final float[] PARTIAL = new float[2];
    private final boolean ammo;

    record Sample(float[] vertices, float[] normals, float[] skin, MineGloveView.Grip grip) {}

    public static GloveSkinCuff.Profile skinCuff(boolean slim) {
        return MineGloveMedia.get() == null ? null : cuffProfile(slim);
    }

    static GloveSkinCuff.Profile cuffProfile(boolean slim) {
        return new GloveSkinCuff.Profile(slim ? 5.13f : 4.13f, 0, 0, slim ? .76f : .70f, .62f);
    }

    private MineGloveItemDrawing(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    public static void register(RegisterClientExtensionsEvent event) {
        register(event, MineGloveStock.WEAPON, false);
        register(event, MineGloveStock.AMMO, true);
    }

    private static void register(RegisterClientExtensionsEvent event, String key, boolean ammo) {
        var id = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
        BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> event.registerItem(new IClientItemExtensions() {
            private MineGloveItemDrawing renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new MineGloveItemDrawing(ammo);
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                               ItemStack stack, float partial, float equipProgress,
                                                               float swing) {
                if (ammo) return false;
                int side = arm == HumanoidArm.LEFT ? 0 : 1;
                EQUIP[side] = equipProgress;
                PARTIAL[side] = partial;
                return true; // Keep native view bob, replace the generic hand dip with the fitted transition.
            }
        }, item));
    }

    static void invalidate() {
        GLOVE.clear();
        AMMO.clear();
        sampled = null;
        neutral = null;
        Arrays.fill(EQUIP, 0);
        Arrays.fill(PARTIAL, 0);
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                      MultiBufferSource buffers, int light, int overlay) {
        var media = MineGloveMedia.get();
        if (media == null) return;
        long epoch = Rac1ImportedItemDrawing.epoch();
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (ammo) {
                var art = media.ammo();
                var textures = AMMO.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
                Rac1ImportedItemDrawing.fitGui(poses, art.mesh().positions());
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), textures,
                        display == ItemDisplayContext.GUI ? Rac1MeshRenderer.FULL_LIGHT : light, false);
                return;
            }
            if (display == ItemDisplayContext.GUI) {
                drawGui(media, epoch, poses, buffers, Rac1GoldWeaponDrawing.isGold(stack, display));
                return;
            }
            var sample = sample(media);
            boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            if (display.firstPerson()) {
                var player = Minecraft.getInstance().player;
                int side = left ? 0 : 1;
                var fitted = firstPerson(media, RenderSystem.getProjectionMatrix(), player, left, EQUIP[side], PARTIAL[side]);
                if (fitted == null) return;
                poses.mulPose(fitted);
            } else if (display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) {
                var actor = Rac1BlasterClient.current() instanceof AbstractClientPlayer player ? player : null;
                boolean slim = actor != null && actor.getSkin().model() == PlayerSkin.Model.SLIM;
                poses.mulPose(MineGloveView.palm(left, slim));
                if (actor != null && actor.getMainArm() == (left ? HumanoidArm.LEFT : HumanoidArm.RIGHT)
                        && actor.getMainHandItem().getItem() instanceof MineGloveItem) {
                    var grip = sample.grip();
                    MineGloveClient.palm(actor, poses.last().pose().transformPosition(new Vector3f(grip.origin())));
                    if (MineGloveClient.loaded(actor)) {
                        poses.pushPose();
                        poses.mulPose(MineGloveView.loadedMine(grip, slim));
                        MineGloveMineRenderer.mesh(media, 0, 0, poses, buffers, light);
                        poses.popPose();
                    }
                }
            } else {
                Rac1ImportedItemDrawing.fitGui(poses, sample.vertices());
            }
            var art = media.glove();
            var textures = GLOVE.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
            Rac1MeshRenderer.render(poses, buffers, art.mesh(), sample.vertices(), sample.normals(), textures, light, false);
            Rac1GoldWeaponDrawing.overlay(Rac1GoldWeaponDrawing.isGold(stack, display), Rac1GoldWeapon.MINE_GLOVE,
                    art, sample.skin(), poses, buffers, light);
        } finally {
            poses.popPose();
        }
    }

    static Matrix4f firstPerson(MineGloveArt.Media media, Matrix4fc projection, Player player, boolean left,
                                float equip, float partial) {
        var sample = sample(media);
        boolean primary = player != null && player.getMainArm() == (left ? HumanoidArm.LEFT : HumanoidArm.RIGHT);
        float shift = primary ? MineGloveClient.recovery(player, partial) : 0;
        float windup = primary && shift == 0 ? MineGloveClient.windup(player, partial) : 0;
        return MineGloveView.hand(projection, left, equip, windup, shift, sample.vertices(), sample.grip().origin());
    }

    static Sample sample(MineGloveArt.Media media) {
        if (sampled != media) {
            var art = media.glove();
            var vertices = new float[art.mesh().positions().length];
            var normals = new float[vertices.length];
            var skin = Rac1AnimationEvaluator.evaluate(art.skeleton(), art.animations()[1], 0, 1);
            Rac1AnimationEvaluator.pose(art.mesh(), skin, vertices, normals);
            neutral = new Sample(vertices, normals, skin, MineGloveView.grip(art));
            sampled = media;
        }
        return neutral;
    }

    private static void drawGui(MineGloveArt.Media media, long epoch, PoseStack poses, MultiBufferSource buffers,
                                boolean gold) {
        var art = media.glove();
        var sample = sample(media);
        var textures = GLOVE.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
        Rac1ImportedItemDrawing.drawGui(poses, buffers, art.mesh(), sample.vertices(), sample.normals(), textures);
        Rac1GoldWeaponDrawing.overlay(gold, Rac1GoldWeapon.MINE_GLOVE,
                art, sample.skin(), poses, buffers, Rac1MeshRenderer.FULL_LIGHT);
    }
}
