package com.github.giannigr.racmc.client.novalis;

import net.minecraft.client.renderer.ViewArea;
import org.jetbrains.annotations.Nullable;

/** Allows Novalis to distinguish the live view from a detached or replaced one. */
public interface NovalisLevelViewAccess {
    @Nullable ViewArea racmc$novalisViewArea();
}
