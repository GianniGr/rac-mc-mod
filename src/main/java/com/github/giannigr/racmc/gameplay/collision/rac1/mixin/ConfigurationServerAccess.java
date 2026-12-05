package com.github.giannigr.racmc.gameplay.collision.rac1.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerCommonPacketListenerImpl.class)
public interface ConfigurationServerAccess {
    @Accessor("server")
    MinecraftServer racmc$novalisServer();
}
