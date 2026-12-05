package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** Separate client-only registration, consuming P56's normal item and entity registrars. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class DevastatorRegistration {
    private static DevastatorItemRenderer launcher, pickup;
    private DevastatorRegistration() {}

    static DevastatorItemRenderer launcher() {
        if (launcher == null) launcher = new DevastatorItemRenderer(false);
        return launcher;
    }

    @SubscribeEvent public static void entities(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RacMcEntities.DEVASTATOR_MISSILE.get(), DevastatorMissileRenderer::new);
    }

    @SubscribeEvent public static void items(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return launcher();
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player,
                    HumanoidArm arm, ItemStack stack, float partial, float equip, float swing) {
                // This weapon's authored sequence and view fit replace the vanilla use/equip dip.
                // Native camera motion remains in the parent matrix.
                return true;
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand,
                                                              ItemStack stack) {
                return hand == InteractionHand.MAIN_HAND && entity.getOffhandItem().isEmpty()
                        ? HumanoidModel.ArmPose.CROSSBOW_HOLD : null;
            }
        }, RacMcItems.DEVASTATOR.get());
        event.registerItem(new IClientItemExtensions() {
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (pickup == null) pickup = new DevastatorItemRenderer(true);
                return pickup;
            }
        }, RacMcItems.DEVASTATOR_AMMO.get());
    }

    static void clearTextures() {
        if (launcher != null) launcher.clear();
        if (pickup != null) pickup.clear();
        DevastatorMissileRenderer.clearTextures();
    }
}
