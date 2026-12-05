package com.github.giannigr.racmc.presentation.client.settings;

import com.github.giannigr.racmc.RacMcConstants;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value = RacMcConstants.MOD_ID, dist = Dist.CLIENT)
public final class RacSettingsRegistration {
    public RacSettingsRegistration(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) ->
                new RacSettingsScreen(parent, RacClientPreferences.store()));
    }
}
