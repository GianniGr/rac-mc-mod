package com.github.giannigr.racmc.gameplay.traversal.walljump;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Opt-in diagnostics for the lower shaft. Does not send input or move an actor. */
final class KerwanWallJumpTrace {
    private static final boolean ENABLED = Boolean.getBoolean("racmc.kerwanWallTrace");
    private static final int LIMIT = 80;
    private static final AABB LOWER_SHAFT = new AABB(-43.5, 65.9, -31, -40.75, 73.5, -26.65);
    private static final AtomicInteger SERVER = new AtomicInteger();
    private static final AtomicInteger CLIENT = new AtomicInteger();

    private KerwanWallJumpTrace() {}

    private static boolean claim(AtomicInteger budget) {
        return budget.get() < LIMIT && budget.incrementAndGet() <= LIMIT;
    }

    static @Nullable Sample server(ServerPlayer player) {
        return ENABLED && !player.onGround() && inLowerShaft(player, player.getBoundingBox())
                && claim(SERVER) ? new Sample(player) : null;
    }

    static void client(Player player, WallJumpNetwork.Frame frame, String outcome) {
        if (!ENABLED || !frame.active() && player.onGround()) return;
        var body = player.getBoundingBox();
        boolean localInScope = inLowerShaft(player, body);
        boolean frameInScope = frame.active() && frame.dimension().equals(player.level().dimension().location())
                && Double.isFinite(frame.feet().lengthSqr())
                && inLowerShaft(player, body.move(frame.feet().subtract(player.position())));
        if ((!localInScope && !frameInScope) || !claim(CLIENT)) return;
        RacMcMod.LOGGER.info("KERWAN_WALL_TRACE client tick={} serverTick={} epoch={} ack={} feet={} frameFeet={} state={} outcome={}",
                player.level().getGameTime(), frame.tick(), frame.epoch(), frame.acknowledged(), player.position(),
                frame.feet(), frame.state(), outcome);
    }

    private static boolean inLowerShaft(Player player, AABB body) {
        return player.level().dimension().equals(KerwanLevel.LEVEL) && LOWER_SHAFT.intersects(body);
    }

    static final class Sample {
        private final ServerPlayer player;
        private final Vec3 feet;
        private final Vec3 velocity;
        private final boolean flying;
        private final boolean ledgeGrip;
        private final List<String> probes = new ArrayList<>(2);
        private @Nullable NovalisWallJump.State before;
        private String admission;
        private String input;
        private String contact = "not sampled";

        private Sample(ServerPlayer player) {
            this.player = player;
            feet = player.position();
            velocity = player.getDeltaMovement();
            flying = player.getAbilities().flying;
            ledgeGrip = Rac1LedgeTraversal.hasGrip(player);
        }

        void admission(String value) {
            admission = value;
        }

        void input(WallJumpTraversal.Session session, long tick) {
            before = session.controller.state();
            String age = session.received == Long.MIN_VALUE ? "unreceived" : Long.toString(tick - session.received);
            input = "epoch=" + session.epoch + " ack=" + session.serial + " enabled=" + session.enabled
                    + " age=" + age + " fresh=" + session.freshInput(tick) + " jump=" + session.jump;
        }

        void probe(int family, String result) {
            probes.add(family + ":" + result);
        }

        void contact(boolean compatible, boolean grounded, @Nullable NovalisWallJump.Face face, boolean kicked) {
            contact = "compatible=" + compatible + " grounded=" + grounded + " face=" + (face == null ? -1 : face.id())
                    + " kicked=" + kicked;
        }

        void finish(@Nullable NovalisWallJump.State after, boolean moved) {
            RacMcMod.LOGGER.info("KERWAN_WALL_TRACE server tick={} feet={} velocity={} flying={} ledgeGrip={} gate={} input=[{}] probes={} contact=[{}] before={} after={} moved={} acceptedFeet={}",
                    player.level().getGameTime(), feet, velocity, flying, ledgeGrip, admission, input, probes, contact,
                    before, after, moved, player.position());
        }
    }
}
