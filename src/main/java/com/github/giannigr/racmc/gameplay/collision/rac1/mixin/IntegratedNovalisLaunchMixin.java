package com.github.giannigr.racmc.gameplay.collision.rac1.mixin;

import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class IntegratedNovalisLaunchMixin {
    @Inject(method = "doWorldLoad", at = @At("HEAD"), cancellable = true)
    private void racmc$recordWorldLaunch(LevelStorageAccess storage, PackRepository packs, WorldStem stem,
                                        boolean fresh, CallbackInfo callback) {
        try {
            var media = RacMcClient.media();
            NovalisCollisionWorld.integratedLaunch(storage, fresh,
                    () -> media.isReady() && !media.isChecking() ? media.leaseCurrent() : null);
        } catch (IllegalStateException unavailable) {
            stem.close();
            storage.safeClose();
            Minecraft client = (Minecraft) (Object) this;
            client.forceSetScreen(new AlertScreen(() -> client.setScreen(new TitleScreen()),
                    Component.literal("Novalis collision unavailable"), Component.literal(unavailable.getMessage())));
            callback.cancel();
        }
    }
}
