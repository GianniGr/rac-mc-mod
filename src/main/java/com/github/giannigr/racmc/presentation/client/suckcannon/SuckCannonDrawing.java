package com.github.giannigr.racmc.presentation.client.suckcannon;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponDrawing;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.suckcannon.SuckCannonMedia;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.RangedPlayerPose;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonItem;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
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
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class SuckCannonDrawing extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> HELD = Rac1ImportedItemDrawing.textures("suck_cannon");
    private static final Matrix4f[] HAND_FIT = new Matrix4f[2];
    private static SuckCannonMedia current;
    private static SuckCannonPose.Sample idle;
    private static SuckCannonPose.Sample loaded;
    private static float focalX, focalY;

    private SuckCannonDrawing() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @SubscribeEvent public static void initialize(FMLClientSetupEvent event) {
        event.enqueueWork(SuckCannonClient::install);
    }

    @SubscribeEvent public static void extensions(RegisterClientExtensionsEvent event) {
        BuiltInRegistries.ITEM.getOptional(id("suck_cannon")).filter(SuckCannonItem.class::isInstance)
                .ifPresent(item -> event.registerItem(new IClientItemExtensions() {
                    private SuckCannonDrawing renderer;

                    @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                        if (renderer == null) renderer = new SuckCannonDrawing();
                        return renderer;
                    }

                    @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player,
                                                                     HumanoidArm arm, ItemStack stack, float partial,
                                                                     float equip, float swing) {
                        return SuckCannonClient.media() != null;
                    }

                    @Override public HumanoidModel.ArmPose getArmPose(LivingEntity actor, InteractionHand hand,
                                                                      ItemStack stack) {
                        return hand == InteractionHand.MAIN_HAND && actor.getOffhandItem().isEmpty()
                                && SuckCannonClient.media() != null ? HumanoidModel.ArmPose.CROSSBOW_HOLD : null;
                    }
                }, item));
    }

    @SubscribeEvent public static void shotRenderer(EntityRenderersEvent.RegisterRenderers event) {
        BuiltInRegistries.ENTITY_TYPE.getOptional(id("suck_cannon_shot")).ifPresent(type -> registerShot(event, type));
    }

    @SuppressWarnings("unchecked")
    private static void registerShot(EntityRenderersEvent.RegisterRenderers event,
                                     net.minecraft.world.entity.EntityType<?> type) {
        event.registerEntityRenderer(
                (net.minecraft.world.entity.EntityType<com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonShot>) type,
                SuckCannonShotRenderer::new);
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }

    static void clear() {
        HELD.clear();
        current = null;
        idle = null;
        loaded = null;
        Arrays.fill(HAND_FIT, null);
    }

    private static SuckCannonPose.Sample idle(SuckCannonMedia art) {
        if (current != art) {
            idle = SuckCannonPose.sample(art.held(), 1, 0);
            loaded = SuckCannonPose.sample(art.held(), 6, 0);
            current = art;
            Arrays.fill(HAND_FIT, null);
        }
        return idle;
    }

    static Matrix4f firstPerson(SuckCannonMedia art, Matrix4fc projection, boolean left) {
        var neutral = idle(art);
        if (focalX != projection.m00() || focalY != projection.m11()) {
            focalX = projection.m00();
            focalY = projection.m11();
            Arrays.fill(HAND_FIT, null);
        }
        int side = left ? 0 : 1;
        if (HAND_FIT[side] == null) HAND_FIT[side] = SuckCannonPose.firstPerson(projection, left, neutral);
        return HAND_FIT[side];
    }

    static SuckCannonPose.Sample held(SuckCannonMedia art, Player owningHand, ItemStack stack, float partial) {
        var neutral = idle(art);
        var action = SuckCannonClient.action(owningHand, partial);
        if (action != null) return SuckCannonPose.sample(art.held(), action.sequence(), action.seconds());
        if (stack.getItem() instanceof SuckCannonItem cannon && !cannon.magazine(stack).isEmpty()) {
            return loaded;
        }
        return neutral;
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        var art = SuckCannonClient.media();
        if (art == null) return;
        long epoch = Rac1ImportedItemDrawing.epoch();
        pose.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(pose);
            if (display == ItemDisplayContext.GUI) {
                drawGui(art, epoch, pose, buffers, Rac1GoldWeaponDrawing.isGold(stack, display));
                return;
            }
            Player player = display.firstPerson() ? Minecraft.getInstance().player
                    : Rac1BlasterClient.current() instanceof Player model ? model : null;
            boolean third = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
            boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            boolean main = player != null && left == (player.getMainArm() == HumanoidArm.LEFT);
            float partial = player == null ? 0 : Rac1BlasterClient.renderPartial(player);
            var sample = held(art, main ? player : null, stack, partial);
            if (display.firstPerson()) {
                pose.mulPose(firstPerson(art, RenderSystem.getProjectionMatrix(), left));
            } else if (third && player != null) {
                var look = RangedPlayerPose.look(player, partial);
                boolean aiming = main && SuckCannonClient.action(player, partial) != null;
                pose.mulPose(SuckCannonPose.palm(pose.last().pose(),
                        aiming ? look.bodyYaw() + look.headYaw() : look.bodyYaw(), aiming ? look.pitch() : 12));
                if (main) SuckCannonClient.captureMouth(player, pose.last().pose(), sample);
            } else if (third) {
                pose.mulPose(SuckCannonPose.basis(180, 12));
                pose.scale(SuckCannonPose.PALM_SCALE, SuckCannonPose.PALM_SCALE, SuckCannonPose.PALM_SCALE);
            } else {
                Rac1ImportedItemDrawing.fitGui(pose, sample.vertices());
            }
            var weapon = art.held();
            var textures = HELD.get(weapon, epoch, weapon.textures()).toArray(ResourceLocation[]::new);
            Rac1MeshRenderer.render(pose, buffers, weapon.mesh(), sample.vertices(), sample.normals(), textures, light, false);
            Rac1GoldWeaponDrawing.overlay(Rac1GoldWeaponDrawing.isGold(stack, display), Rac1GoldWeapon.SUCK_CANNON,
                    weapon, sample.skin(), pose, buffers, light);
        } finally {
            pose.popPose();
        }
    }

    private static void drawGui(SuckCannonMedia art, long epoch, PoseStack pose, MultiBufferSource buffers,
                                boolean gold) {
        var weapon = art.held();
        var sample = idle(art);
        var textures = HELD.get(weapon, epoch, weapon.textures()).toArray(ResourceLocation[]::new);
        Rac1ImportedItemDrawing.drawGui(pose, buffers, weapon.mesh(), sample.vertices(), sample.normals(), textures);
        Rac1GoldWeaponDrawing.overlay(gold, Rac1GoldWeapon.SUCK_CANNON,
                weapon, sample.skin(), pose, buffers, Rac1MeshRenderer.FULL_LIGHT);
    }
}
