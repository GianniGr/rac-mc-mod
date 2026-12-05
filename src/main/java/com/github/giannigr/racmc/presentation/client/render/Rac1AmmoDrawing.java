package com.github.giannigr.racmc.presentation.client.render;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectMeshAsset;
import com.github.giannigr.racmc.presentation.client.effect.Rac1EffectClient;
import com.github.giannigr.racmc.gameplay.loot.Rac1AmmoPresentationNetwork.Art;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.function.Supplier;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;

/** Each pickup uses its own imported class geometry/scale in both world paths and one texture lease. */
public final class Rac1AmmoDrawing {
    // Both retail class-511 crates are exactly 1 unit across and already occupy 1 block.
    // The individual moby header scales are already baked into these two decoded meshes.
    private static final float BLOCKS_PER_RETAIL_UNIT = 1f;
    public static final Rac1AmmoDrawing BLASTER =
            new Rac1AmmoDrawing("blaster_ammo_item", Rac1EffectClient::ammoPickup, BLOCKS_PER_RETAIL_UNIT);
    public static final Rac1AmmoDrawing BOMB_GLOVE =
            new Rac1AmmoDrawing("bomb_glove_ammo_item", Rac1EffectClient::bombAmmo, BLOCKS_PER_RETAIL_UNIT);

    private final Supplier<EffectMeshAsset> media;
    private final Rac1ItemTextureLease<ResourceLocation> textures;
    private final float blocksPerUnit;
    private EffectAssetRef lastFitSource;
    private Rac1AmmoGroundFit groundFit;

    private Rac1AmmoDrawing(String textureId, Supplier<EffectMeshAsset> media, float blocksPerUnit) {
        this.media = media;
        this.textures = Rac1ImportedItemDrawing.textures(textureId);
        this.blocksPerUnit = blocksPerUnit;
    }

    public static Rac1AmmoDrawing forArt(Art art) {
        return switch (art) {
            case BLASTER -> BLASTER;
            case BOMB_GLOVE -> BOMB_GLOVE;
        };
    }

    public EffectMeshAsset currentMedia() {
        var art = media.get();
        if (art == null) clearTextures();
        return art;
    }

    public void clearTextures() {
        textures.clear();
    }

    public void drawItem(PoseStack pose, MultiBufferSource buffers, int light) {
        var art = currentMedia();
        if (art == null) return;
        pose.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(pose);
            Rac1ImportedItemDrawing.fitGui(pose, art.mesh().positions());
            drawMesh(pose, buffers, art, light);
        } finally {
            pose.popPose();
        }
    }

    public void drawWorld(PoseStack pose, MultiBufferSource buffers, EffectMeshAsset art, int light, float scale) {
        if (art == null) return;
        pose.pushPose();
        try {
            worldFit(art).apply(pose, scale);
            drawMesh(pose, buffers, art, light);
        } finally {
            pose.popPose();
        }
    }

    Rac1AmmoGroundFit worldFit(EffectMeshAsset art) {
        if (!art.source().equals(lastFitSource)) {
            groundFit = Rac1AmmoGroundFit.of(art.mesh(), blocksPerUnit);
            lastFitSource = art.source();
        }
        return groundFit;
    }

    private void drawMesh(PoseStack pose, MultiBufferSource buffers, EffectMeshAsset art, int light) {
        var locations = textures.get(art, Rac1ImportedItemDrawing.epoch(),
                art.textures().toArray(Rac1Texture[]::new)).toArray(ResourceLocation[]::new);
        Rac1MeshRenderer.render(pose, buffers, art.mesh(), locations, light, false);
    }
}
