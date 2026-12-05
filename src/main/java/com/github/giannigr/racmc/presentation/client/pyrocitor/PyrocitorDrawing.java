package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponDrawing;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.pyrocitor.PyrocitorMedia;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.content.item.PyrocitorItem;
import com.github.giannigr.racmc.gameplay.weapons.RangedPlayerPose;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorAmmo;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Arrays;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class PyrocitorDrawing extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> WEAPON_TEXTURES =
            Rac1ImportedItemDrawing.textures("pyrocitor");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO_TEXTURES =
            Rac1ImportedItemDrawing.textures("pyrocitor_ammo");
    private static final Rac1ItemTextureLease<ResourceLocation> PILOT_TEXTURES =
            Rac1ImportedItemDrawing.textures("pyrocitor_pilot");
    private static PyrocitorMedia itemArt;
    private static PyrocitorPose.Model heldModel;
    private static final Matrix4f[] HAND_FIT = new Matrix4f[2];
    private static float focalX, focalY;

    private final boolean ammo;

    private PyrocitorDrawing(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    @SubscribeEvent public static void register(RegisterClientExtensionsEvent event) {
        register(event, "pyrocitor", false);
        register(event, "pyrocitor_ammo", true);
    }

    private static void register(RegisterClientExtensionsEvent event, String key, boolean ammo) {
        var id = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
        BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> event.registerItem(new IClientItemExtensions() {
            private PyrocitorDrawing renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new PyrocitorDrawing(ammo);
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                             ItemStack stack, float partial, float equip, float swing) {
                return !ammo;
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity actor, InteractionHand hand, ItemStack stack) {
                var offhand = actor.getOffhandItem();
                return !ammo && hand == InteractionHand.MAIN_HAND
                        && (offhand.isEmpty() || PyrocitorAmmo.matches(offhand)) && PyrocitorClientMedia.current() != null
                        ? HumanoidModel.ArmPose.CROSSBOW_HOLD : null;
            }
        }, item));
    }

    static void clear() {
        WEAPON_TEXTURES.clear();
        AMMO_TEXTURES.clear();
        PILOT_TEXTURES.clear();
        itemArt = null;
        heldModel = null;
        Arrays.fill(HAND_FIT, null);
    }

    static PyrocitorPose.Model heldModel(PyrocitorMedia media) {
        if (itemArt != media) {
            heldModel = PyrocitorPose.idle(media.weapon());
            itemArt = media;
            Arrays.fill(HAND_FIT, null);
        }
        return heldModel;
    }

    static Matrix4f firstPersonFit(PyrocitorMedia media, Matrix4fc projection, boolean left) {
        var model = heldModel(media);
        if (focalX != projection.m00() || focalY != projection.m11()) {
            focalX = projection.m00();
            focalY = projection.m11();
            Arrays.fill(HAND_FIT, null);
        }
        int side = left ? 0 : 1;
        if (HAND_FIT[side] == null) HAND_FIT[side] = PyrocitorPose.firstPerson(projection, left, model);
        return HAND_FIT[side];
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = PyrocitorClientMedia.current();
        if (media == null) return;
        pose.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(pose);
            if (ammo) {
                var art = media.ammo();
                var mesh = art.mesh();
                if (display == ItemDisplayContext.GUI) Rac1ImportedItemDrawing.fitGui(pose, mesh.positions());
                var textures = AMMO_TEXTURES.get(art, Rac1ImportedItemDrawing.epoch(),
                        art.textures().toArray(Rac1Texture[]::new)).toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(pose, buffers, mesh, textures, light, false);
                return;
            }
            var model = heldModel(media);
            var weapon = media.weapon();
            boolean third = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
            boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            if (display.firstPerson()) {
                pose.mulPose(firstPersonFit(media, RenderSystem.getProjectionMatrix(), left));
            } else if (third) {
                placeOnPalm(pose, model, left);
            } else if (display == ItemDisplayContext.GUI) {
                Rac1ImportedItemDrawing.fitGui(pose, model.vertices());
                light = Rac1MeshRenderer.FULL_LIGHT;
            }
            var textures = WEAPON_TEXTURES.get(weapon, Rac1ImportedItemDrawing.epoch(),
                    weapon.textures()).toArray(ResourceLocation[]::new);
            Rac1MeshRenderer.render(pose, buffers, weapon.mesh(), model.vertices(), model.normals(),
                    textures, light, false);
            Rac1GoldWeaponDrawing.overlay(Rac1GoldWeaponDrawing.isGold(stack, display), Rac1GoldWeapon.PYROCITOR,
                    weapon, model.skin(), pose, buffers, light);
            if (display.firstPerson() || third) {
                var pilot = media.pilot();
                var nozzle = model.nozzle();
                pose.translate(nozzle.x, nozzle.y, nozzle.z);
                pose.scale(.5f, .5f, .5f);
                var pilotTextures = PILOT_TEXTURES.get(pilot, Rac1ImportedItemDrawing.epoch(),
                        pilot.textures().toArray(Rac1Texture[]::new)).toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(pose, buffers, pilot.mesh(), pilotTextures, Rac1MeshRenderer.FULL_LIGHT, false);
            }
        } finally {
            pose.popPose();
        }
    }

    private static void placeOnPalm(PoseStack pose, PyrocitorPose.Model model, boolean left) {
        if (!(Rac1BlasterClient.current() instanceof Player player)) {
            pose.mulPose(Axis.XP.rotationDegrees(180));
            pose.mulPose(Axis.ZP.rotationDegrees(left ? 90 : -90));
            pose.scale(PyrocitorPose.PALM_SCALE, PyrocitorPose.PALM_SCALE, PyrocitorPose.PALM_SCALE);
            return;
        }
        var look = RangedPlayerPose.look(player, Rac1BlasterClient.renderPartial(player));
        pose.mulPose(PyrocitorPose.thirdPerson(pose.last().pose(), look.bodyYaw() + look.headYaw(), look.pitch()));
        if ((player.getMainArm() == HumanoidArm.LEFT) == left && player.getMainHandItem().getItem() instanceof PyrocitorItem) {
            PyrocitorView.capture(player, pose.last().pose(), model);
        }
    }
}
