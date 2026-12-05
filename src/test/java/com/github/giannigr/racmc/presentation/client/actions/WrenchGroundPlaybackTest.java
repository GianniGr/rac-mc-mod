package com.github.giannigr.racmc.presentation.client.actions;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.actions.WrenchGroundNetwork.Snapshot;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundSwing;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WrenchGroundPlaybackTest {
    private static final UUID ACTOR = new UUID(0, 3);

    @Test void contiguousHandoffPresentsOnceThenHoldsAcceptedBThroughStall() throws Exception {
        try (var client = new ClientClock()) {
            client.accept(100, snapshot(100, WrenchGroundSwing.A, 24));
            client.tick(100);
            client.accept(100, snapshot(101, WrenchGroundSwing.B, 2));
            client.assertPose(1, WrenchGroundSwing.A, 24); // Buffered before this frame's client tick.
            client.tick(101);
            client.assertPose(0, WrenchGroundSwing.A, 24);
            client.assertPose(.5F, WrenchGroundSwing.B, .5);
            client.assertPose(1, WrenchGroundSwing.B, 2);
            client.assertPose(.5F, WrenchGroundSwing.B, .5); // Another draw caller cannot consume the blend.
            for (int tick = 102; tick <= 106; tick++) {
                client.tick(tick);
                client.assertPose(0, WrenchGroundSwing.B, 2);
                client.assertPose(.75F, WrenchGroundSwing.B, 2);
            }
            client.tick(107);
            assertNull(client.frame(0));
        }
    }

    @Test void delayedReceiptUsesLocalTickAndSameStepDoesNotRewind() throws Exception {
        try (var client = new ClientClock()) {
            client.accept(203, snapshot(200, WrenchGroundSwing.A, 9));
            client.assertPose(0, WrenchGroundSwing.A, 9); // Late observer has no previous frame.
            client.accept(203, snapshot(201, WrenchGroundSwing.A, 12));
            client.tick(204);
            client.assertPose(0, WrenchGroundSwing.A, 9);
            client.assertPose(.5F, WrenchGroundSwing.A, 10.5);
            client.tick(205);
            client.assertPose(0, WrenchGroundSwing.A, 12);
            client.assertPose(1, WrenchGroundSwing.A, 12);
            client.tick(204); // A game-time correction cannot reschedule the segment.
            client.assertPose(0, WrenchGroundSwing.A, 12);
            client.accept(205, snapshot(202, null, 0));
            client.accept(205, snapshot(201, WrenchGroundSwing.A, 12)); // Terminal cannot reopen.
            assertNull(client.frame(0));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void expiryWithoutRenderingSurvivesRollbackAndKeepsPacketOrdering(boolean owner) throws Exception {
        try (var client = new ClientClock(owner)) {
            client.accept(100, snapshot(100, WrenchGroundSwing.A, 24));
            client.tick(100);
            client.accept(101, snapshot(101, WrenchGroundSwing.B, 2));
            client.tick(101);
            client.assertPose(.5F, WrenchGroundSwing.B, .5);
            client.tick(106);
            client.assertPose(.5F, WrenchGroundSwing.B, 2);
            client.tick(140); // No draw on expiry; also past the old order-cache pruning threshold.
            client.tick(105);
            assertNull(client.frame(0));
            client.accept(105, snapshot(101, WrenchGroundSwing.B, 2)); // Duplicate.
            client.accept(105, snapshot(100, WrenchGroundSwing.A, 24)); // Older but within the receive gate.
            client.accept(105, snapshot(111, WrenchGroundSwing.B, 5)); // Newer but too far ahead.
            assertNull(client.frame(1));

            client.accept(105, snapshot(102, WrenchGroundSwing.B, 5));
            client.assertPose(0, WrenchGroundSwing.B, 5); // No interpolation from the expired B2.
            client.tick(106);
            client.assertPose(0, WrenchGroundSwing.B, 5);
            client.accept(106, snapshot(103, null, 0));
            client.tick(150);
            client.tick(107);
            client.accept(107, snapshot(104, WrenchGroundSwing.B, 8));
            assertNull(client.frame(1)); // A retired action stays terminal even after a large clock skip.
            client.accept(107, snapshot(105, 2, WrenchGroundSwing.A, 0));
            client.assertPose(1, WrenchGroundSwing.A, 0);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void expiryBetweenClientTicksSurvivesRollbackAndNewerPacketsCanResume(boolean owner) throws Exception {
        try (var client = new ClientClock(owner)) {
            client.accept(100, snapshot(100, WrenchGroundSwing.A, 24));
            client.tick(100);
            client.accept(101, snapshot(101, WrenchGroundSwing.B, 2));
            client.tick(101);
            client.assertPose(0, WrenchGroundSwing.A, 24);
            client.assertPose(.5F, WrenchGroundSwing.B, .5);
            client.assertPose(1, WrenchGroundSwing.B, 2);
            client.assertPose(.5F, WrenchGroundSwing.B, .5);
            client.tick(106);
            client.assertPose(.5F, WrenchGroundSwing.B, 2);

            client.clock.setGameTime(107); // Time-sync packet; no ClientTick.Post.
            assertNull(client.frame(0));
            assertNull(client.frame(1));
            client.clock.setGameTime(105);
            assertNull(client.frame(.5F));
            client.accept(105, snapshot(101, WrenchGroundSwing.B, 2));
            assertNull(client.frame(0));
            client.accept(105, snapshot(102, WrenchGroundSwing.B, 5));
            client.assertPose(0, WrenchGroundSwing.B, 5);
            client.assertPose(.5F, WrenchGroundSwing.B, 5);
            client.tick(106);
            client.assertPose(0, WrenchGroundSwing.B, 5);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sameStepGraceDoesNotGrowAfterAForwardThenBackwardClockCorrection(boolean owner) throws Exception {
        try (var client = new ClientClock(owner)) {
            client.accept(200, snapshot(200, WrenchGroundSwing.A, 9));
            client.tick(200);
            client.accept(201, snapshot(201, WrenchGroundSwing.A, 12));
            client.tick(201);
            client.assertPose(.5F, WrenchGroundSwing.A, 10.5);
            client.tick(205);
            client.assertPose(0, WrenchGroundSwing.A, 12);
            client.tick(202);
            client.assertPose(0, WrenchGroundSwing.A, 12);
            client.tick(202); // Local ticks finish the grace even if world time stops advancing.
            assertNull(client.frame(0));
            client.accept(202, snapshot(203, WrenchGroundSwing.A, 18));
            client.assertPose(0, WrenchGroundSwing.A, 18);
        }
    }

    @Test void initialReceiptStillRequiresServerTimeWithinFiveTicks() throws Exception {
        try (var client = new ClientClock()) {
            client.accept(100, snapshot(94, WrenchGroundSwing.A, 9));
            client.accept(100, snapshot(106, WrenchGroundSwing.A, 15));
            assertNull(client.frame(1));
            client.accept(100, snapshot(95, WrenchGroundSwing.A, 9));
            client.assertPose(1, WrenchGroundSwing.A, 9);
            client.assertPose(0, WrenchGroundSwing.A, 9);
            client.tick(100); // Drawing before the scheduled tick didn't spend the remaining grace.
            client.assertPose(0, WrenchGroundSwing.A, 9);
            client.tick(101);
            assertNull(client.frame(1));
            client.accept(101, snapshot(106, WrenchGroundSwing.A, 15));
            client.assertPose(1, WrenchGroundSwing.A, 15);
        }
    }

    @Test void replacingTheHandOrChangingWorldClearsThePose() throws Exception {
        try (var client = new ClientClock()) {
            client.accept(100, snapshot(100, WrenchGroundSwing.A, 24));
            client.tick(100);
            client.accept(101, snapshot(101, WrenchGroundSwing.B, 2));
            client.held = client.held.copy();
            client.tick(101);
            assertNull(client.frame(.5F));
            client.accept(101, snapshot(102, WrenchGroundSwing.B, 5));
            assertNull(client.frame(.5F)); // A newer packet cannot rebind the same action to a copied stack.
            WrenchGroundClient.setWorld(null);
            assertNull(client.frame(1));
            client.accept(100, snapshot(100, WrenchGroundSwing.A, 24));
            client.assertPose(1, WrenchGroundSwing.A, 24);
        }
    }

    private static Snapshot snapshot(long tick, WrenchGroundSwing swing, int age) {
        return snapshot(tick, 1, swing, age);
    }

    private static Snapshot snapshot(long tick, long action, WrenchGroundSwing swing, int age) {
        return new Snapshot(ResourceLocation.withDefaultNamespace("overworld"), ACTOR, 1, tick, action,
                swing, age, swing == WrenchGroundSwing.B ? 24 : 0, 0, 0, false);
    }

    /** Same clock/actor seam as T47: real frame selection without a renderer or client singleton. */
    private static final class ClientClock implements AutoCloseable {
        final ClientLevel.ClientLevelData clock = new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, false);
        final Player actor;
        final ProbeWorld world;
        final Inventory inventory;
        ItemStack held;

        ClientClock() throws Exception {
            this(false);
        }

        ClientClock(boolean owner) throws Exception {
            world = allocate(ProbeWorld.class);
            var data = Level.class.getDeclaredField("levelData");
            data.setAccessible(true);
            data.set(world, clock);
            var dimension = Level.class.getDeclaredField("dimension");
            dimension.setAccessible(true);
            dimension.set(world, Level.OVERWORLD);
            if (owner) {
                var local = allocate(ProbeOwner.class);
                local.client = this;
                actor = local;
            } else {
                var observerActor = allocate(ProbeActor.class);
                observerActor.client = this;
                actor = observerActor;
            }
            inventory = new Inventory(actor);
            held = new ItemStack(RacMcItems.OMNIWRENCH.get());
            world.actor = actor;
            WrenchGroundClient.setWorld(world);
        }

        void accept(long localTick, Snapshot snapshot) {
            clock.setGameTime(localTick);
            WrenchGroundClient.receive(world, snapshot);
        }

        void tick(long tick) {
            clock.setGameTime(tick);
            WrenchGroundClient.tick(world);
        }

        WrenchGroundClient.Frame frame(float partial) { return WrenchGroundClient.frame(actor, partial); }

        void assertPose(float partial, WrenchGroundSwing swing, double age) {
            var frame = frame(partial);
            assertNotNull(frame);
            assertEquals(swing, frame.swing());
            assertEquals(age, frame.age());
        }

        @Override public void close() { WrenchGroundClient.setWorld(null); }
    }

    private static final class ProbeWorld extends ClientLevel {
        Player actor;

        // Test allocation supplies just the clock and a tracked actor, without a Minecraft singleton.
        private ProbeWorld(LevelRenderer renderer) {
            super(null, null, null, null, 0, 0, null, renderer, false, 0);
        }

        @Override public Entity getEntity(int id) { return id == 1 ? actor : null; }
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var singleton = unsafe.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(singleton.get(null), type));
    }

    private static final class ProbeActor extends RemotePlayer {
        ClientClock client;

        private ProbeActor(ClientLevel level, GameProfile profile) { super(level, profile); }

        @Override public Level level() { return client.world; }
        @Override public UUID getUUID() { return ACTOR; }
        @Override public boolean isAlive() { return true; }
        @Override public HumanoidArm getMainArm() { return HumanoidArm.RIGHT; }
        @Override public ItemStack getMainHandItem() { return client.held; }
        @Override public Inventory getInventory() { return client.inventory; }
    }

    private static final class ProbeOwner extends LocalPlayer {
        ClientClock client;

        private ProbeOwner() { super(null, null, null, null, null, false, false); }

        @Override public Level level() { return client.world; }
        @Override public UUID getUUID() { return ACTOR; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean onGround() { return true; }
        @Override public HumanoidArm getMainArm() { return HumanoidArm.RIGHT; }
        @Override public ItemStack getMainHandItem() { return client.held; }
        @Override public Inventory getInventory() { return client.inventory; }
    }
}
