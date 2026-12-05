package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarLiftMedia.Definition;
import com.github.giannigr.racmc.levels.rac1.rilgar.client.RilgarLiftClient;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Lift;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Phase;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Route;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftNetwork.Ack;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftNetwork.Baseline;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftNetwork.Cancellation;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftNetwork.Row;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftNetwork.Snapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/** Replays T68's exact receiver against the repository's no-client LocalPlayer stand-in. */
final class RilgarLiftResyncTest {
    @Test
    void routineBroadcastsCannotReopenARejectedCarry() throws Exception {
        var levelType = Class.forName(TriangleClientMovementTest.class.getName() + "$ProbeLevel");
        var allocate = TriangleClientMovementTest.class.getDeclaredMethod("allocate", Class.class);
        allocate.setAccessible(true);
        var level = (ClientLevel) allocate.invoke(null, levelType);
        var factory = TriangleClientMovementTest.class.getDeclaredMethod("player", levelType);
        factory.setAccessible(true);
        var player = (Player) factory.invoke(null, level);
        var loaded = levelType.getDeclaredField("collisionChunksReady");
        loaded.setAccessible(true);
        loaded.setBoolean(level, true);

        var baked = new TriangleMesh(List.of());
        var route = new Route(Lift.PLAZA, 295, 260, 78.3f, 100, (float) Math.PI / 2, -(float) Math.PI / 2);
        var home = State.initial(0, 0);
        var definitions = definitions(baked, route, home);
        var receive = RilgarLiftClient.class.getDeclaredMethod("receive", Player.class, Snapshot.class, Consumer.class);
        receive.setAccessible(true);
        var reset = RilgarLiftClient.class.getDeclaredMethod("baseline", Player.class, Baseline.class);
        reset.setAccessible(true);
        var cancel = RilgarLiftClient.class.getDeclaredMethod("cancel", Player.class, Cancellation.class);
        cancel.setAccessible(true);
        var respawn = RilgarLiftClient.class.getDeclaredMethod("respawn", ClientPlayerNetworkEvent.Clone.class);
        respawn.setAccessible(true);
        var acknowledgements = new ArrayList<Ack>();
        Consumer<Ack> ack = acknowledgements::add;
        var before = route.pose(0).pivot();
        var moving = new State(Phase.MOVING, true, true, .001f, .001f, .5f, 0);
        var after = route.pose(moving.progress()).pivot();
        var carry = after.subtract(before);
        var region = AABB.ofSize(before, 1, 1, 1);
        player.setPos(before);
        LevelTriangleMeshes.register(level, baked);
        RilgarLiftClient.attach(level, definitions);
        try {
            assertFalse(MovingTriangleViews.movement(level, region).ready());
            receive.invoke(null, player, snapshot(10, 3, 4, new Row(0, home), 0, Vec3.ZERO), ack);
            assertTrue(MovingTriangleViews.movement(level, region).ready());
            receive.invoke(null, player, snapshot(9, 3, 60, new Row(1, moving), 0, Vec3.ZERO), ack);
            assertEquals(0, RilgarLiftClient.frame(level, Lift.PLAZA.row).revision());

            loaded.setBoolean(level, false);
            receive.invoke(null, player, snapshot(10, 3, 5, new Row(1, moving), 11, carry), ack);
            loaded.setBoolean(level, true);

            // Same-tick broadcast from another row, followed by invalid corrections.
            var ordinary = snapshot(10, 3, 6, new Row(1, moving), 0, Vec3.ZERO);
            receive.invoke(null, player, ordinary, ack);
            reset.invoke(null, player, new Baseline(snapshot(9, 3, 6, new Row(1, moving), 0, Vec3.ZERO), 11, 12));
            reset.invoke(null, player, new Baseline(snapshot(10, 4, 6, new Row(1, moving), 0, Vec3.ZERO), 11, 12));
            reset.invoke(null, player, new Baseline(snapshot(10, 3, 4, new Row(1, moving), 0, Vec3.ZERO), 11, 12));
            reset.invoke(null, player, new Baseline(ordinary, 10, 12));
            assertNull(RilgarLiftClient.frame(level, Lift.PLAZA.row));
            assertFalse(MovingTriangleViews.movement(level, region).ready());
            assertEquals(before, player.position());
            assertTrue(acknowledgements.isEmpty());

            // The baseline follows native position correction; it never supplies its own player pose.
            player.setPos(after);
            reset.invoke(null, player, new Baseline(ordinary, 11, 12));
            assertEquals(after, player.position());
            assertEquals(after, RilgarLiftClient.frame(level, Lift.PLAZA.row).pose().pivot());
            var art = RilgarLiftClient.artPose(level, Lift.PLAZA.row, new Matrix4d()).getTranslation(new Vector3d());
            assertEquals(new Vector3d(after.x, after.y, after.z), art);
            var ray = MovingTriangleViews.ray(level, after.add(0, 1, 0), after.add(0, -1, 0)).orElseThrow();
            assertEquals(new MovingTriangleViews.Identity(Lift.PLAZA.row, 10, 1), ray.mover());

            var next = new State(Phase.MOVING, true, true, .002f, .001f, .5f, 0);
            var nextFeet = route.pose(next.progress()).pivot();
            var validCarry = snapshot(10, 3, 7, new Row(2, next), 13, nextFeet.subtract(after));
            receive.invoke(null, player, validCarry, ack);
            receive.invoke(null, player, validCarry, ack);
            assertEquals(nextFeet, player.position());
            assertEquals(List.of(new Ack(10, 3, 13)), acknowledgements);

            // A nonconsecutive carry must also wait for a correction, even with loaded chunks.
            receive.invoke(null, player, snapshot(10, 3, 9, new Row(3, next), 14, carry), ack);
            receive.invoke(null, player, snapshot(10, 3, 10, new Row(3, next), 0, Vec3.ZERO), ack);
            assertFalse(MovingTriangleViews.movement(level, region).ready());
            assertEquals(nextFeet, player.position());
            assertEquals(1, acknowledgements.size());

            // A foreign head was earlier than the lift receipt this client rejected.
            cancel.invoke(null, player, new Cancellation(10, 4, 10, 12, 16));
            reset.invoke(null, player, new Baseline(snapshot(10, 3, 10, new Row(3, next), 0, Vec3.ZERO), 12, 16));
            assertNull(RilgarLiftClient.frame(level, Lift.PLAZA.row));
            var foreign = new Cancellation(10, 3, 10, 12, 16);
            cancel.invoke(null, player, foreign);
            var corrected = snapshot(10, 3, 10, new Row(3, next), 0, Vec3.ZERO);
            reset.invoke(null, player, new Baseline(corrected, 14, 16));
            reset.invoke(null, player, new Baseline(corrected, 12, 15));
            receive.invoke(null, player, snapshot(10, 3, 11, new Row(4, next), 16, carry), ack);
            assertNull(RilgarLiftClient.frame(level, Lift.PLAZA.row));
            assertEquals(nextFeet, player.position());
            assertEquals(1, acknowledgements.size());

            player.setPos(after); // Vanilla rebase takes effect before the authoritative baseline.
            reset.invoke(null, player, new Baseline(corrected, 12, 16));
            assertEquals(after, player.position());
            assertEquals(3, RilgarLiftClient.frame(level, Lift.PLAZA.row).revision());
            cancel.invoke(null, player, foreign);
            receive.invoke(null, player, snapshot(10, 3, 11, new Row(4, next), 16, carry), ack);
            assertTrue(MovingTriangleViews.movement(level, region).ready());
            receive.invoke(null, player, snapshot(10, 3, 11, new Row(4, next), 17, carry), ack);
            assertEquals(after.add(carry), player.position());
            assertEquals(new Ack(10, 3, 17), acknowledgements.getLast());

            // Also hold an otherwise healthy watch whose previous lift receipt is already applied.
            cancel.invoke(null, player, new Cancellation(10, 3, 11, 18, 19));
            assertFalse(MovingTriangleViews.movement(level, region).ready());
            receive.invoke(null, player, snapshot(10, 3, 12, new Row(5, next), 19, carry), ack);
            assertEquals(after.add(carry), player.position());
            reset.invoke(null, player, new Baseline(snapshot(10, 3, 12, new Row(5, next), 0, Vec3.ZERO), 18, 19));
            assertEquals(5, RilgarLiftClient.frame(level, Lift.PLAZA.row).revision());
            assertEquals(2, acknowledgements.size());

            var replacement = (LocalPlayer) factory.invoke(null, level);
            replacement.setPos(before);
            respawn.invoke(null, new ClientPlayerNetworkEvent.Clone(null, (LocalPlayer) player, replacement, null));
            assertFalse(MovingTriangleViews.movement(level, region).ready());
            receive.invoke(null, replacement, snapshot(10, 3, 13, new Row(5, next), 0, Vec3.ZERO), ack);
            assertNull(RilgarLiftClient.frame(level, Lift.PLAZA.row));
            receive.invoke(null, replacement, snapshot(10, 4, 13, new Row(5, next), 0, Vec3.ZERO), ack);
            assertEquals(5, RilgarLiftClient.frame(level, Lift.PLAZA.row).revision());
            receive.invoke(null, replacement, snapshot(10, 4, 14, new Row(6, next), 20, carry), ack);
            assertEquals(before.add(carry), replacement.position());
            assertEquals(new Ack(10, 4, 20), acknowledgements.getLast());
        } finally {
            RilgarLiftClient.attach(level, List.of());
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    private static List<Definition> definitions(TriangleMesh baked, Route plaza, State home) throws Exception {
        var face = new TriangleMesh.Triangle(new Vec3(-2, 0, -2), new Vec3(0, 0, 2), new Vec3(2, 0, -2));
        var ctor = Definition.class.getDeclaredConstructor(Route.class, List.class, State.class, TriangleMesh.class);
        ctor.setAccessible(true);
        var definitions = new ArrayList<Definition>();
        for (var lift : Lift.values()) {
            var route = lift == Lift.PLAZA ? plaza : new Route(lift, 500 + lift.ordinal() * 50,
                    260, 78.3f, 100, 0, 0);
            definitions.add(ctor.newInstance(route, List.of(face), home, baked));
        }
        return definitions;
    }

    private static Snapshot snapshot(long generation, long watch, long update, Row plaza, long sequence, Vec3 carry) {
        var home = new Row(0, State.initial(0, 0));
        return new Snapshot(generation, watch, update, List.of(home, plaza, home), sequence, carry);
    }
}
