package com.github.giannigr.racmc.client.devastator;

import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.client.Rac1BlasterClient;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Held launcher/pose and independent class-204 ammo item. Vanilla handles world-item motion. */
final class DevastatorItemRenderer extends BlockEntityWithoutLevelRenderer {
    private final boolean ammo;
    private final Rac1ItemTextureLease<ResourceLocation> textures;
    private Rac1AnimatedAsset sampledLauncher;
    private DevastatorPose.Sample idle;

    DevastatorItemRenderer(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
        this.textures = Rac1ImportedItemDrawing.textures(ammo ? "devastator_ammo_pickup" : "devastator_launcher");
    }

    void clear() {
        textures.clear();
        sampledLauncher = null;
        idle = null;
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        var source = DevastatorClient.media();
        if (source == null || source.models() == null) return;
        pose.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(pose);
            int packedLight = context == ItemDisplayContext.GUI ? Rac1MeshRenderer.FULL_LIGHT : light;
            if (ammo) {
                var pickup = source.models().pickup();
                var locations = textures.get(pickup, Rac1ImportedItemDrawing.epoch(), pickup.textures())
                        .toArray(ResourceLocation[]::new);
                if (context == ItemDisplayContext.GUI || context == ItemDisplayContext.FIXED)
                    Rac1ImportedItemDrawing.fitGui(pose, pickup.mesh().positions());
                Rac1MeshRenderer.render(pose, buffers, pickup.mesh(), locations, packedLight, false);
            } else {
                launcher(source, context, pose, buffers, packedLight);
            }
        } finally {
            pose.popPose();
        }
    }

    private void launcher(DevastatorMedia source, ItemDisplayContext context, PoseStack pose,
                          MultiBufferSource buffers, int light) {
        var launcher = source.models().launcher();
        if (sampledLauncher != launcher) {
            sampledLauncher = launcher;
            idle = DevastatorPose.sample(launcher, -1, source.timing().hz());
        }
        var locations = textures.get(launcher, Rac1ImportedItemDrawing.epoch(), launcher.textures())
                .toArray(ResourceLocation[]::new);
        var mc = Minecraft.getInstance();
        boolean third = context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        boolean left = context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        Player player = context.firstPerson() ? mc.player
                : third && Rac1BlasterClient.current() instanceof Player other ? other : null;
        var held = player != null && (player.getMainArm() == HumanoidArm.LEFT) == left
                ? DevastatorClient.held(player) : null;
        double now = mc.level == null ? 0
                : mc.level.getGameTime() + (double) mc.getTimer().getGameTimeDeltaPartialTick(false);
        var drawn = held == null ? idle : DevastatorPose.takeOut(launcher, idle, held.equipAge(now),
                held.readyPoseAge(now), source.timing().hz());
        if (context.firstPerson()) {
            pose.mulPose(DevastatorPose.firstPerson(RenderSystem.getProjectionMatrix(), left, idle.muzzle()));
        } else if (third) {
            // Native player arm socket, same handed basis as the other imported forward-Z weapon.
            pose.mulPose(Axis.XP.rotationDegrees(180));
            pose.mulPose(Axis.ZP.rotationDegrees(left ? 90 : -90));
            pose.scale(.70f, .70f, .70f);
        } else if (context == ItemDisplayContext.GUI || context == ItemDisplayContext.FIXED) {
            Rac1ImportedItemDrawing.fitGui(pose, drawn.vertices());
        }
        if (held != null) {
            var hero = RacMcClient.assets().content().orElse(null);
            if (hero != null) {
                pose.mulPose(DevastatorPose.recoil(hero.animatedAsset(), hero.handJoint(),
                        held.launchAge(now), held.running()));
            }
        }
        Rac1MeshRenderer.render(pose, buffers, launcher.mesh(), drawn.vertices(), drawn.normals(),
                locations, light, false);
    }
}
