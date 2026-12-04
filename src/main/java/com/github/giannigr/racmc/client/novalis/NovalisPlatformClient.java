package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatforms;
import com.github.giannigr.racmc.novalis.platform.PlatformCarryNetwork;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksStoneEntity;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class NovalisPlatformClient {
    private static NovalisLevelRender originalOwner;
    private static Set<Integer> originalPlacements = Set.of();

    private NovalisPlatformClient() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        PlatformCarryNetwork.setClientSink(NovalisPlatformClient::receive);
    }

    @SubscribeEvent
    public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(NovalisPlatformEntity.registeredType(), NovalisPlatformFallback::new);
        event.registerEntityRenderer(WaterworksStoneEntity.registeredType(), WaterworksStoneFallback::new);
    }

    static void publishOriginal(NovalisLevelRender owner, Set<Integer> placements) {
        originalOwner = owner;
        originalPlacements = placements;
    }

    static void retireOriginal(NovalisLevelRender owner) {
        if (originalOwner == owner) {
            originalOwner = null;
            originalPlacements = Set.of();
        }
    }

    static boolean drawsFallback(net.minecraft.world.entity.Entity entity, int placement) {
        return !(entity.level() instanceof ClientLevel world)
                || drawsFallback(Rac1LevelDisplay.status(world, RacMcClient.media().generation()),
                    originalPlacements.contains(placement));
    }

    static boolean drawsFallback(NovalisLevelDisplay.Status status, boolean registeredOriginal) {
        return status != NovalisLevelDisplay.Status.READY || !registeredOriginal;
    }

    private static void receive(Player recipient, PlatformCarryNetwork.Carry frame) {
        if (!(recipient instanceof LocalPlayer player) || !NovalisPlatforms.supportsLevel(player.level())) {
            return;
        }
        var step = frame.displacement();
        if (frame.entityId() == PlatformCarryNetwork.GROUND_FLOW) {
            WaterworksSlide.acceptLocalFrame(player);
        } else if (player.level().getEntity(frame.entityId()) instanceof NovalisPlatformEntity platform) {
            platform.alignLocalRider(frame.top(), step);
        }
        // Keep local walking/jumping input; this applies only the displacement accepted by the server.
        player.setPos(player.position().add(step));
        player.resetFallDistance();
        PacketDistributor.sendToServer(new PlatformCarryNetwork.Ack(frame.sequence()));
    }
}
