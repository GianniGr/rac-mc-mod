package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

/** Separate from the program used by the Gold Weapons room. */
final class NovalisLevelShader {
    private static ShaderInstance program;

    private NovalisLevelShader() {}

    static void register(RegisterShadersEvent event) {
        program = null;
        try {
            var shader = new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_level"),
                    DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            event.registerShader(shader, loaded -> program = loaded);
        } catch (IOException failure) {
            LogUtils.getLogger().warn("Could not load the Novalis level shader.", failure);
        }
    }

    static ShaderInstance program() {
        return program;
    }
}
