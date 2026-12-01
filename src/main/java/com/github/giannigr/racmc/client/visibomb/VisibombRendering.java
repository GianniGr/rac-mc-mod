package com.github.giannigr.racmc.client.visibomb;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.visibomb.VisibombMedia;
import com.github.giannigr.racmc.client.Rac1BlasterArmPose;
import com.github.giannigr.racmc.client.Rac1BlasterClient;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.item.weapon.RangedPlayerPose;
import com.github.giannigr.racmc.item.weapon.visibomb.VisibombGunItem;
import com.github.giannigr.racmc.item.weapon.visibomb.VisibombNetwork;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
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
import org.joml.Matrix4fc;
import org.joml.Vector3f;

public final class VisibombRendering extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> GUN = Rac1ImportedItemDrawing.textures("visibomb_gun");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO = Rac1ImportedItemDrawing.textures("visibomb_ammo");
    private static final Rac1ItemTextureLease<ResourceLocation> ICON = new Rac1ItemTextureLease<>(
            (index, texture) -> Rac1ClientTextures.registerClamped("visibomb_active_emblem", texture), Rac1ClientTextures::release);
    private static VisibombMedia reference;
    private static VisibombHeldPose.Sample idle;
    private final boolean ammo;

    private VisibombRendering(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    public static void registerItems(RegisterClientExtensionsEvent event) {
        VisibombNetwork.installClient(VisibombClient::accept, VisibombClient::attempt);
        register(event, "visibomb_gun", false);
        register(event, "visibomb_ammo", true);
    }

    private static void register(RegisterClientExtensionsEvent event, String key, boolean ammo) {
        var id = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
        BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> event.registerItem(new IClientItemExtensions() {
            private VisibombRendering renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new VisibombRendering(ammo);
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                               ItemStack stack, float partial, float equip, float swing) {
                return !ammo;
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                if (ammo || hand != InteractionHand.MAIN_HAND || !(entity instanceof Player player)) return null;
                var other = player.getOffhandItem();
                if (other.isEmpty() || BuiltInRegistries.ITEM.getKey(other.getItem())
                        .equals(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "visibomb_ammo"))) {
                    return HumanoidModel.ArmPose.CROSSBOW_HOLD;
                }
                return VisibombClient.launchAge(player.getUUID(), 0) < .35F ? Rac1BlasterArmPose.aim() : null;
            }
        }, item));
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = VisibombResources.get();
        if (media == null) return;
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            long epoch = Rac1ImportedItemDrawing.epoch();
            if (ammo) {
                var art = media.ammo();
                var textures = AMMO.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
                Rac1ImportedItemDrawing.fitGui(poses, art.mesh().positions());
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), textures, light, false);
            } else if (display == ItemDisplayContext.GUI) {
                drawIcon(media, poses, buffers, epoch);
            } else {
                var sample = apply(media, display, poses);
                if (sample == null) return;
                var art = media.weapon();
                var textures = GUN.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), sample.vertices(), sample.normals(),
                        textures, light, buffers instanceof MultiBufferSource.BufferSource);
            }
        } finally {
            poses.popPose();
        }
    }

    private static VisibombHeldPose.Sample apply(VisibombMedia media, ItemDisplayContext display, PoseStack poses) {
        if (display.firstPerson()) {
            var mc = Minecraft.getInstance();
            var owner = mc.player;
            boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
            float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
            return firstPerson(media, RenderSystem.getProjectionMatrix(), left, owner, partial, poses);
        }
        boolean third = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        if (!third) return idle(media);
        boolean left = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        if (Rac1BlasterClient.current() instanceof Player owner) {
            float partial = Rac1BlasterClient.renderPartial(owner);
            var look = RangedPlayerPose.look(owner, partial);
            boolean main = (owner.getMainArm() == HumanoidArm.LEFT) == left && owner.getMainHandItem().getItem() instanceof VisibombGunItem;
            boolean aim = main && VisibombClient.launchAge(owner.getUUID(), partial) < .6F;
            var sample = main ? animated(media, owner, partial) : idle(media);
            palm(poses, look.bodyYaw() + (aim ? look.headYaw() : 0), aim ? look.pitch() : 13);
            if (main) VisibombLaunchJoin.capture(owner, poses.last().pose(), sample.mouth());
            return sample;
        }
        palm(poses, 180, 13);
        return idle(media);
    }

    private static void palm(PoseStack poses, float yaw, float pitch) {
        // The socket already includes the current classic or slim wrist and all native movement.
        poses.mulPose(VisibombHeldPose.palmRotation(poses.last().pose(), yaw, pitch));
        poses.scale(VisibombHeldPose.PALM_SCALE, VisibombHeldPose.PALM_SCALE, VisibombHeldPose.PALM_SCALE);
        var grip = VisibombHeldPose.grip();
        poses.translate(-grip.x, -grip.y, -grip.z);
    }

    static VisibombHeldPose.Sample firstPerson(VisibombMedia media, Matrix4fc projection, boolean left,
                                                Player owner, float partial, PoseStack poses) {
        var fit = VisibombHeldPose.firstPerson(projection, left, idle(media));
        if (fit == null) return null;
        poses.mulPose(fit);
        return owner != null && (owner.getMainArm() == HumanoidArm.LEFT) == left
                && owner.getMainHandItem().getItem() instanceof VisibombGunItem ? animated(media, owner, partial) : idle(media);
    }

    private static VisibombHeldPose.Sample idle(VisibombMedia media) {
        if (reference != media) {
            reference = media;
            idle = VisibombHeldPose.sample(media.weapon(), 1, 0);
        }
        return idle;
    }

    private static VisibombHeldPose.Sample animated(VisibombMedia media, Player owner, float partial) {
        var weapon = media.weapon();
        float firing = VisibombClient.launchAge(owner.getUUID(), partial);
        if (firing < VisibombHeldPose.duration(weapon, 3)) return VisibombHeldPose.sample(weapon, 3, firing);
        float drawing = owner == Minecraft.getInstance().player ? VisibombClient.drawAge(partial) : Float.POSITIVE_INFINITY;
        return drawing < VisibombHeldPose.duration(weapon, 0) ? VisibombHeldPose.sample(weapon, 0, drawing) : idle(media);
    }

    private static void drawIcon(VisibombMedia media, PoseStack poses, MultiBufferSource buffers, long epoch) {
        var texture = ICON.get(media, epoch, new Rac1Texture[]{media.icons().get(VisibombMedia.ACTIVE_FRAME)}).getFirst();
        var out = buffers.getBuffer(RenderType.text(texture));
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i < 2 ? 1 : 0;
            out.addVertex(poses.last(), u - .5F, .5F - v, 0).setColor(-1).setUv(u, v)
                    .setLight(Rac1MeshRenderer.FULL_LIGHT);
        }
    }
}
