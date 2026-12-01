package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisRoomEvents {
    private NovalisRoomEvents() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("racmc_novalis")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("enter").executes(context -> {
                    var source = context.getSource();
                    var result = NovalisRoomVisit.tryEnter(source.getPlayerOrException());
                    if (result != NovalisRoomVisit.Result.OK) {
                        source.sendFailure(Component.literal(result.message));
                        return 0;
                    }
                    return 1;
                })));
    }

    @SubscribeEvent
    public static void travel(EntityTravelToDimensionEvent event) {
        if (event.getDimension().equals(NovalisGoldRoom.LEVEL)
                && (!(event.getEntity() instanceof ServerPlayer player) || !NovalisRoomVisit.isEntering(player))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            NovalisRoomVisit.login(player);
        }
    }

    @SubscribeEvent
    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            NovalisRoomVisit.logout(player);
        }
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getFrom().equals(NovalisGoldRoom.LEVEL) && event.getEntity() instanceof ServerPlayer player) {
            NovalisRoomVisit.clearVisit(player);
        }
    }

    @SubscribeEvent
    public static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            NovalisRoomVisit.login(player);
        }
    }

    @SubscribeEvent
    public static void cloned(PlayerEvent.Clone event) {
        if (event.isWasDeath() && event.getOriginal() instanceof ServerPlayer player) {
            NovalisRoomVisit.clearVisit(player);
        }
    }

    @SubscribeEvent
    public static void breakBlock(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof Level level && level.dimension().equals(NovalisGoldRoom.LEVEL)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void placeBlock(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof Level level && level.dimension().equals(NovalisGoldRoom.LEVEL)) {
            event.setCanceled(true);
        }
    }
}
