package com.github.giannigr.racmc.levels.rac1.novalis.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.gameplay.loot.NovalisAmmoCrate;
import com.github.giannigr.racmc.presentation.client.render.Rac1CrateDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1CrateTextures;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Same Novalis class-511 mesh and texture bindings as the ordinary ammo crate. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class NovalisAmmoCrateRenderer extends EntityRenderer<NovalisAmmoCrate> {
    private NovalisAmmoCrateRenderer(EntityRendererProvider.Context context) { super(context); }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(NovalisAmmoCrate.registeredType(), NovalisAmmoCrateRenderer::new);
    }

    @Override
    public void render(NovalisAmmoCrate entity, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        var content = RacMcClient.assets().content().orElse(null);
        if (content == null) return;
        var crate = content.crate(Rac1Crates.AMMO.key());
        if (crate == null) return;
        pose.pushPose();
        try {
            float scale = NovalisAmmoCrate.SIZE;
            pose.scale(scale, scale, scale);
            Rac1CrateDrawing.drawAtOrigin(pose, buffers, crate, Rac1CrateTextures.of(content, crate), light);
        } finally {
            pose.popPose();
        }
    }

    @Override public ResourceLocation getTextureLocation(NovalisAmmoCrate crate) {
        return ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    }
}
