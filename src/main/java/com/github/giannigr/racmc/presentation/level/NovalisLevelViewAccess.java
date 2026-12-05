package com.github.giannigr.racmc.presentation.level;

import net.minecraft.client.renderer.ViewArea;
import org.jetbrains.annotations.Nullable;

/** Allows Novalis to distinguish the live view from a detached or replaced one. */
public interface NovalisLevelViewAccess {
    @Nullable ViewArea racmc$novalisViewArea();
}
