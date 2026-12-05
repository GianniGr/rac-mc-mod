package com.github.giannigr.racmc.gameplay.collision.rac1.mixin;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionServerAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MinecraftServer.class)
interface WorldStorageAccessMixin extends NovalisCollisionServerAccess {
    @Override @Accessor("storageSource")
    LevelStorageAccess racmc$novalisStorage();
}
