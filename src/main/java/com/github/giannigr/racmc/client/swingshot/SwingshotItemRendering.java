package com.github.giannigr.racmc.client.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.client.Rac1BlasterClient;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class SwingshotItemRendering extends BlockEntityWithoutLevelRenderer {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "swingshot");
    static final Rac1ItemTextureLease<ResourceLocation> HOOK = Rac1ImportedItemDrawing.textures("swingshot_hook");
    private static final Rac1ItemTextureLease<ResourceLocation> ITEM = Rac1ImportedItemDrawing.textures("swingshot_item");

    private SwingshotItemRendering() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    static void baked(ModelEvent.ModifyBakingResult event) {
        event.getModels().computeIfPresent(ModelResourceLocation.inventory(ID), (id, model) -> new Model(model));
    }

    static void register(RegisterClientExtensionsEvent event, Item item) {
        event.registerItem(new IClientItemExtensions() {
            private SwingshotItemRendering renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new SwingshotItemRendering();
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                               ItemStack stack, float partial, float equip, float swing) {
                return hasItemMedia();
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                if (entity instanceof Player player) {
                    var frame = SwingshotPresentation.latest(player);
                    if (frame != null && frame.hand() == hand
                            && frame.phase() != SwingshotPresentationFrame.Phase.RETRACT
                            && hasItemMedia()) return HumanoidModel.ArmPose.BLOCK;
                }
                return null;
            }
        }, item);
    }

    private static boolean hasItemMedia() {
        var media = SwingshotMediaSlot.get();
        return media != null && media.item() != null;
    }

    /** Keep the ordinary fallback baked model available for every context until art is admitted. */
    private static final class Model extends BakedModelWrapper<BakedModel> {
        Model(BakedModel original) { super(original); }

        @Override public boolean isCustomRenderer() { return hasItemMedia(); }

        @Override public BakedModel applyTransform(ItemDisplayContext display, PoseStack pose, boolean left) {
            if (!hasItemMedia()) return originalModel.applyTransform(display, pose, left);
            return this;
        }
    }

    static void clear() {
        ITEM.clear();
        HOOK.clear();
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = SwingshotMediaSlot.get();
        if (media == null || media.item() == null) return;
        boolean held = display.firstPerson() || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        Player player = display.firstPerson() ? Minecraft.getInstance().player
                : held && Rac1BlasterClient.current() instanceof Player p ? p : null;
        boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        var frame = player == null ? null : SwingshotPresentation.latest(player);
        if (frame != null && (arm(player, frame.hand()) == HumanoidArm.LEFT) != left) frame = null;
        float partial = player == null ? 0 : display.firstPerson()
                ? Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true)
                : Rac1BlasterClient.renderPartial(player);
        var arm = left ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        var hand = player != null && player.getMainArm() != arm ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        float age = frame == null ? SwingshotPresentation.heldAge(player, hand, stack, partial)
                : SwingshotPresentation.deployAge(frame, partial);
        var sample = SwingshotPose.item(media.item(), frame != null, age);
        pose.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(pose);
            if (display.firstPerson()) firstPersonTransform(pose, left);
            else if (held && player != null) {
                Vec3 direction = frame == null || frame.phase() == SwingshotPresentationFrame.Phase.RETRACT
                        ? player.getViewVector(partial)
                        : frame.anchor().subtract(frame.origin()).normalize();
                var palm = new Quaternionf().setFromUnnormalized(pose.last().pose()).normalize().invert();
                pose.mulPose(palm.mul(forward(direction)));
            } else if (!held) {
                pose.mulPose(Axis.XP.rotationDegrees(20));
                pose.mulPose(Axis.YP.rotationDegrees(35));
                Rac1ImportedItemDrawing.fitGui(pose, sample.points());
                if (display == ItemDisplayContext.GROUND) pose.scale(.55f, .55f, .55f);
            }
            int packedLight = display == ItemDisplayContext.GUI ? Rac1MeshRenderer.FULL_LIGHT : light;
            draw(media.item(), sample, ITEM, pose, buffers, packedLight, false);
            if (frame != null) {
                if (!display.firstPerson()) {
                    var joint = pose.last().pose().transformPosition(new Vector3f(sample.joint()));
                    SwingshotPresentation.capture(player, frame, joint);
                }
            } else if (media.hook() != null) {
                var joint = sample.joint();
                pose.translate(joint.x, joint.y, joint.z);
                draw(media.hook(), SwingshotPose.hook(media.hook(), false, false, age),
                        HOOK, pose, buffers, packedLight, false);
            }
        } finally {
            pose.popPose();
        }
    }

    static HumanoidArm arm(Player player, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
    }

    static void firstPersonTransform(PoseStack pose, boolean left) {
        int sign = left ? -1 : 1;
        pose.translate(.32 * sign, -.30, -.76);
        pose.mulPose(Axis.YP.rotationDegrees(180 + 13 * sign));
        pose.mulPose(Axis.XP.rotationDegrees(-11));
    }

    static Quaternionf forward(Vec3 direction) {
        if (direction.lengthSqr() < 1e-8) return new Quaternionf();
        var up = Math.abs(direction.y) > .999 ? new Vector3f(0, 0, 1) : new Vector3f(0, 1, 0);
        return new Quaternionf().lookAlong(new Vector3f((float) direction.x, (float) direction.y,
                (float) direction.z), up).conjugate().rotateY((float) Math.PI);
    }

    static void draw(Rac1AnimatedAsset art, SwingshotPose.Sample sample, Rac1ItemTextureLease<ResourceLocation> slot,
                     PoseStack pose, MultiBufferSource buffers, int light, boolean flush) {
        var textures = slot.get(art, Rac1ImportedItemDrawing.epoch(), art.textures()).toArray(ResourceLocation[]::new);
        Rac1MeshRenderer.render(pose, buffers, art.mesh(), sample.points(), sample.normals(), textures, light, flush);
    }
}
