package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

final class Rac1SkyShader {
    private static ShaderInstance program;

    private Rac1SkyShader() {}

    static void register(RegisterShadersEvent event) {
        program = null;
        try {
            var shader = new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "rac1_level_sky"),
                    DefaultVertexFormat.POSITION_TEX_COLOR);
            event.registerShader(shader, loaded -> program = loaded);
        } catch (IOException | RuntimeException failure) {
            LogUtils.getLogger().warn("Could not load the RaC1 level sky shader.", failure);
        }
    }

    static ShaderInstance program() { return program; }
}
