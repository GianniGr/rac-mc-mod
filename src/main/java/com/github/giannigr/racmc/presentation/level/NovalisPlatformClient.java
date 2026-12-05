package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryNetwork;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryNetwork.Ack;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStoneEntity;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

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
        var ack = applyAcceptedCarry(recipient, frame);
        if (ack != null) PacketDistributor.sendToServer(ack);
    }

    private static @Nullable Ack applyAcceptedCarry(Player recipient, PlatformCarryNetwork.Carry frame) {
        if (!(recipient instanceof LocalPlayer player) || !NovalisPlatforms.supportsLevel(player.level())) {
            return null;
        }
        var step = frame.displacement();
        if (frame.entityId() >= 0
                && player.level().getEntity(frame.entityId()) instanceof NovalisPlatformEntity platform) {
            platform.alignLocalRider(frame.top(), step);
        }
        // The displacement is already in the server's movement baseline. Consume it once even if
        // the tracked deck is missing; a later entity update owns only the deck pose.
        player.setPos(player.position().add(step));
        player.resetFallDistance();
        if (frame.entityId() == PlatformCarryNetwork.WATERWORKS_FLOW
                || frame.entityId() == PlatformCarryNetwork.WATERWORKS_CORRECTION) {
            WaterworksSlide.updateLocalFrame(player, frame.entityId() == PlatformCarryNetwork.WATERWORKS_FLOW
                    && !step.equals(Vec3.ZERO));
        }
        return new Ack(frame.sequence());
    }
}
