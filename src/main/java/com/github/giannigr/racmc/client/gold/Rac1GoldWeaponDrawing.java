package com.github.giannigr.racmc.client.gold;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.shop.Rac1ShopMetalGeometry;
import com.github.giannigr.racmc.gold.weapon.Rac1GoldWeapon;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.EnumMap;
import java.util.EnumSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Adds the original Gold material at the normal weapon's already-fitted, already-posed draw. */
public final class Rac1GoldWeaponDrawing {
    private record Held(ItemStack stack, ItemDisplayContext display, boolean gold) {}

    private static Held held;
    private static final Rac1ItemTextureLease<ResourceLocation> ENVIRONMENT = new Rac1ItemTextureLease<>(
            (index, texture) -> Rac1ClientTextures.registerClamped("gold_weapon_environment", texture),
            Rac1ClientTextures::release);
    private static final Rac1ItemTextureLease<ResourceLocation> DECOY =
            Rac1ImportedItemDrawing.textures("gold_decoy_inflatable");
    private static final EnumMap<Rac1GoldWeapon, Rac1ItemTextureLease<ResourceLocation>> ICONS =
            new EnumMap<>(Rac1GoldWeapon.class);
    private static final EnumSet<Rac1GoldWeapon> UNAVAILABLE = EnumSet.noneOf(Rac1GoldWeapon.class);

    private Rac1GoldWeaponDrawing() {}

    public static void withHeld(LivingEntity entity, ItemStack stack, ItemDisplayContext display,
                                boolean left, Runnable draw) {
        Held outer = held;
        try {
            boolean gold = entity instanceof Player player
                    && Rac1GoldWeaponClient.isGold(player, handForArm(player.getMainArm(), left), stack);
            held = new Held(stack, display, gold);
            draw.run();
        } finally {
            held = outer;
        }
    }

    static InteractionHand handForArm(HumanoidArm mainArm, boolean left) {
        return (mainArm == HumanoidArm.LEFT) == left ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
    }

    public static boolean isGold(ItemStack stack, ItemDisplayContext display) {
        if (display == ItemDisplayContext.GUI) return isLocalInventoryGold(stack);
        return held != null && held.stack() == stack && held.display() == display && held.gold();
    }

    public static boolean isLocalInventoryGold(ItemStack stack) {
        var client = Minecraft.getInstance();
        var player = client == null ? null : client.player;
        if (player == null || family(stack) == null) return false;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot) == stack) return Rac1GoldWeaponClient.isGold(player, stack);
        }
        return false;
    }

    static Rac1GoldWeapon family(ItemStack stack) {
        return stack.isEmpty() ? null : Rac1GoldWeapon.byBaseItemId(
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()).orElse(null);
    }

    static ResourceLocation icon(Rac1GoldWeapon family) {
        var art = Rac1GoldWeaponMedia.get();
        if (art == null) return null;
        var icon = art.icons().get(family);
        if (icon == null) return null;
        var lease = ICONS.computeIfAbsent(family, key -> new Rac1ItemTextureLease<>(
                (index, texture) -> Rac1ClientTextures.registerClamped("gold_weapon_icon_" + key.id(), texture),
                Rac1ClientTextures::release));
        return lease.get(art, Rac1ImportedItemDrawing.epoch(), new Rac1Texture[]{icon}).getFirst();
    }

    public static Rac1AnimatedAsset decoy() {
        var art = Rac1GoldWeaponMedia.get();
        return art == null ? null : art.decoy();
    }

    public static ResourceLocation[] decoyTextures(Rac1AnimatedAsset art) {
        return DECOY.get(art, Rac1ImportedItemDrawing.epoch(), art.textures()).toArray(ResourceLocation[]::new);
    }

    static void clearTextures() {
        ENVIRONMENT.clear();
        DECOY.clear();
        ICONS.values().forEach(Rac1ItemTextureLease::clear);
        UNAVAILABLE.clear();
    }

    public static void overlay(boolean gold, Rac1GoldWeapon family, Rac1AnimatedAsset base, float[] skin,
                               PoseStack poses, MultiBufferSource buffers, int light) {
        overlay(gold, family, base, skin, false, poses, buffers, light);
    }

    public static void overlayBind(boolean gold, Rac1GoldWeapon family, Rac1AnimatedAsset base, boolean mirrorX,
                                   PoseStack poses, MultiBufferSource buffers, int light) {
        overlay(gold, family, base, null, mirrorX, poses, buffers, light);
    }

    private static void overlay(boolean gold, Rac1GoldWeapon family, Rac1AnimatedAsset base, float[] skin,
                                boolean mirrorX, PoseStack poses, MultiBufferSource buffers, int light) {
        if (!gold) return;
        var art = Rac1GoldWeaponMedia.get();
        if (art == null || UNAVAILABLE.contains(family)) return;
        var metal = art.overlays().get(family);
        if (metal == null || metal.gadgetClass() != base.classNumber()) return;

        try {
            var packets = skin == null ? metal.geometry().poseBind()
                    : metal.geometry().poseConverted(base.classNumber(), skin);
            var texture = ENVIRONMENT.get(art, Rac1ImportedItemDrawing.epoch(),
                    new Rac1Texture[]{art.environment()}).getFirst();
            var out = buffers.getBuffer(RenderType.entityTranslucent(texture));
            var pose = poses.last();
            var modelView = RenderSystem.getModelViewMatrix();
            var viewNormal = new Vector3f();
            for (var packet : packets) {
                var vertices = packet.vertices();
                for (var triangle : packet.triangles()) {
                    if (!metal.usesGold(triangle)) continue;
                    var a = vertices.get(triangle.a());
                    var b = vertices.get(mirrorX ? triangle.c() : triangle.b());
                    var c = vertices.get(mirrorX ? triangle.b() : triangle.c());
                    vertex(out, pose, modelView, viewNormal, a, mirrorX, light);
                    vertex(out, pose, modelView, viewNormal, a, mirrorX, light);
                    vertex(out, pose, modelView, viewNormal, b, mirrorX, light);
                    vertex(out, pose, modelView, viewNormal, c, mirrorX, light);
                }
            }
        } catch (IllegalArgumentException | IllegalStateException failure) {
            UNAVAILABLE.add(family);
            RacMcMod.LOGGER.warn("Gold material unavailable for {} ({})", family.id(),
                    failure.getClass().getSimpleName());
        }
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, Matrix4fc modelView, Vector3f viewNormal,
                               Rac1ShopMetalGeometry.Vertex vertex, boolean mirrorX, int light) {
        float side = mirrorX ? -1 : 1;
        pose.normal().transform(viewNormal.set(side * vertex.normalX(), vertex.normalY(), vertex.normalZ()));
        modelView.transformDirection(viewNormal);
        if (viewNormal.lengthSquared() > 0) viewNormal.normalize();
        out.addVertex(pose, side * vertex.x(), vertex.y(), vertex.z()).setColor(255, 255, 255, 255)
                .setUv(.5f + .5f * viewNormal.x, .5f + .5f * viewNormal.y)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(pose, side * vertex.normalX(), vertex.normalY(), vertex.normalZ());
    }
}
