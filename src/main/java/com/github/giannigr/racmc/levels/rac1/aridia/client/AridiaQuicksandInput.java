package com.github.giannigr.racmc.levels.rac1.aridia.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaQuicksand;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class AridiaQuicksandInput {
    private static boolean jumping;

    private AridiaQuicksandInput() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var player = client.player;
        boolean pressed = client.screen == null && client.options.keyJump.isDown();
        if (pressed && !jumping && player != null && AridiaLevel.KEY.equals(player.level().dimension())
                && !player.onGround() && !player.getAbilities().flying) {
            PacketDistributor.sendToServer(new AridiaQuicksand.Jump());
        }
        jumping = pressed;
    }
}
