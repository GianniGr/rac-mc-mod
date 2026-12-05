package com.github.giannigr.racmc.levels.rac1.novalis.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomFog;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

/** Only the Novalis room render type uses this program. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class NovalisRoomFogShader {
    private static ShaderInstance shader;

    private NovalisRoomFogShader() {}

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) {
        shader = null;
        try {
            var program = new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_room"),
                    DefaultVertexFormat.POSITION_TEX_COLOR);
            event.registerShader(program, loaded -> shader = loaded);
        } catch (IOException failure) {
            // An unavailable room program falls back to the existing room draw, not a global fog state.
            LogUtils.getLogger().warn("Novalis room fog shader unavailable; displaying the original room without fog.", failure);
        }
    }

    static ShaderInstance program() {
        return shader == null ? GameRenderer.getPositionTexColorShader() : shader;
    }

    static void setFog(NovalisRoomFog fog, float blocksPerSourceUnit) {
        if (shader == null) {
            return;
        }
        shader.safeGetUniform("RoomFogDistance").set(fog.near() * blocksPerSourceUnit, fog.far() * blocksPerSourceUnit);
        shader.safeGetUniform("RoomFogIntensity").set(fog.nearIntensity(), fog.farIntensity());
        int rgb = fog.rgb();
        shader.safeGetUniform("RoomFogColor").set((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f);
    }
}
