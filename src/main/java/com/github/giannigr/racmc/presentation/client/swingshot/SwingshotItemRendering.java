package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.SwingshotMedia;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.EnumMap;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class SwingshotItemRendering extends BlockEntityWithoutLevelRenderer {
    static final Rac1ItemTextureLease<ResourceLocation> HOOK = Rac1ImportedItemDrawing.textures("swingshot_hook");
    private static final Rac1ItemTextureLease<ResourceLocation> ITEM = Rac1ImportedItemDrawing.textures("swingshot_item");
    private static final ModelResourceLocation FALLBACK = ModelResourceLocation.inventory(
            ResourceLocation.withDefaultNamespace("tripwire_hook"));
    private static final EnumMap<Role, SwingshotItemPreview> PREVIEWS = new EnumMap<>(Role.class);
    private static SwingshotMedia previewGeneration;

    enum Role {
        GADGET("swingshot"), PULL("swingshot_pull_target"), SWING("swingshot_swing_target");

        final ModelResourceLocation inventory;

        Role(String key) {
            inventory = ModelResourceLocation.inventory(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key));
        }

        boolean available(SwingshotMedia media) {
            return media != null && switch (this) {
                case GADGET -> media.item() != null;
                case PULL -> media.pullTarget() != null;
                case SWING -> media.swingTarget() != null;
            };
        }

        Rac1ItemTextureLease<ResourceLocation> textures() {
            return switch (this) {
                case GADGET -> ITEM;
                case PULL -> SwingshotTargetRendering.PULL;
                case SWING -> SwingshotTargetRendering.SWING;
            };
        }
    }

    private final Role role;

    private SwingshotItemRendering(Role role) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.role = role;
    }

    static void baked(ModelEvent.ModifyBakingResult event) {
        for (var role : new Role[] {Role.PULL, Role.SWING}) {
            event.getModels().computeIfPresent(role.inventory,
                    (id, model) -> previewModel(model, () -> role.available(SwingshotMediaSlot.get())));
        }
    }

    static void register(RegisterClientExtensionsEvent event, Item item) {
        register(event, item, Role.GADGET);
    }

    static void registerTargetItems(RegisterClientExtensionsEvent event, Item pull, Item swing) {
        register(event, pull, Role.PULL);
        register(event, swing, Role.SWING);
    }

    private static void register(RegisterClientExtensionsEvent event, Item item, Role role) {
        event.registerItem(new IClientItemExtensions() {
            private SwingshotItemRendering renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new SwingshotItemRendering(role);
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                               ItemStack stack, float partial, float equip, float swing) {
                return role == Role.GADGET && role.available(SwingshotMediaSlot.get());
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                if (role == Role.GADGET && entity instanceof Player player) {
                    var frame = SwingshotPresentation.latest(player);
                    if (frame != null && frame.hand() == hand
                            && frame.phase() != SwingshotPresentationFrame.Phase.RETRACT
                            && role.available(SwingshotMediaSlot.get())) return HumanoidModel.ArmPose.BLOCK;
                }
                return null;
            }
        }, item);
    }

    static BakedModel previewModel(BakedModel fallback, BooleanSupplier available) {
        return new TargetPreviewModel(fallback, available);
    }

    /** Keep the native BlockItem model in all other contexts and when this target role is unavailable. */
    private static final class TargetPreviewModel extends BakedModelWrapper<BakedModel> {
        private final BooleanSupplier available;
        private final BakedModel imported;

        TargetPreviewModel(BakedModel fallback, BooleanSupplier available) {
            super(fallback);
            this.available = available;
            imported = new BakedModelWrapper<>(fallback) {
                @Override public boolean isCustomRenderer() { return true; }
            };
        }

        @Override public BakedModel applyTransform(ItemDisplayContext display, PoseStack pose, boolean left) {
            return display == ItemDisplayContext.GUI && available.getAsBoolean() ? imported
                    : originalModel.applyTransform(display, pose, left);
        }

        BakedModel fallback() { return originalModel; }
    }

    static void clear() {
        ITEM.clear();
        HOOK.clear();
        PREVIEWS.clear();
        previewGeneration = null;
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = SwingshotMediaSlot.get();
        boolean available = role.available(media);
        if (available && (role != Role.GADGET || !held(display))) {
            drawPreview(media, display, pose, buffers, light);
            return;
        }
        pose.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(pose);
            if (!available) {
                fallback(stack, display, pose, buffers, light, overlay);
            } else {
                drawHeld(media, stack, display, pose, buffers, light, overlay);
            }
        } finally {
            pose.popPose();
        }
    }

    private static boolean held(ItemDisplayContext display) {
        return display.firstPerson() || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
    }

    private static boolean left(ItemDisplayContext display) {
        return display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
    }

    private void fallback(ItemStack stack, ItemDisplayContext display, PoseStack pose, MultiBufferSource buffers,
                          int light, int overlay) {
        var renderer = Minecraft.getInstance().getItemRenderer();
        var shaper = renderer.getItemModelShaper();
        var model = role == Role.GADGET ? shaper.getModelManager().getModel(FALLBACK) : shaper.getItemModel(stack);
        if (model instanceof TargetPreviewModel preview) model = preview.fallback();
        if (!model.isCustomRenderer()) renderer.render(stack, display, left(display), pose, buffers, light, overlay, model);
    }

    private void drawPreview(SwingshotMedia media, ItemDisplayContext display, PoseStack pose,
                             MultiBufferSource buffers, int light) {
        if (previewGeneration != media) {
            PREVIEWS.clear();
            previewGeneration = media;
        }
        var art = PREVIEWS.computeIfAbsent(role, key -> SwingshotItemPreview.read(media, key));
        art.draw(display, pose, buffers, light, piece -> (piece == art.hook() ? HOOK : role.textures())
                .get(piece.asset(), Rac1ImportedItemDrawing.epoch(), piece.textures()).toArray(ResourceLocation[]::new));
    }

    private static void drawHeld(SwingshotMedia media, ItemStack stack, ItemDisplayContext display, PoseStack pose,
                                 MultiBufferSource buffers, int light, int overlay) {
        Player player = display.firstPerson() ? Minecraft.getInstance().player
                : Rac1BlasterClient.current() instanceof Player p ? p : null;
        boolean left = left(display);
        boolean slim = SwingshotWrist.slim(player);
        var frame = player == null ? null : SwingshotPresentation.latest(player);
        if (frame != null && (arm(player, frame.hand()) == HumanoidArm.LEFT) != left) frame = null;
        float partial = player == null ? 0 : display.firstPerson()
                ? Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true)
                : Rac1BlasterClient.renderPartial(player);
        var arm = left ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        var hand = player != null && player.getMainArm() != arm ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        float age = frame == null ? SwingshotPresentation.heldAge(player, hand, stack, partial)
                : SwingshotPresentation.deployAge(frame, partial);
        var sample = SwingshotWrist.worn(SwingshotPose.item(media.item(), frame != null, age), slim);
        if (display.firstPerson()) {
            if (player instanceof LocalPlayer local && !player.isInvisible()) {
                pose.pushPose();
                try {
                    pose.mulPose(SwingshotWrist.firstPersonArm(left, slim));
                    drawArm(local, left, pose, buffers, light, overlay);
                } finally {
                    pose.popPose();
                }
            }
            pose.mulPose(SwingshotWrist.inFirstPerson(left, slim));
        } else {
            pose.mulPose(SwingshotWrist.inThirdPerson(left, slim,
                    slim ? Rac1BlasterClient.renderArm(player, left) : null));
        }
        draw(media.item(), sample, ITEM, pose, buffers, light, false);
        if (frame != null && !display.firstPerson()) {
            var joint = pose.last().pose().transformPosition(new Vector3f(sample.joint()));
            SwingshotPresentation.capture(player, frame, joint);
        } else if (frame == null && media.hook() != null) {
            var joint = sample.joint();
            pose.translate(joint.x, joint.y, joint.z);
            draw(media.hook(), SwingshotPose.hook(media.hook(), false, false, age), HOOK, pose, buffers, light, false);
        }
    }

    private static void drawArm(LocalPlayer player, boolean left, PoseStack pose, MultiBufferSource buffers,
                                int light, int overlay) {
        var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer avatar)) return;
        var model = avatar.getModel();
        var skin = player.getSkin().texture();
        drawArmPart(left ? model.leftArm : model.rightArm, pose, buffers, RenderType.entitySolid(skin), light, overlay);
        var sleeve = left ? PlayerModelPart.LEFT_SLEEVE : PlayerModelPart.RIGHT_SLEEVE;
        if (player.isModelPartShown(sleeve)) {
            drawArmPart(left ? model.leftSleeve : model.rightSleeve, pose, buffers,
                    RenderType.entityTranslucent(skin), light, overlay);
        }
    }

    private static void drawArmPart(ModelPart part, PoseStack pose, MultiBufferSource buffers, RenderType type,
                                    int light, int overlay) {
        // Draw the real vanilla cuboids/skin in the same arm frame without
        // mutating the shared PlayerRenderer's model pose.
        var previous = new PoseStack();
        part.translateAndRotate(previous);
        boolean visible = part.visible;
        pose.pushPose();
        try {
            part.visible = true;
            pose.mulPose(new Matrix4f(previous.last().pose()).invert());
            part.render(pose, buffers.getBuffer(type), light, overlay);
        } finally {
            part.visible = visible;
            pose.popPose();
        }
    }

    static HumanoidArm arm(Player player, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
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
