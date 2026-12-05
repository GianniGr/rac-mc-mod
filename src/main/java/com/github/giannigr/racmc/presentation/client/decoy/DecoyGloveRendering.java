package com.github.giannigr.racmc.presentation.client.decoy;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.decoy.DecoyGloveArt;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.presentation.client.bomb.GloveSkinCuff;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGlovePose;
import com.github.giannigr.racmc.gameplay.weapons.decoy.DecoyGloveItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class DecoyGloveRendering extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> GLOVE = Rac1ImportedItemDrawing.textures("decoy_glove");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO = Rac1ImportedItemDrawing.textures("decoy_glove_ammo");

    private static DecoyGloveArt.Media sampled;
    private static DecoyGloveView.Sample glove;
    private static AbstractClientPlayer firstDrawn;
    private static LivingEntity rendered;
    private static Matrix4f entityFrame;
    private final boolean ammo;

    public static GloveSkinCuff.Profile skinCuff(AbstractClientPlayer player, boolean left, boolean slim,
                                                float partial) {
        if (rendered != player || Rac1BlasterClient.current() != player || DecoyMedia.get() == null) return null;
        var cast = cast(player, (player.getMainArm() == HumanoidArm.LEFT) == left, partial);
        return cuffProfile(slim, cast);
    }

    static GloveSkinCuff.Profile cuffProfile(boolean slim, DecoyGloveView.Cast cast) {
        // Arm pixels: the cuff rotates around the unchanged payload seat (Y/Z 9.68/-2.32).
        float ratio = DecoyGloveView.palmScale(slim) / (slim ? .79f : .85f);
        float angle = palmPitch(cast);
        float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
        return new GloveSkinCuff.Profile(9.68f + ratio * (-3.36f * cos + 2.62f * sin), -.40f,
                -2.32f + ratio * (2.62f * cos + 3.36f * sin), slim ? .58f : .49f, .42f);
    }

    static float palmPitch(DecoyGloveView.Cast cast) {
        return -.35f * cast.draw() + .30f * cast.follow();
    }

    private DecoyGloveRendering(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    public static void register(RegisterClientExtensionsEvent event, Item glove, Item ammo) {
        registerItem(event, glove, false);
        registerItem(event, ammo, true);
    }

    private static void registerItem(RegisterClientExtensionsEvent event, Item item, boolean ammo) {
        event.registerItem(new IClientItemExtensions() {
            private DecoyGloveRendering renderer;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new DecoyGloveRendering(ammo);
                return renderer;
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return !ammo && hand == InteractionHand.MAIN_HAND && casting(entity)
                        && entity.getTicksUsingItem() <= BombGlovePose.WINDUP_TICKS + 4
                        ? HumanoidModel.ArmPose.BLOCK : null;
            }
        }, item);
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = DecoyMedia.get();
        if (media == null) return;
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (ammo) {
                var art = media.ammo();
                var textures = AMMO.get(media, Rac1ImportedItemDrawing.epoch(), art.textures())
                        .toArray(ResourceLocation[]::new);
                if (display != ItemDisplayContext.GUI) poses.scale(.58f, .58f, .58f);
                Rac1ImportedItemDrawing.fitGui(poses, art.mesh().positions());
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), textures,
                        display == ItemDisplayContext.GUI ? Rac1MeshRenderer.FULL_LIGHT : light, false);
            } else if (display == ItemDisplayContext.GUI) {
                var sample = neutral(media);
                Rac1ImportedItemDrawing.fitGui(poses, sample.vertices());
                drawGlove(media, sample, poses, buffers, Rac1MeshRenderer.FULL_LIGHT);
            } else {
                var sample = neutral(media);
                boolean left = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                        || display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
                var player = rendered instanceof AbstractClientPlayer p && Rac1BlasterClient.current() == p ? p : null;
                boolean third = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                        || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
                if (third && player != null) {
                    thirdPerson(media, sample, stack, player, left, poses, buffers, light);
                } else {
                    Rac1ImportedItemDrawing.fitGui(poses, sample.vertices());
                    poses.mulPose(DecoyGloveView.upright(155, 8));
                    drawGlove(media, sample, poses, buffers, light);
                }
            }
        } finally {
            poses.popPose();
        }
    }

    private static void thirdPerson(DecoyGloveArt.Media media, DecoyGloveView.Sample sample, ItemStack stack,
                                    AbstractClientPlayer player, boolean left, PoseStack poses,
                                    MultiBufferSource buffers, int light) {
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        boolean dominant = (player.getMainArm() == HumanoidArm.LEFT) == left;
        float partial = Rac1BlasterClient.renderPartial(player);
        var cast = cast(player, dominant, partial);
        var palm = DecoyGloveView.palm(sample, left, slim);
        palm.translate(sample.seat()).rotateX(palmPitch(cast)).translate(
                -sample.seat().x, -sample.seat().y, -sample.seat().z);
        var nativeSeat = new Matrix4f(poses.last().pose()).mul(palm).transformPosition(new Vector3f(sample.seat()));
        poses.pushPose();
        try {
            poses.mulPose(palm);
            drawGlove(media, sample, poses, buffers, light);
        } finally {
            poses.popPose();
        }
        if (!dominant || !loadedHand((DecoyGloveItem) stack.getItem(), player, partial) || entityFrame == null) return;
        var local = new Matrix4f(entityFrame).invert().transformPosition(nativeSeat);
        Vec3 idle = new Vec3(local.x, local.y, local.z);
        var at = idle.lerp(releasePoint(player, partial).subtract(player.getPosition(partial)), cast.release());
        poses.pushPose();
        try {
            poses.mulPose(new Matrix4f(poses.last().pose()).invert().mul(entityFrame));
            poses.translate(at.x, at.y, at.z);
            poses.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-Mth.rotLerp(partial, player.yRotO, player.getYRot())));
            boolean gold = Rac1GoldWeaponClient.isGold(player, InteractionHand.MAIN_HAND, stack);
            DecoyRenderer.draw(media, gold, 0, 0, DecoyGloveView.HELD_SCALE, poses, buffers, light);
        } finally {
            poses.popPose();
        }
    }

    @SubscribeEvent
    public static void beforeLiving(RenderLivingEvent.Pre<?, ?> event) {
        rendered = event.getEntity();
        entityFrame = rendered instanceof AbstractClientPlayer player
                && player.getMainHandItem().getItem() instanceof DecoyGloveItem
                ? new Matrix4f(event.getPoseStack().last().pose()) : null;
    }

    @SubscribeEvent
    public static void afterLiving(RenderLivingEvent.Post<?, ?> event) {
        if (event.getEntity() == rendered) {
            rendered = null;
            entityFrame = null;
        }
    }

    @SubscribeEvent
    public static void world(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        firstDrawn = null;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui || !mc.options.getCameraType().isFirstPerson()
                || mc.getCameraEntity() != mc.player || mc.player.isSpectator() || mc.player.isInvisible()
                || !(mc.player.getMainHandItem().getItem() instanceof DecoyGloveItem item)) return;
        var media = DecoyMedia.get();
        if (media == null) return;
        var player = mc.player;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var cast = cast(player, true, partial);
        var sample = neutral(media);
        var lens = event.getProjectionMatrix();
        var fit = DecoyGloveView.firstPerson(lens, player.getMainArm() == HumanoidArm.LEFT, sample, cast);
        if (fit == null) return;
        var camera = event.getCamera();
        var release = releasePoint(player, partial);
        Vec3 world = release.subtract(camera.getPosition());
        var physical = new Quaternionf(camera.rotation()).conjugate()
                .transform(new Vector3f((float) world.x, (float) world.y, (float) world.z));
        var seat = fit.transformPosition(new Vector3f(sample.seat()));
        var position = new Vector3f(seat).lerp(physical, cast.release());
        var shift = new Vector3f(position).sub(seat);
        // Render the live palm and accepted flight with the same projection and camera depth.
        var poses = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        int light = LevelRenderer.getLightColor(player.level(), BlockPos.containing(release));
        poses.pushPose();
        try {
            poses.mulPose(camera.rotation());
            poses.pushPose();
            try {
                poses.translate(shift.x, shift.y, shift.z);
                poses.mulPose(fit);
                drawGlove(media, sample, poses, buffers, light);
            } finally {
                poses.popPose();
            }
            if (loadedHand(item, player, partial)) {
                poses.translate(position.x, position.y, position.z);
                poses.mulPose(new Quaternionf(camera.rotation()).conjugate()
                        .rotateY((float) Math.toRadians(-player.getYRot())));
                boolean gold = Rac1GoldWeaponClient.isGold(player, InteractionHand.MAIN_HAND, player.getMainHandItem());
                DecoyRenderer.draw(media, gold, 0, 0, DecoyGloveView.HELD_SCALE, poses, buffers, light);
            }
        } finally {
            poses.popPose();
        }
        if (!casting(player) && item.loaded(player)) DecoyPresentation.reticle(event, player);
        firstDrawn = player;
    }

    @SubscribeEvent
    public static void hand(RenderHandEvent event) {
        if (firstDrawn != null && firstDrawn == Minecraft.getInstance().player
                && event.getHand() == InteractionHand.MAIN_HAND && event.getItemStack().getItem() instanceof DecoyGloveItem)
            event.setCanceled(true);
    }

    private static boolean casting(LivingEntity entity) {
        return entity.isUsingItem() && entity.getUsedItemHand() == InteractionHand.MAIN_HAND
                && entity.getUseItem().getItem() instanceof DecoyGloveItem;
    }

    private static DecoyGloveView.Cast cast(AbstractClientPlayer player, boolean dominant, float partial) {
        return DecoyGloveView.cast(dominant && casting(player) ? player.getTicksUsingItem() + partial : 0);
    }

    private static boolean loadedHand(DecoyGloveItem item, AbstractClientPlayer player, float partial) {
        if (player == Minecraft.getInstance().player && !item.loaded(player)) return false;
        if (casting(player)) return player.getTicksUsingItem() + partial <= BombGlovePose.WINDUP_TICKS - 1 + .1f;
        return player == Minecraft.getInstance().player;
    }

    private static Vec3 releasePoint(AbstractClientPlayer player, float partial) {
        return BombGlovePose.palm(player.getPosition(partial), player.getEyeHeight(),
                Mth.rotLerp(partial, player.yRotO, player.getYRot()), player.getMainArm());
    }

    private static DecoyGloveView.Sample neutral(DecoyGloveArt.Media media) {
        if (sampled != media) {
            sampled = media;
            glove = DecoyGloveView.sample(media.glove(), 1, 0, true);
        }
        return glove;
    }

    private static void drawGlove(DecoyGloveArt.Media media, DecoyGloveView.Sample sample, PoseStack poses,
                                  MultiBufferSource buffers, int light) {
        var art = media.glove();
        var textures = GLOVE.get(media, Rac1ImportedItemDrawing.epoch(), art.textures()).toArray(ResourceLocation[]::new);
        Rac1MeshRenderer.render(poses, buffers, art.mesh(), sample.vertices(), sample.normals(), textures, light, false);
    }

    static void clearMedia() {
        GLOVE.clear();
        AMMO.clear();
        sampled = null;
        glove = null;
    }
}
