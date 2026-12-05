package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.RangedPlayerPose;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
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
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Held launcher/pose and independent class-204 ammo item. Vanilla handles world-item motion. */
final class DevastatorItemRenderer extends BlockEntityWithoutLevelRenderer {
    private final boolean ammo;
    private final Rac1ItemTextureLease<ResourceLocation> textures;
    private Rac1AnimatedAsset sampledLauncher;
    private DevastatorPose.Sample idle;
    private final Matrix4f[] cameraFit = new Matrix4f[2];
    private float focalX, focalY;

    DevastatorItemRenderer(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
        this.textures = Rac1ImportedItemDrawing.textures(ammo ? "devastator_ammo_pickup" : "devastator_launcher");
    }

    void clear() {
        textures.clear();
        sampledLauncher = null;
        idle = null;
        java.util.Arrays.fill(cameraFit, null);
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
                launcher(source, context, pose, buffers, packedLight, Rac1GoldWeaponDrawing.isGold(stack, context));
            }
        } finally {
            pose.popPose();
        }
    }

    private void launcher(DevastatorMedia source, ItemDisplayContext context, PoseStack pose,
                          MultiBufferSource buffers, int light, boolean gold) {
        var launcher = source.models().launcher();
        var locations = textures.get(launcher, Rac1ImportedItemDrawing.epoch(), launcher.textures())
                .toArray(ResourceLocation[]::new);
        var mc = Minecraft.getInstance();
        boolean third = context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        boolean left = context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        Player player = context.firstPerson() ? mc.player
                : third && Rac1BlasterClient.current() instanceof Player other ? other : null;
        var main = player != null && (player.getMainArm() == HumanoidArm.LEFT) == left ? player : null;
        DevastatorPose.Sample drawn;
        if (context.firstPerson()) {
            drawn = firstPerson(source, RenderSystem.getProjectionMatrix(), main, left, pose);
        } else if (third) {
            drawn = thirdPerson(source, player, main, left, pose);
        } else {
            drawn = idle(source);
            if (context == ItemDisplayContext.GUI || context == ItemDisplayContext.FIXED)
                Rac1ImportedItemDrawing.fitGui(pose, drawn.vertices());
        }
        Rac1MeshRenderer.render(pose, buffers, launcher.mesh(), drawn.vertices(), drawn.normals(),
                locations, light, false);
        Rac1GoldWeaponDrawing.overlay(gold, Rac1GoldWeapon.DEVASTATOR, launcher, drawn.skin(), pose, buffers, light);
    }

    private DevastatorPose.Sample thirdPerson(DevastatorMedia source, Player player, Player main,
                                              boolean left, PoseStack pose) {
        if (player == null) {
            pose.mulPose(Axis.XP.rotationDegrees(180));
            pose.mulPose(Axis.ZP.rotationDegrees(left ? 90 : -90));
            pose.scale(DevastatorPose.PALM_SCALE, DevastatorPose.PALM_SCALE, DevastatorPose.PALM_SCALE);
            return idle(source);
        }
        var look = RangedPlayerPose.look(player, Rac1BlasterClient.renderPartial(player));
        pose.mulPose(DevastatorPose.thirdPerson(pose.last().pose(), look.bodyYaw() + look.headYaw(), look.pitch()));
        var drawn = articulate(source, main, pose);
        if (main != null) DevastatorClient.captureSocket(main, pose.last().pose(), drawn);
        return drawn;
    }

    DevastatorPose.Sample firstPerson(DevastatorMedia source, Matrix4fc projection, Player player,
                                     boolean left, PoseStack pose) {
        var neutral = idle(source);
        if (focalX != projection.m00() || focalY != projection.m11()) {
            focalX = projection.m00();
            focalY = projection.m11();
            java.util.Arrays.fill(cameraFit, null);
        }
        int side = left ? 0 : 1;
        if (cameraFit[side] == null) cameraFit[side] = DevastatorPose.firstPerson(projection, left, neutral);
        pose.mulPose(cameraFit[side]);
        return articulate(source, player, pose);
    }

    private DevastatorPose.Sample articulate(DevastatorMedia source, Player player, PoseStack pose) {
        var neutral = idle(source);
        var held = player == null ? null : DevastatorClient.held(player);
        if (held != null) {
            var mc = Minecraft.getInstance();
            double now = mc.level.getGameTime() + (double) mc.getTimer().getGameTimeDeltaPartialTick(false);
            var hero = RacMcClient.assets().content().orElse(null);
            if (hero != null) {
                pose.mulPose(DevastatorPose.recoil(hero.animatedAsset(), hero.handJoint(),
                        held.launchAge(now), held.running()));
            }
            return DevastatorPose.takeOut(sampledLauncher, neutral, held.equipAge(now),
                    held.readyPoseAge(now), source.timing().hz());
        }
        return neutral;
    }

    private DevastatorPose.Sample idle(DevastatorMedia source) {
        var launcher = source.models().launcher();
        if (sampledLauncher != launcher) {
            sampledLauncher = launcher;
            idle = DevastatorPose.sample(launcher, -1, source.timing().hz());
            java.util.Arrays.fill(cameraFit, null);
        }
        return idle;
    }
}
