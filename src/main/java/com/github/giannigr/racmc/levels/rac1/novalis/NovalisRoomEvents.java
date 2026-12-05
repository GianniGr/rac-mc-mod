package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisRoomEvents {
    private NovalisRoomEvents() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("racmc_return").executes(context -> {
            var source = context.getSource();
            var result = NovalisRoomVisit.requestReturn(source.getPlayerOrException(), outcome -> reportReturn(source, outcome));
            return result == NovalisRoomVisit.Result.OK ? 1 : reportReturn(source, result);
        }));
        event.getDispatcher().register(Commands.literal("racmc_novalis")
                .then(Commands.literal("recover").executes(context -> reportEntry(context.getSource(),
                        NovalisRoomVisit.requestDeathRecovery(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("enter").requires(source -> source.hasPermission(2))
                        .executes(context -> reportEntry(context.getSource(),
                        NovalisRoomVisit.tryEnterExterior(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("enter_gold_room").requires(source -> source.hasPermission(2))
                        .executes(context -> reportEntry(context.getSource(),
                        NovalisRoomVisit.tryEnter(context.getSource().getPlayerOrException())))));
        registerPlanetEntry(event, ShipTravelNetwork.ARIDIA, "Aridia");
        registerPlanetEntry(event, ShipTravelNetwork.KERWAN, "Kerwan");
    }

    private static void registerPlanetEntry(RegisterCommandsEvent event, ResourceLocation route, String name) {
        event.getDispatcher().register(Commands.literal("racmc_" + route.getPath())
                .then(Commands.literal("enter").requires(source -> source.hasPermission(2)).executes(context -> {
                    var source = context.getSource();
                    var result = NovalisRoomVisit.requestPlanetEntry(source.getPlayerOrException(), route, outcome -> {
                        if (outcome == NovalisRoomVisit.Result.OK) {
                            source.sendSuccess(() -> Component.translatable("command.racmc.enter.arrived", name), false);
                        } else {
                            source.sendFailure(Component.literal(outcome.message(name)));
                        }
                    });
                    if (result != NovalisRoomVisit.Result.OK) {
                        source.sendFailure(Component.literal(result.message(name)));
                        return 0;
                    }
                    source.sendSuccess(() -> Component.translatable("command.racmc.enter.waiting", name), false);
                    return 1;
                })));
    }

    private static int reportReturn(CommandSourceStack source, NovalisRoomVisit.Result result) {
        var message = Component.translatable("command.racmc.return." + result.name().toLowerCase(Locale.ROOT));
        if (result == NovalisRoomVisit.Result.OK) {
            source.sendSuccess(() -> message, false);
            return 1;
        }
        source.sendFailure(message);
        return 0;
    }

    private static int reportEntry(CommandSourceStack source, NovalisRoomVisit.Result result) {
        if (result == NovalisRoomVisit.Result.OK) return 1;
        source.sendFailure(Component.literal(result.message));
        return 0;
    }

    @SubscribeEvent
    public static void travel(EntityTravelToDimensionEvent event) {
        if (NovalisRoomVisit.guardsVisitEntry(event.getDimension())
                && (!(event.getEntity() instanceof ServerPlayer player)
                    || !NovalisRoomVisit.isEntering(player, event.getDimension()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void useExteriorPad(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || event.getUseBlock() == TriState.FALSE
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        var source = player.serverLevel();
        var pad = NovalisRoomVisit.departurePad(source.dimension());
        if (pad == null) return;
        var pos = event.getPos();
        var chunk = new ChunkPos(pos);
        var loaded = source.getChunkSource().getChunkNow(chunk.x, chunk.z);
        if (loaded == null || !source.isInWorldBounds(pos)) return;
        var state = loaded.getBlockState(pos);
        var use = pad.use(pos, state);
        if (use == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);
        var result = NovalisRoomVisit.useExteriorPad(player, pos, state, use);
        if (result != NovalisRoomVisit.Result.OK) {
            player.displayClientMessage(Component.literal(result.message(pad.destinationName())), true);
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        NovalisRoomVisit.tick(event.getServer());
    }

    @SubscribeEvent
    public static void checkpoint(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) NovalisRoomVisit.updateCheckpoint(player);
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        NovalisRoomVisit.stopping(event.getServer());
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
        if (event.getEntity() instanceof ServerPlayer player) {
            NovalisRoomVisit.changedLevel(player, event.getFrom());
        }
    }

    @SubscribeEvent
    public static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            NovalisRoomVisit.respawned(player);
        }
    }

    @SubscribeEvent
    public static void cloned(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer original
                && event.getEntity() instanceof ServerPlayer replacement) {
            NovalisRoomVisit.cloneVisit(original, replacement, event.isWasDeath());
        }
    }

    @SubscribeEvent
    public static void breakBlock(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof Level level && NovalisRoomVisit.isVisitLevel(level.dimension())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void placeBlock(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof Level level && NovalisRoomVisit.isVisitLevel(level.dimension())) {
            event.setCanceled(true);
        }
    }
}
