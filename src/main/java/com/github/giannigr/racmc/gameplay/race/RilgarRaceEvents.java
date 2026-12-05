package com.github.giannigr.racmc.gameplay.race;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomVisit;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarRaceEvents {
    private static final Map<MinecraftServer, State> SERVERS = new IdentityHashMap<>();

    private RilgarRaceEvents() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        RilgarRaceLobby.install(server -> race(server).lobbies);
        event.getDispatcher().register(Commands.literal("racmc_rilgar")
                .then(Commands.literal("enter").requires(source -> source.hasPermission(2))
                        .executes(ctx -> travel(ctx.getSource(), ctx.getSource().getPlayerOrException(),
                                RaceTravel.Route.WATERFRONT))
                        .then(Commands.literal("course").executes(ctx ->
                                travel(ctx.getSource(), ctx.getSource().getPlayerOrException(), RaceTravel.Route.COURSE))))
                .then(Commands.literal("leave").requires(source -> source.hasPermission(2))
                        .executes(ctx -> travel(ctx.getSource(), ctx.getSource().getPlayerOrException(),
                                RaceTravel.Route.RETURN)))
                .then(Commands.literal("return").executes(ctx ->
                        returnFromShipVisit(ctx.getSource(), ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("start").executes(ctx -> start(ctx.getSource(), ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("retry").executes(ctx -> start(ctx.getSource(), ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("lobby")
                        .then(lobbyAction("join"))
                        .then(lobbyAction("start"))
                        .then(lobbyAction("leave")))
                .then(Commands.literal("cancel").executes(ctx -> {
                    if (state(ctx.getSource().getServer()).race.cancel(ctx.getSource().getPlayerOrException())) return 1;
                    ctx.getSource().sendFailure(Component.translatable("command.racmc.rilgar.cancel_blocked"));
                    return 0;
                })));
    }

    private static int start(CommandSourceStack source, ServerPlayer player) {
        RaceServer.Start result = state(player.server).race.start(player);
        if (result == RaceServer.Start.STARTED) return 1;
        source.sendFailure(Component.translatable("command.racmc.rilgar.start."
                + result.name().toLowerCase(Locale.ROOT)));
        return 0;
    }

    private static int travel(CommandSourceStack source, ServerPlayer player, RaceTravel.Route route) {
        if (route == RaceTravel.Route.RETURN && NovalisRoomVisit.isRilgarShipVisitor(player)) {
            source.sendFailure(NovalisRoomVisit.rilgarReturnMessage("stand_on_pad"));
            return 0;
        }
        var state = state(player.server);
        RaceTravel.Request result = state.race.active(player) ? RaceTravel.Request.UNSAFE_SOURCE
                : state.travel.request(player, route);
        var message = Component.translatable("command.racmc.rilgar.travel." + result.name().toLowerCase(Locale.ROOT));
        if (result != RaceTravel.Request.WAITING) {
            source.sendFailure(message);
            return 0;
        }
        source.sendSuccess(() -> message, false);
        return 1;
    }

    public static boolean hasActiveRace(ServerPlayer player) {
        var state = SERVERS.get(player.server);
        return state != null && state.race.active(player);
    }

    private static int returnFromShipVisit(CommandSourceStack source, ServerPlayer player) {
        var result = hasActiveRace(player) ? NovalisRoomVisit.Result.STAND_ON_PAD
                : NovalisRoomVisit.requestRilgarReturn(player);
        if (result != NovalisRoomVisit.Result.OK) {
            source.sendFailure(NovalisRoomVisit.rilgarReturnMessage(result.name().toLowerCase(Locale.ROOT)));
            return 0;
        }
        source.sendSuccess(() -> NovalisRoomVisit.rilgarReturnMessage("waiting"), false);
        return 1;
    }

    private static State state(MinecraftServer server) {
        return SERVERS.computeIfAbsent(server, ignored -> {
            RaceCourse course = new RilgarRaceInstallation();
            return new State(new RaceServer(List.of(course), RilgarRaceInstallation::spawn, RaceNetwork::send,
                    new RaceAudience(RaceNetwork::sendPublic)),
                    new RaceTravel(course));
        });
    }

    static RaceServer race(MinecraftServer server) {
        return state(server).race;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> lobbyAction(String verb) {
        return Commands.literal(verb).then(Commands.argument("id", UuidArgument.uuid()).executes(ctx -> {
            var source = ctx.getSource();
            var player = source.getPlayerOrException();
            var reply = state(player.server).race.lobbies.action(player, UuidArgument.getUuid(ctx, "id"), verb);
            return switch (reply.status()) {
                case STARTED, JOINED, LEFT -> 1;
                default -> {
                    source.sendFailure(Component.translatable("command.racmc.rilgar.lobby."
                            + reply.status().name().toLowerCase(Locale.ROOT)));
                    yield 0;
                }
            };
        }));
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var state = SERVERS.get(event.getServer());
        if (state != null) {
            state.race.tick();
            state.travel.tick();
        }
    }

    @SubscribeEvent
    public static void changedLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var state = SERVERS.get(player.server);
        if (state != null) {
            state.race.departed(player);
            state.travel.dimensionChanged(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void verifyTransfer(EntityTravelToDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var state = SERVERS.get(player.server);
        if (state != null && !state.travel.allowNativeTransfer(player, event.getDimension())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) departed(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !event.isCanceled()) departed(player);
    }

    @SubscribeEvent
    public static void replace(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) departed(player);
    }

    private static void departed(ServerPlayer player) {
        var state = SERVERS.get(player.server);
        if (state != null) {
            state.race.departed(player);
            state.travel.departed(player);
        }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        var state = SERVERS.remove(event.getServer());
        if (state != null) {
            state.race.close();
            state.travel.close();
        }
    }

    private record State(RaceServer race, RaceTravel travel) {}
}
