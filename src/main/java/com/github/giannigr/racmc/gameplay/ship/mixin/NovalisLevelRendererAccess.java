package com.github.giannigr.racmc.gameplay.ship.mixin;

import com.github.giannigr.racmc.presentation.level.NovalisLevelViewAccess;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(LevelRenderer.class)
abstract class NovalisLevelRendererAccess implements NovalisLevelViewAccess {
    @Shadow @Nullable private ViewArea viewArea;

    @Override public @Nullable ViewArea racmc$novalisViewArea() {
        return viewArea;
    }
}
