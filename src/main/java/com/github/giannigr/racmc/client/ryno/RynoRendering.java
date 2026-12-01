package com.github.giannigr.racmc.client.ryno;

import com.github.giannigr.racmc.asset.Rac1StaticAsset;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.ryno.RynoArt;
import com.github.giannigr.racmc.client.Rac1BlasterClient;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.item.weapon.RangedPlayerPose;
import com.github.giannigr.racmc.item.weapon.ryno.RynoAim;
import com.github.giannigr.racmc.item.weapon.ryno.RynoItem;
import com.github.giannigr.racmc.item.weapon.ryno.RynoMissile;
import com.github.giannigr.racmc.item.weapon.ryno.RynoPayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;

/** Separate context art and held poses, with the same posed mesh used for launch socket capture. */
public final class RynoRendering extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> LAUNCHER = Rac1ImportedItemDrawing.textures("ryno_held");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO = Rac1ImportedItemDrawing.textures("ryno_ammo");
    private static final Rac1ItemTextureLease<ResourceLocation> MISSILE = Rac1ImportedItemDrawing.textures("ryno_missile");
    private static final Rac1ItemTextureLease<ResourceLocation> ICONS = new Rac1ItemTextureLease<>(
            (i, texture) -> Rac1ClientTextures.registerClamped("ryno_icon_" + i, texture), Rac1ClientTextures::release);

    private static final Matrix4f[] HAND_FIT = new Matrix4f[2];
    private static float focalX, focalY;
    private static RynoArt.Media sampled;
    private static RynoView.Pose idle;
    private static float[][] drawKeys;
    private final boolean ammo;

    private RynoRendering(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    public static void registerItems(RegisterClientExtensionsEvent event, Item launcher, Item ammo) {
        RynoPayload.setClientReceiver(RynoClient::accept);
        event.registerItem(extension(false, ammo), launcher);
        event.registerItem(extension(true, ammo), ammo);
    }

    public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event, EntityType<RynoMissile> missile) {
        event.registerEntityRenderer(missile, MissileRenderer::new);
    }

    private static IClientItemExtensions extension(boolean pickup, Item ammo) {
        return new IClientItemExtensions() {
            private RynoRendering renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new RynoRendering(pickup);
                return renderer;
            }

            @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                               ItemStack stack, float partial, float equip, float swing) {
                return !pickup; // The authored take-out supplies the dip; the camera still bobs normally.
            }

            @Override public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                if (pickup || hand != InteractionHand.MAIN_HAND) return null;
                var other = entity.getOffhandItem();
                if (other.isEmpty() || other.is(ammo)) return HumanoidModel.ArmPose.CROSSBOW_HOLD;
                return HumanoidModel.ArmPose.BLOCK; // One raised palm, preserving the other item's arm.
            }
        };
    }

    static void clear() {
        LAUNCHER.clear();
        AMMO.clear();
        MISSILE.clear();
        ICONS.clear();
        sampled = null;
        idle = null;
        drawKeys = null;
        Arrays.fill(HAND_FIT, null);
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack poses,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = RynoMedia.get();
        if (media == null) return;
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            if (display == ItemDisplayContext.GUI) {
                drawIcon(media, poses, buffers, ammo ? RynoArt.AMMO_OFFER_FRAME : RynoArt.ACTIVE_FRAME);
            } else if (ammo) {
                Rac1ImportedItemDrawing.fitGui(poses, media.ammo().mesh().positions());
                drawStatic(media.ammo(), poses, buffers, AMMO, light, false);
            } else {
                var sample = applyPose(media, display, poses);
                if (sample == null) return;
                var art = media.launcher();
                var textures = LAUNCHER.get(media, Rac1ImportedItemDrawing.epoch(), art.textures())
                        .toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), sample.vertices(), sample.normals(), textures, light, false);
            }
        } finally {
            poses.popPose();
        }
    }

    private static RynoView.Pose applyPose(RynoArt.Media media, ItemDisplayContext display, PoseStack poses) {
        boolean left = display == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        if (display.firstPerson()) {
            var player = Minecraft.getInstance().player;
            float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
            return firstPerson(media, RenderSystem.getProjectionMatrix(), player, left, partial, poses);
        }

        prepare(media);
        boolean third = display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        if (third && Rac1BlasterClient.current() instanceof Player player) {
            boolean main = (player.getMainArm() == HumanoidArm.LEFT) == left && player.getMainHandItem().getItem() instanceof RynoItem;
            float partial = Rac1BlasterClient.renderPartial(player);
            var look = RangedPlayerPose.look(player, partial);
            boolean aim = main && RynoClient.aiming(player);
            float yaw = aim ? look.bodyYaw() + look.headYaw() : look.bodyYaw() + (left ? -12 : 12);
            float pitch = aim ? look.pitch() : 12;
            poses.mulPose(RynoView.palmCorrection(poses.last().pose(), yaw, pitch));
            float scale = (float) RynoAim.PALM_SCALE;
            poses.scale(scale, scale, scale);
            var sample = main ? posed(media, player, partial) : idle;
            if (main) RynoClient.capturePalm(player, poses.last().pose(), sample);
            return sample;
        }
        if (third) {
            poses.mulPose(RynoView.aim(180, 12));
            float scale = (float) RynoAim.PALM_SCALE;
            poses.scale(scale, scale, scale);
        } else {
            poses.mulPose(RynoView.aim(145, 12));
            Rac1ImportedItemDrawing.fitGui(poses, idle.vertices());
        }
        return idle;
    }

    static RynoView.Pose firstPerson(RynoArt.Media media, Matrix4fc projection, Player player, boolean left,
                                     float partial, PoseStack poses) {
        prepare(media);
        if (focalX != projection.m00() || focalY != projection.m11()) {
            focalX = projection.m00();
            focalY = projection.m11();
            Arrays.fill(HAND_FIT, null);
        }
        int side = left ? 0 : 1;
        if (HAND_FIT[side] == null) HAND_FIT[side] = RynoView.firstPerson(projection, left, idle, drawKeys);
        if (HAND_FIT[side] == null) return null;
        poses.mulPose(HAND_FIT[side]);
        boolean main = player != null && (player.getMainArm() == HumanoidArm.LEFT) == left;
        return main ? posed(media, player, partial) : idle;
    }

    private static RynoView.Pose posed(RynoArt.Media media, Player player, float partial) {
        float age = RynoClient.drawAge(player, partial);
        return age >= 0 && age < RynoView.DRAW_SECONDS ? RynoView.sample(media.launcher(), 0, age) : idle;
    }

    private static void prepare(RynoArt.Media media) {
        if (sampled == media) return;
        idle = RynoView.sample(media.launcher(), 1, 0);
        float[] keys = media.launcher().animations()[0].sourceTiming().sourceSeconds();
        drawKeys = new float[keys.length][];
        for (int i = 0; i < keys.length; i++) drawKeys[i] = RynoView.sample(media.launcher(), 0, keys[i]).vertices();
        sampled = media;
        Arrays.fill(HAND_FIT, null);
    }

    private static void drawIcon(RynoArt.Media media, PoseStack poses, MultiBufferSource buffers, int frame) {
        var textures = ICONS.get(media, Rac1ImportedItemDrawing.epoch(), media.icons().toArray(Rac1Texture[]::new));
        var out = buffers.getBuffer(RenderType.text(textures.get(frame)));
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i < 2 ? 1 : 0;
            out.addVertex(poses.last(), u - .5f, .5f - v, 0).setColor(-1).setUv(u, v)
                    .setLight(Rac1MeshRenderer.FULL_LIGHT);
        }
    }

    static void drawMissile(RynoArt.Media media, RynoView.Flight flight, PoseStack pose,
                            MultiBufferSource buffers, int light, boolean flush) {
        var dir = flight.heading();
        pose.pushPose();
        try {
            pose.mulPose(new Quaternionf().rotationTo(1, 0, 0, (float) dir.x, (float) dir.y, (float) dir.z));
            pose.scale(flight.scale(), flight.scale(), flight.scale());
            drawStatic(media.missile(), pose, buffers, MISSILE, light, flush);
        } finally {
            pose.popPose();
        }
    }

    private static void drawStatic(Rac1StaticAsset art, PoseStack pose, MultiBufferSource buffers,
                                   Rac1ItemTextureLease<ResourceLocation> textures, int light, boolean flush) {
        var ids = textures.get(art, Rac1ImportedItemDrawing.epoch(), art.textures()).toArray(ResourceLocation[]::new);
        Rac1MeshRenderer.render(pose, buffers, art.mesh(), ids, light, flush);
    }

    private static final class MissileRenderer extends EntityRenderer<RynoMissile> {
        MissileRenderer(EntityRendererProvider.Context context) { super(context); }

        @Override public void render(RynoMissile missile, float yaw, float partial, PoseStack pose,
                                     MultiBufferSource buffers, int light) {
            var media = RynoMedia.get();
            if (media == null || !missile.accepted() || RynoClient.defer(missile, partial, light)) return;
            var flight = RynoClient.nativeFlight(missile, partial);
            if (!RynoClient.unobstructed(missile, flight)) return;
            drawMissile(media, flight, pose, buffers, light, false);
            RynoClient.trail(missile, flight);
        }

        @Override public ResourceLocation getTextureLocation(RynoMissile missile) {
            return MissingTextureAtlasSprite.getLocation();
        }
    }
}
