package com.github.giannigr.racmc.gameplay.traversal.walljump;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import java.util.WeakHashMap;
import java.util.function.BiPredicate;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

/** Server ownership and client prediction for the shared Original wall jump. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WallJumpTraversal {
    static final int INPUT_TIMEOUT = 4;
    private static final long INITIAL_SERIAL = -1;
    private static final WeakHashMap<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();
    private static long nextEpoch;
    private static BiPredicate<Player, Boolean> prediction = (player, blocked) -> false;

    static final class Session {
        final WallJumpRoutes.Route route;
        final NovalisWallJump controller;
        final long epoch;
        long serial = INITIAL_SERIAL;
        long received = Long.MIN_VALUE;
        long controlled = Long.MIN_VALUE;
        long ledgeHandoff = Long.MIN_VALUE;
        boolean jump = true;
        boolean enabled;

        Session(WallJumpRoutes.Route route, long epoch) {
            this.route = route;
            this.epoch = epoch;
            controller = route == null ? new NovalisWallJump() : new NovalisWallJump(route.collision().blocksPerSourceUnit());
        }

        boolean offer(WallJumpNetwork.Input input, long tick) {
            if (input.epoch() != epoch || input.serial() < 0 || input.serial() <= serial
                    || input.serial() > serial + 32 || !input.enabled() && input.jump()) return false;
            jump = input.jump();
            enabled = input.enabled();
            if (!enabled) controller.suppressInput();
            serial = input.serial();
            received = tick;
            return true;
        }

        boolean step(Player player, long tick, boolean blocked, @Nullable KerwanWallJumpTrace.Sample trace) {
            boolean fresh = freshInput(tick);
            boolean inRoute = !blocked && fresh;
            boolean routeCompeting = inRoute && route.competing().test(player);
            if (trace != null) {
                trace.admission("blocked=" + blocked + " routeEligible=" + inRoute + " routeCompeting=" + routeCompeting);
            }
            Vec3 start = player.position();
            var level = player.level();
            boolean moved = NovalisWallJumpActor.step(player, controller, route, !fresh || jump,
                    !inRoute || routeCompeting, trace);
            if (moved && player instanceof ServerPlayer server && server.level() == level
                    && SESSIONS.get(server) == this && server.isAlive() && !server.onGround()) {
                var accepted = server.position().subtract(start);
                if (controller.canCatchLedge(accepted) && Rac1LedgeTraversal.acceptedWallJump(server, accepted)) {
                    controller.handoffToLedge();
                    server.setDeltaMovement(Vec3.ZERO);
                    ledgeHandoff = tick;
                }
            }
            if (moved) controlled = tick;
            return moved;
        }

        boolean freshInput(long tick) {
            return enabled && received >= tick - INPUT_TIMEOUT;
        }

        WallJumpNetwork.Frame frame(ServerPlayer player, long tick) {
            return new WallJumpNetwork.Frame(player.getId(), player.getUUID(), player.level().dimension().location(), epoch,
                    tick, serial, player.position(), player.getDeltaMovement(), player.onGround(), controller.state());
        }
    }

    private WallJumpTraversal() {}

    public static void installPrediction(BiPredicate<Player, Boolean> next) {
        prediction = next;
    }

    public static boolean predict(Player player, boolean blocked) {
        return prediction.test(player, blocked);
    }

    static void accept(ServerPlayer player, WallJumpNetwork.Input input) {
        var session = SESSIONS.get(player);
        if (session != null && session.route == WallJumpRoutes.get(player.level())) {
            session.offer(input, player.level().getGameTime());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void before(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var route = WallJumpRoutes.get(player.level());
        var trace = KerwanWallJumpTrace.server(player);
        if (route == null || player.connection == null || !player.connection.hasChannel(WallJumpNetwork.Frame.TYPE)
                || !player.connection.hasChannel(WallJumpNetwork.Input.TYPE)) {
            if (trace != null) {
                trace.admission(route == null ? "missing route/mesh" : "missing connection/wall channels");
                trace.finish(null, false);
            }
            invalidate(player);
            return;
        }
        var session = SESSIONS.get(player);
        boolean initial = session == null || session.route != route;
        if (initial) {
            session = new Session(route, ++nextEpoch);
            SESSIONS.put(player, session);
        }
        long tick = player.level().getGameTime();
        boolean wasActive = session.controller.active();
        if (trace != null) trace.input(session, tick);
        boolean moved = session.step(player, tick, !player.level().tickRateManager().runsNormally()
                || competing(player) || Rac1LedgeTraversal.hasGrip(player), trace);
        if (trace != null) trace.finish(session.controller.state(), moved);
        if (moved && SESSIONS.get(player) == session) {
            player.connection.resetPosition();
            player.serverLevel().getChunkSource().move(player);
        }
        if (SESSIONS.get(player) != session) return;
        if (initial || moved || wasActive || session.controller.active() || session.serial == INITIAL_SERIAL && tick % 20 == 0) {
            var frame = session.frame(player, tick);
            player.connection.send(frame);

        }
    }

    private static boolean competing(ServerPlayer player) {
        return otherOwner(player) || Rac1ClankRuntime.ownsTravel(player);
    }

    private static boolean otherOwner(ServerPlayer player) {
        return !(player.connection instanceof Rac1ClankConnectionAccess access) || access.racmc$clankAwaitingTeleport()
                || Rac1GoldBoltStage.blocks(player)
                || SwingshotServer.replacesTravel(player) || CrankServer.ownsTravel(player)
                || WaterworksSlide.suppressBasinContact(player);
    }

    public static boolean ownsTravel(ServerPlayer player) {
        var session = SESSIONS.get(player);
        return session != null && session.route == WallJumpRoutes.get(player.level())
                && session.controlled == player.level().getGameTime()
                && player.level().tickRateManager().runsNormally() && !competing(player)
                && (session.ledgeHandoff == session.controlled || !Rac1LedgeTraversal.hasGrip(player))
                && !session.route.competing().test(player);
    }

    public static boolean handedOffThisTick(ServerPlayer player) {
        var session = SESSIONS.get(player);
        return session != null && session.ledgeHandoff == player.level().getGameTime() && ownsTravel(player);
    }

    /** A negotiated, loaded airborne face contact gets first refusal before the next Jump edge. */
    public static boolean hasContactPriority(ServerPlayer player) {
        var session = SESSIONS.get(player);
        return session != null && session.route == WallJumpRoutes.get(player.level())
                && session.freshInput(player.level().getGameTime()) && !competing(player) && !Rac1LedgeTraversal.hasGrip(player)
                && NovalisWallJumpActor.hasEligibleContact(player, session.route, session.controller.chained());
    }

    /** The Clank controller asks before moving, so its current movement claim must not veto this query. */
    public static boolean hasGlidePriority(ServerPlayer player) {
        var session = SESSIONS.get(player);
        if (session == null || session.route != WallJumpRoutes.get(player.level())
                || !session.freshInput(player.level().getGameTime()) || otherOwner(player)) return false;
        return NovalisWallJumpActor.hasEligibleContact(player, session.route, session.controller.chained())
                || session.controller.active() && NovalisWallJumpActor.canContinue(player, session.route);
    }

    public static ServerboundMovePlayerPacket authoritativePacket(ServerPlayer player, ServerboundMovePlayerPacket input) {
        if (!ownsTravel(player)) return input;
        return new ServerboundMovePlayerPacket.PosRot(player.getX(), player.getY(), player.getZ(),
                input.getYRot(player.getYRot()), input.getXRot(player.getXRot()), player.onGround());
    }

    public static void invalidate(ServerPlayer player) {
        SESSIONS.remove(player);
    }

    @SubscribeEvent
    public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }
}
