package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.KerwanTowerMedia;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankInput;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankMovementWire;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Channel;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Grip;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Input;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.MovingFrame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Phase;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.ShimmyFrame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.ShimmyInput;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia.Prepared;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpTraversal;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryNetwork;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanTowerPreview;
import com.github.giannigr.racmc.presentation.level.NovalisPlatformClient;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Rac1LedgeTraversalTest {
    private static final ResourceKey<Level> IMPORT = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.parse("racmc:test_original_ledge"));
    private static final Vec3 APPROACH = new Vec3(-.38, 64.55, .50);
    private static final String DIGEST = "b".repeat(64);

    @ParameterizedTest
    @ValueSource(strings = {"unequipped", "tap", "hold", "release", "delayed", "obstructed", "facingAway", "openAir"})
    @SuppressWarnings("unchecked")
    void defaultOriginalLoadArbitratesWallKickAndLedgeGripThenShimmiesAndClimbs(String scenario) throws Exception {
        var server = allocate(DedicatedServer.class);
        field(MinecraftServer.class, "serverThread").set(server, Thread.currentThread());
        var level = allocate(ProbeLevel.class);
        field(Level.class, "dimension").set(level, IMPORT);
        field(ServerLevel.class, "server").set(level, server);
        field(ServerLevel.class, "chunkSource").set(level, allocate(ProbeChunks.class));
        level.clock = new TickRateManager();

        var player = allocate(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "position").set(player, Vec3.ZERO);
        field(Entity.class, "blockPosition").set(player, BlockPos.ZERO);
        field(Entity.class, "chunkPosition").set(player, ChunkPos.ZERO);
        field(Entity.class, "uuid").set(player, new UUID(0, 1));
        field(Entity.class, "forgeFluidTypeHeight").set(player, new Object2DoubleOpenHashMap<>());
        player.setLevelCallback(EntityInLevelCallback.NULL);
        player.abilities = new Abilities();
        player.connection = allocate(ProbeConnection.class);
        var transport = (ProbeConnection) player.connection;
        transport.shimmy = true;
        transport.gripChannel = !scenario.equals("hold");
        player.setPos(APPROACH);
        player.setDeltaMovement(Vec3.ZERO);
        player.setYRot(-75); // Catch from an oblique approach.
        if (!scenario.equals("unequipped") && !scenario.equals("facingAway")) transport.equipHeli(player);

        var active = (Map<MinecraftServer, Map<ResourceKey<Level>, Prepared>>)
                field(NovalisCollisionWorld.class, "ACTIVE").get(null);
        try {
            NovalisCollisionWorld.loaded(new LevelEvent.Load(level));
            WallJumpTraversal.before(new PlayerTickEvent.Pre(player));
            assertFalse(Rac1LedgeTraversal.travel(player, false));
            assertNull(transport.frame, "Unadmitted native movement does not start a ledge session");
            assertNull(transport.wallFrame, "Unadmitted native movement does not start a wall session");

            var collision = shelf();
            var profile = new OriginalCollisionProfile(IMPORT, 1,
                    new OriginalCollisionProfile.Footprint(-1, 0, -1, 0, 0, 128),
                    Set.of(DIGEST), lease -> collision);
            var identity = new NovalisCollisionIdentity(profile.version(), DIGEST);
            var admitted = Map.of(IMPORT, new Prepared(profile, identity, collision, null));
            active.put(server, admitted);
            NovalisCollisionWorld.loaded(new LevelEvent.Load(level)); // The production Original load entry point.
            WallJumpTraversal.before(new PlayerTickEvent.Pre(player));
            assertFalse(Rac1LedgeTraversal.travel(player, false));
            assertEquals(Phase.IDLE, transport.frame.phase());
            assertEquals(Channel.SHIMMY, transport.channel);
            assertEquals(identity, transport.frame.geometry());

            if (scenario.equals("openAir")) {
                player.setPos(-3, 66.5, .5);
                player.setYRot(0);
                for (int i = 1; i <= 3; i++) {
                    level.tick++;
                    transport.clankTick(player, true);
                    assertEquals(i == 3, Rac1ClankRuntime.ownsTravel(player), "Deliberate Glide starts on tick three");
                }
                assertTrue(player.getY() < 66.5, "Glide used an actual accepted descent");
                level.tick++;
                transport.clankTick(player, false);
                assertTrue(Rac1ClankRuntime.graceDiagnostics(player).covers(), "An admitted release still grants landing grace");
                return;
            }

            player.setYRot(90);
            level.tick++;
            transport.wallInput(player, 0, false);
            level.nativeWall = new AABB(-.85, 64, -1, -.8, 69, 1);
            WallJumpTraversal.before(new PlayerTickEvent.Pre(player));
            assertFalse(WallJumpTraversal.hasContactPriority(player), "A player-made obstruction cannot supply wall contact");

            level.nativeWall = null;
            level.tick++;
            transport.wallInput(player, 1, false);
            WallJumpTraversal.before(new PlayerTickEvent.Pre(player));
            assertTrue(WallJumpTraversal.hasContactPriority(player), "The nearby tall baked face is in reach");
            transport.press(player, 0, false, false, false);
            Rac1LedgeTraversal.acceptedOrdinary(player, new Vec3(0, -.01, 0));
            assertFalse(Rac1LedgeTraversal.hasGrip(player));

            level.tick++;
            transport.wallInput(player, 2, true);
            transport.clankTick(player, true);
            assertFalse(Rac1ClankRuntime.ownsTravel(player), "Glide must yield to the kick");
            WallJumpTraversal.before(new PlayerTickEvent.Pre(player));
            assertTrue(WallJumpTraversal.ownsTravel(player), "Fresh Jump must authorize the baked-face kick");
            assertFalse(Rac1LedgeTraversal.travel(player, true));
            assertFalse(Rac1LedgeTraversal.ownsPacket(player));
            active.remove(server);
            assertFalse(WallJumpTraversal.ownsTravel(player), "The old baked mesh cannot outlive exact admission");
            active.put(server, admitted);

            player.setYRot(scenario.equals("facingAway") ? 0 : -90);
            int serial = 1;
            for (; serial <= 25 && !Rac1LedgeTraversal.hasGrip(player); serial++) {
                level.tick++;
                boolean jump = scenario.equals("hold") || scenario.equals("release") && serial < 4;
                transport.wallInput(player, serial + 2, jump);
                if (!scenario.equals("delayed") || serial >= 8) {
                    transport.press(player, serial, jump, false, false);
                }
                transport.clankTick(player, jump);
                assertFalse(Rac1ClankRuntime.ownsTravel(player), "Glide must yield to the wall arc");
                WallJumpTraversal.before(new PlayerTickEvent.Pre(player));
                if (scenario.equals("facingAway") && !WallJumpTraversal.ownsTravel(player)) break;
                assertTrue(WallJumpTraversal.ownsTravel(player), "The accepted arc must reach the shelf");
                assertFalse(Rac1LedgeTraversal.travel(player, true));
            }
            if (scenario.equals("facingAway")) {
                assertFalse(Rac1LedgeTraversal.hasGrip(player));
                assertFalse(WallJumpTraversal.ownsTravel(player), "An ineligible ledge must not extend the wall arc");
                assertEquals(Phase.IDLE, transport.frame.phase());
                return;
            }
            assertTrue(Rac1LedgeTraversal.hasGrip(player), "Only the accepted wall move can establish this grip");
            assertTrue(WallJumpTraversal.handedOffThisTick(player));
            assertEquals(Phase.IDLE, transport.frame.phase(), "Observation alone has not yet applied a HOLD");
            assertNull(transport.grip, "A catch observed in an ordinary wall move cannot publish a grip on its own");
            var handoff = player.position();
            assertFalse(Rac1LedgeTraversal.travel(player, true));
            assertEquals(handoff, player.position(), "Same-tick travel cannot pull a second time");

            if (scenario.equals("obstructed")) {
                // A body obstruction introduced after the grip must stop the first pull.
                level.nativeWall = player.getBoundingBox();
                level.tick++;
                transport.press(player, serial, false, false, false);
                WallJumpTraversal.before(new PlayerTickEvent.Pre(player));
                assertFalse(Rac1LedgeTraversal.travel(player, false));
                assertFalse(Rac1LedgeTraversal.hasGrip(player));
                assertEquals(Phase.IDLE, transport.frame.phase(), "An obstructed grip must never publish HOLD");
                assertNull(transport.grip);
                return;
            }
            // After accepting the grip, looking across the wall must not turn A/D into forward/back.
            player.setYRot(0);
            boolean hold = scenario.equals("hold");
            advance(level, player, transport, serial++, hold, false, false);
            assertEquals(Phase.HOLD, transport.frame.phase(), "The grip survived to the first applied HOLD");
            if (transport.gripChannel) {
                assertEquals(0x20, transport.grip.sequence());
                assertEquals(transport.frame, transport.grip.base());
                assertEquals(67.4, transport.grip.lip().y, 1e-8);
            } else {
                assertNull(transport.grip, "Unsupported peers still received their existing HOLD");
            }
            for (int i = 0; i < 5; i++) advance(level, player, transport, serial++, hold, false, false);
            assertEquals(Phase.HOLD, transport.frame.phase());
            if (transport.gripChannel) assertEquals(0x21, transport.grip.sequence());
            var center = player.position();

            player.setYRot(90); // The accepted grip keeps ownership even when looking at the tall wall.
            for (int i = 0; i < 4; i++) advance(level, player, transport, serial++, false, true, false);
            var afterLeft = player.position();
            assertTrue(afterLeft.z < center.z - .1, "A did not traverse the admitted lip");
            assertEquals(center.y, afterLeft.y, 1e-8);
            assertEquals(center.x, afterLeft.x, 1e-8);
            assertEquals(serial - 1, transport.frame.acknowledged());
            assertEquals(afterLeft, transport.frame.feet());
            assertTrue(Rac1LedgeTraversal.ownsPacket(player));
            if (transport.gripChannel) assertEquals(0x24, transport.grip.sequence());

            for (int i = 0; i < 4; i++) advance(level, player, transport, serial++, false, false, true);
            var afterRight = player.position();
            assertTrue(afterRight.z > afterLeft.z + .1, "D did not reverse along the admitted lip");
            assertEquals(afterRight, transport.frame.feet());
            assertTrue(Rac1LedgeTraversal.ownsPacket(player));
            if (transport.gripChannel) assertEquals(0x25, transport.grip.sequence());

            // Obstruct the right lookahead without touching the actual body or current lip.
            var body = player.getBoundingBox();
            level.nativeWall = new AABB(body.minX, body.minY + .15, body.maxZ + .12,
                    body.maxX, body.minY + .45, body.maxZ + .15);
            advance(level, player, transport, serial++, false, false, true);
            assertEquals(0, afterRight.distanceTo(player.position()), 1e-8);
            if (transport.gripChannel) assertEquals(0x21, transport.grip.sequence(), "Blocked stride stays in hang");
            level.nativeWall = null;

            var pending = new MovingTriangleViews.Surface(new MovingTriangleViews.Identity(1, 1, 1),
                    player.getBoundingBox(), null);
            Supplier<List<MovingTriangleViews.Surface>> view = () -> List.of(pending);
            MovingTriangleViews.attach(level, view);
            try {
                assertFalse(Rac1LedgeTraversal.ownsPacket(player), "An unavailable moving view was treated as clear");
            } finally {
                MovingTriangleViews.detach(level, view);
            }

            for (int i = 0; i < 26 && transport.frame.phase() == Phase.HOLD; i++) {
                advance(level, player, transport, serial++, i == 0, false, false);
                assertNull(transport.grip, "Climb owns this frame, including before landing");
            }
            assertEquals(Phase.RELEASE, transport.frame.phase());
            assertTrue(transport.frame.onGround(), "Climb did not land on the baked top");
            assertEquals(67.4, transport.frame.feet().y, 1e-8);
            assertFalse(Rac1LedgeTraversal.hasGrip(player));

            active.remove(server);
            assertFalse(Rac1LedgeTraversal.ownsPacket(player), "Revoked admission kept packet authority");
        } finally {
            active.remove(server);
            Rac1ClankRuntime.invalidate(player);
            transport.clearEquipment(player);
            WallJumpTraversal.invalidate(player);
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    private static void advance(ProbeLevel level, ProbePlayer player, ProbeConnection transport, int serial,
                                boolean jump, boolean left, boolean right) throws ReflectiveOperationException {
        level.tick++;
        transport.press(player, serial, jump, left, right);
        transport.wallInput(player, serial + 2, jump);
        transport.clankTick(player, jump);
        assertFalse(Rac1ClankRuntime.ownsTravel(player), "Glide must yield to the grip");
        WallJumpTraversal.before(new PlayerTickEvent.Pre(player));
        assertFalse(WallJumpTraversal.ownsTravel(player), "Wall travel must yield to the existing grip");
        assertTrue(Rac1LedgeTraversal.travel(player, false), "Ledge travel did not run at input " + serial);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @SuppressWarnings("unchecked")
    void bakedGrabUsesItsOriginalProofForEitherPeer(boolean movingPeer) throws Exception {
        var server = allocate(DedicatedServer.class);
        field(MinecraftServer.class, "serverThread").set(server, Thread.currentThread());
        var level = allocate(ProbeLevel.class);
        field(Level.class, "dimension").set(level, KerwanLevel.LEVEL);
        field(ServerLevel.class, "server").set(level, server);
        field(ServerLevel.class, "chunkSource").set(level, allocate(ProbeChunks.class));
        level.clock = new TickRateManager();
        level.entitiesLoaded = true;
        var player = fixturePlayer(level);
        var transport = (ProbeConnection) player.connection;
        transport.shimmy = true;
        transport.moving = movingPeer;
        player.setPos(-.38, 66.32, 2.12);
        player.setYRot(-90);
        var shelf = shelf();
        var mesh = new TriangleMesh(IntStream.range(0, 6).mapToObj(shelf.mesh()::triangle).toList());
        var collision = new Rac1StaticCollision.Result(mesh, List.of(31, 31, 31, 31, 31, 31), List.of(), List.of(),
                shelf.solidBounds(), DIGEST, shelf.census(), 6, .75);
        var profile = new OriginalCollisionProfile(KerwanLevel.LEVEL, 1,
                new OriginalCollisionProfile.Footprint(-1, 0, -1, 0, 0, 128), Set.of(DIGEST), lease -> collision);
        var prepared = new Prepared(profile, new NovalisCollisionIdentity(profile.version(), DIGEST), collision, null);
        var active = (Map<MinecraftServer, Map<ResourceKey<Level>, Prepared>>)
                field(NovalisCollisionWorld.class, "ACTIVE").get(null);
        try {
            active.put(server, Map.of(KerwanLevel.LEVEL, prepared));
            prepared.attach(level);
            assertTrue(Rac1LedgeTraversal.enroll(level, mesh, prepared.identity(), null, unused -> false,
                    new Rac1LedgeTraversal.MovingOwner(unused -> true, unused -> true, (owner, stamp) -> true)));
            var actual = new Vec3(0, -.01, 0);
            var ground = Rac1LedgeProbe.ground(player, prepared, player.position(), 2);
            var sample = new Rac1LedgeProbe.Sample(2, 0, player.position(), actual, new Vec3(1, 0, 0),
                    ground, .3, 0, Rac1LedgeProbe.Airborne.FALLING);
            var baseline = Rac1LedgeProbe.findNative(player, sample, false).contact().geometry();
            assertEquals(baseline, Rac1LedgeProbe.findNative(player, sample, movingPeer).contact().geometry());
            level.entitiesLoaded = false;
            assertEquals(baseline, Rac1LedgeProbe.findNative(player, sample, movingPeer).contact().geometry());

            level.entitiesLoaded = true;
            level.occupant = fixturePlayer(level);
            level.occupant.setBoundingBox(new AABB(.02, 67.42, 2.08, .20, 67.55, 2.16));
            assertEquals(baseline, Rac1LedgeProbe.findNative(player, sample, movingPeer).contact().geometry());
            level.hardOccupant = true;
            assertEquals(Rac1LedgeProbe.Status.OBSTRUCTED, Rac1LedgeProbe.findNative(player, sample, movingPeer).status());
            level.hardOccupant = false;
            assertFalse(Rac1LedgeTraversal.travel(player, false));
            transport.press(player, 0, false, false, false);
            Rac1LedgeTraversal.acceptedOrdinary(player, actual);
            assertTrue(Rac1LedgeTraversal.hasGrip(player));

            var behind = new TestMover(level, shelf, "climb");
            behind.post(new Vec3(.22, -.2, 0));
            MovingTriangleViews.attach(level, behind);
            level.entitiesLoaded = false;
            assertEquals(baseline, Rac1LedgeProbe.findNative(player, sample, movingPeer).contact().geometry());
            level.entitiesLoaded = true;
            MovingTriangleViews.detach(level, behind);

            // This top is closer than the baked top but has no moving wall. It cannot borrow the baked wall.
            var raised = new TestMover(level, shelf, "climb");
            var stamp = raised.pose.stamp();
            var top = new TriangleMesh(List.of(mesh.triangle(4), mesh.triangle(5)));
            var hull = new Rac1MovingLedge.Hull(top, List.of(31, 31), new AABB(0, 67.4, -3, 4, 67.4, 3));
            raised.pose = new Rac1MovingLedge.Snapshot(level, hull, stamp, 0, null);
            raised.post(new Vec3(0, .08, 0));
            MovingTriangleViews.attach(level, raised);
            level.occupant = null;
            var mixed = Rac1LedgeProbe.findNative(player, sample, movingPeer);
            assertNull(mixed.contact());
            assertEquals(movingPeer ? Rac1LedgeProbe.Phase.WALL : Rac1LedgeProbe.Phase.TOP, mixed.phase());
            raised.available = false;
            assertEquals(Rac1LedgeProbe.Status.UNAVAILABLE, Rac1LedgeProbe.findNative(player, sample, movingPeer).status());
            raised.available = true;
            raised.post(Vec3.ZERO);
            assertEquals(Rac1LedgeProbe.Status.OBSTRUCTED, Rac1LedgeProbe.findNative(player, sample, movingPeer).status());
            raised.post(new Vec3(0, .08, 0));
            var wet = new Rac1MovingLedge.Hull(top, List.of(3, 3), hull.bounds());
            raised.pose = new Rac1MovingLedge.Snapshot(level, wet, raised.pose.stamp(), 0, null);
            assertEquals(movingPeer ? Rac1LedgeProbe.Status.REJECTED : Rac1LedgeProbe.Status.OBSTRUCTED,
                    Rac1LedgeProbe.findNative(player, sample, movingPeer).status());
        } finally {
            active.remove(server);
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"climb", "edit", "occupant", "missing", "unavailable", "replacement", "duplicate",
            "stale", "gap", "predecessor", "entityCoverage", "neighbor", "ownWall", "bodyMismatch",
            "timeout", "unapplied", "competing", "crouch", "staticPeer", "shimmyPeer", "production", "noFloor",
            "backface", "wetTop", "unloadedAtGrab", "editAtGrab", "occupantAtGrab", "otherHullAtGrab",
            "worldHullLower", "matchedHull", "worldHullHigher"})
    @SuppressWarnings("unchecked")
    void translatingGripUsesExactPostAndSeparatelySweptTravel(String scenario) throws Exception {
        var server = allocate(DedicatedServer.class);
        field(MinecraftServer.class, "serverThread").set(server, Thread.currentThread());
        var level = allocate(ProbeLevel.class);
        field(Level.class, "dimension").set(level, IMPORT);
        field(ServerLevel.class, "server").set(level, server);
        field(ServerLevel.class, "chunkSource").set(level, allocate(ProbeChunks.class));
        level.clock = new TickRateManager();

        level.entitiesLoaded = true;
        var player = fixturePlayer(level);
        var transport = (ProbeConnection) player.connection;
        transport.shimmy = !scenario.equals("staticPeer");
        transport.moving = !scenario.equals("shimmyPeer");
        transport.gripChannel = true;
        var approach = new Vec3(-.38, 66.32, 2.12);
        player.setPos(approach);
        player.setYRot(-90);

        var shelf = shelf();
        var floor = new TriangleMesh(List.of(shelf.mesh().triangle(0), shelf.mesh().triangle(1)).stream()
                .map(face -> scenario.equals("noFloor") ? translated(face, new Vec3(0, 0, -4)) : face).toList());
        var collision = new Rac1StaticCollision.Result(floor, List.of(31, 31), List.of(), List.of(),
                shelf.solidBounds(), DIGEST, shelf.census(), 2, .75);
        var profile = new OriginalCollisionProfile(IMPORT, 1,
                new OriginalCollisionProfile.Footprint(-1, 0, -1, 0, 0, 128),
                Set.of(DIGEST), lease -> collision);
        var identity = new NovalisCollisionIdentity(profile.version(), DIGEST);
        var prepared = new Prepared(profile, identity, collision, null);
        var active = (Map<MinecraftServer, Map<ResourceKey<Level>, Prepared>>)
                field(NovalisCollisionWorld.class, "ACTIVE").get(null);
        var moving = new TestMover(level, shelf, scenario);
        try {
            active.put(server, Map.of(IMPORT, prepared));
            prepared.attach(level);
            assertTrue(scenario.equals("production")
                    ? Rac1LedgeTraversal.enroll(level, floor, identity, null, unused -> false)
                    : Rac1LedgeTraversal.enroll(level, floor, identity, null, unused -> level.competing,
                            new Rac1LedgeTraversal.MovingOwner(unused -> true, unused -> true, (owner, stamp) -> true)));
            MovingTriangleViews.attach(level, moving);
            var expectedGrab = switch (scenario) {
                case "unloadedAtGrab" -> {
                    level.entitiesLoaded = false;
                    yield Rac1LedgeProbe.Status.UNAVAILABLE;
                }
                case "editAtGrab" -> {
                    level.editedBlock = new BlockPos(0, 67, 2);
                    yield Rac1LedgeProbe.Status.OBSTRUCTED;
                }
                case "occupantAtGrab" -> {
                    level.occupant = fixturePlayer(level);
                    level.occupant.setBoundingBox(new AABB(.02, 67.42, 2.08, .20, 67.55, 2.16));
                    yield Rac1LedgeProbe.Status.OBSTRUCTED;
                }
                case "otherHullAtGrab" -> {
                    var other = new TestMover(level, shelf, "climb");
                    other.post(new Vec3(0, .08, 0));
                    var solid = other.surface();
                    moving.extra = List.of(new MovingTriangleViews.Surface(solid.identity(), solid.bounds(), solid.mesh()));
                    yield Rac1LedgeProbe.Status.OBSTRUCTED;
                }
                case "worldHullLower", "matchedHull", "worldHullHigher" -> {
                    moving.post(new Vec3(0, .08, 0));
                    moving.worldHullOffsetY = switch (scenario) {
                        case "worldHullLower" -> -.08;
                        case "worldHullHigher" -> .08;
                        default -> 0;
                    };
                    yield scenario.equals("matchedHull") ? Rac1LedgeProbe.Status.CONTACT : Rac1LedgeProbe.Status.OBSTRUCTED;
                }
                default -> null;
            };
            assertFalse(Rac1LedgeTraversal.travel(player, false));
            transport.press(player, 0, false, false, false);
            Rac1LedgeTraversal.acceptedOrdinary(player, new Vec3(0, -.01, 0));
            if (expectedGrab != null) {
                var ground = Rac1LedgeProbe.ground(player, prepared, approach, 2);
                var sample = new Rac1LedgeProbe.Sample(2, 0, approach, new Vec3(0, -.01, 0), new Vec3(1, 0, 0),
                        ground, .3, 0, Rac1LedgeProbe.Airborne.FALLING);
                var result = Rac1LedgeProbe.findNative(player, sample, true);
                assertEquals(expectedGrab, result.status());
                assertEquals(expectedGrab == Rac1LedgeProbe.Status.CONTACT, Rac1LedgeTraversal.hasGrip(player));
                if (expectedGrab == Rac1LedgeProbe.Status.CONTACT) {
                    assertEquals(moving.pose.stamp(), result.contact().mover().stamp());
                    assertEquals(67.48, result.contact().geometry().top().hit().point().y, 1e-8);
                } else {
                    assertNull(result.contact());
                }
                return;
            }
            if (List.of("staticPeer", "shimmyPeer", "production", "noFloor", "backface", "wetTop").contains(scenario)) {
                assertFalse(Rac1LedgeTraversal.hasGrip(player));
                return;
            }
            assertTrue(Rac1LedgeTraversal.hasGrip(player));
            assertFalse(Rac1LedgeTraversal.travel(player, false));
            assertEquals(approach, player.position());
            assertEquals(Phase.IDLE, transport.frame.phase());

            var previous = moving.pose;
            level.tick++;
            transport.press(player, 1, false, false, false);
            assertTrue(Rac1LedgeTraversal.vetoMoverCarry(player, previous));
            assertFalse(Rac1LedgeTraversal.vetoMoverCarry(fixturePlayer(level), previous));
            moving.post(new Vec3(0, 0, .20));
            assertTrue(Rac1LedgeTraversal.travel(player, false));
            assertTrue(Rac1LedgeTraversal.ownsPacket(player));
            assertEquals(approach.z + .20, player.getZ(), 1e-8, "Follow happens before the pull");
            var first = player.position();
            var firstLip = transport.grip.lip();
            assertEquals(0x20, transport.grip.sequence());
            assertEquals(transport.movingFrame.pose(), transport.grip.pose());
            assertTrue(Rac1LedgeTraversal.travel(player, false));
            assertEquals(first, player.position(), "The same Post cannot be consumed twice");
            if (scenario.equals("climb")) checkMovingPlayback(level, moving, transport.movingFrame, approach);
            if (scenario.equals("unapplied")) {
                for (int i = 1; i <= Rac1LedgeNetwork.TIMEOUT + 1; i++) {
                    level.tick++;
                    moving.post(moving.pose.stamp().pivot());
                    Rac1LedgeTraversal.accept(player, new Input(transport.frame.epoch(), i + 1, false, false, false));
                    assertEquals(i <= Rac1LedgeNetwork.TIMEOUT, Rac1LedgeTraversal.travel(player, false));
                }
                assertFalse(Rac1LedgeTraversal.hasGrip(player));
                assertNull(transport.correction);
                return;
            }

            for (int serial = 2; serial <= 8; serial++) {
                level.tick++;
                moving.post(serial < 7 ? moving.pose.stamp().pivot() : Vec3.ZERO);
                transport.press(player, serial, false, false, false);
                assertTrue(Rac1LedgeTraversal.travel(player, false));
                if (serial >= 7) {
                    assertEquals(0x21, transport.grip.sequence(), "Follow with no lateral step must be neutral");
                    assertEquals(0, firstLip.distanceTo(transport.grip.lip()), 1e-8);
                }
            }
            assertEquals(approach.z, player.getZ(), 1e-8, "Dwell keeps local contact and reversal restores its world Z");
            var held = player.position();

            level.tick++;
            if (scenario.equals("crouch")) {
                Rac1LedgeTraversal.accept(player, new Input(transport.frame.epoch(), 9, false, true, false));
            } else if (!scenario.equals("timeout")) {
                transport.press(player, 9, false, false, false);
            }
            var before = moving.pose;
            var delta = switch (scenario) {
                case "climb", "crouch" -> Vec3.ZERO;
                case "ownWall" -> new Vec3(-.2, 0, 0);
                default -> new Vec3(0, 0, 1);
            };
            var thinObstruction = new AABB(held.x - .1, held.y + .2, held.z + .45,
                    held.x + .1, held.y + .8, held.z + .50);
            switch (scenario) {
                case "edit" -> level.nativeWall = thinObstruction;
                case "occupant" -> {
                    level.occupant = fixturePlayer(level);
                    level.occupant.setBoundingBox(thinObstruction);
                }
                case "neighbor" -> moving.extra = List.of(new MovingTriangleViews.Surface(
                        new MovingTriangleViews.Identity(91, 1, 1), thinObstruction,
                        new TriangleMesh(List.of(new Triangle(new Vec3(thinObstruction.minX, thinObstruction.minY, thinObstruction.minZ),
                                new Vec3(thinObstruction.maxX, thinObstruction.minY, thinObstruction.minZ),
                                new Vec3(thinObstruction.minX, thinObstruction.maxY, thinObstruction.minZ))))));
                case "missing" -> moving.visible = false;
                case "unavailable" -> moving.available = false;
                case "entityCoverage" -> level.entitiesLoaded = false;
                case "competing" -> level.competing = true;
                case "bodyMismatch" -> {
                    player.setPos(held.add(0, .01, 0));
                    held = player.position();
                }
                default -> {}
            }
            if (!scenario.equals("stale")) moving.post(delta);
            if (scenario.equals("duplicate")) moving.extra = List.of(moving.surface());
            if (List.of("replacement", "gap", "predecessor").contains(scenario)) {
                var accepted = moving.pose;
                var stamp = accepted.stamp();
                var key = stamp.key();
                moving.pose = new Rac1MovingLedge.Snapshot(level, accepted.hull(),
                        new Rac1MovingLedge.Stamp(scenario.equals("replacement")
                                ? new Rac1MovingLedge.Key(key.provider(), key.placement(), UUID.randomUUID()) : key,
                                scenario.equals("predecessor") ? stamp.revision() : stamp.revision() + 1, stamp.pivot()),
                        level.tick, scenario.equals("predecessor") ? stamp : before.stamp());
            }
            if (scenario.equals("timeout")) {
                for (int i = 0; i <= Rac1LedgeNetwork.TIMEOUT; i++) {
                    level.tick++;
                    moving.post(moving.pose.stamp().pivot());
                }
            }
            if (!scenario.equals("climb")) {
                assertFalse(Rac1LedgeTraversal.travel(player, false));
                assertEquals(held, player.position(), "A failed transition cannot move the held body");
                assertFalse(Rac1LedgeTraversal.hasGrip(player));
                assertFalse(Rac1LedgeTraversal.ownsPacket(player));
                assertEquals(Phase.IDLE, transport.frame.phase());
                assertNull(transport.grip);
                return;
            }

            assertTrue(Rac1LedgeTraversal.travel(player, false));
            for (int serial = 10; serial <= 14; serial++) {
                level.tick++;
                moving.post(moving.pose.stamp().pivot());
                transport.press(player, serial, false, true, false);
                assertTrue(Rac1LedgeTraversal.travel(player, false));
            }
            assertTrue(player.getZ() < held.z - .1, "The shimmy crosses the local coplanar wall seam");
            assertEquals(held.y, player.getY(), 1e-8);
            var arc = new ArrayList<Vec3>();
            for (int i = 0; i < 30 && transport.correction == null && transport.frame.phase() == Phase.HOLD; i++) {
                level.tick++;
                moving.post(new Vec3(0, 0, .002 * i));
                transport.press(player, i + 15, i == 0, false, false);
                assertTrue(Rac1LedgeTraversal.travel(player, false));
                arc.add(player.position());
            }
            assertNotNull(transport.correction, () -> "Climb arc did not land: " + arc);
            assertTrue(player.onGround());
            assertEquals(67.4, player.getY(), 1e-8);
            assertTrue(Rac1MovingLedge.supported(moving.pose, player.getBoundingBox()));
            assertFalse(Rac1LedgeTraversal.ownsPacket(player), "The correction has retired ledge packet ownership");
            assertFalse(Rac1LedgeTraversal.hasGrip(player));
            assertFalse(Rac1LedgeTraversal.travel(player, false), "Awaiting this correction cannot re-grab");
            level.tick++;
            assertFalse(Rac1LedgeTraversal.vetoMoverCarry(player, moving.pose), "The terminal pose is an ordinary rider");
            var carry = (PlatformMovement) (Object) transport;
            var correction = transport.correction;
            assertEquals(1, transport.corrections);
            assertEquals(Set.of(RelativeMovement.X_ROT, RelativeMovement.Y_ROT), correction.getRelativeArguments());
            assertEquals(0, correction.getXRot());
            assertEquals(0, correction.getYRot());
            assertFalse(carry.canCarryOnPlatform(), "No ordinary carry before the matching correction ACK");
            transport.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(correction.getId() - 1));
            assertFalse(carry.canCarryOnPlatform(), "A stale ACK cannot clear the pending position");
            var confirmed = new Vec3(correction.getX(), correction.getY(), correction.getZ());
            assertEquals(player.position(), confirmed);
            // A lost ACK triggers the native retry, whose new ID retires the first receipt.
            field(ServerGamePacketListenerImpl.class, "tickCount").setInt(transport, 21);
            var retry = ServerGamePacketListenerImpl.class.getDeclaredMethod("updateAwaitingTeleport");
            retry.setAccessible(true);
            assertEquals(true, retry.invoke(transport));
            assertEquals(2, transport.corrections);
            assertNotEquals(correction.getId(), transport.correction.getId());
            transport.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(correction.getId()));
            assertFalse(carry.canCarryOnPlatform());
            try (var client = queuedCarryClient(moving)) {
                var accepted = client.applyCorrection(transport.correction);
                assertEquals(confirmed, client.player().position());
                transport.handleAcceptTeleportPacket(accepted);
                assertTrue(carry.canCarryOnPlatform());
                var step = new Vec3(0, 0, .02);
                var platform = NovalisPlatformEntity.createTracked(level, 1, moving.pose.stamp().pivot());
                platform.stampLedgePose(moving.pose.stamp().revision());
                assertEquals(moving.pose.stamp().revision(), platform.trackedLedgeRevision());
                platform.publishAcceptedPose(platform.position().add(step), step, List.of(player));
                assertNotNull(transport.carry);
                var receipt = client.applyCarry(transport.carry);
                carry.acknowledgePlatformStep(receipt.sequence());
                assertEquals(confirmed.add(step), client.player().position(), "No client travel between the two receipts");
                assertEquals(player.position(), client.player().position(), "Carry rebases from the installed absolute feet");
                assertFalse(carry.hasPendingPlatformCarry());
            }
        } finally {
            active.remove(server);
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    private static void checkMovingPlayback(ProbeLevel level, TestMover moving, MovingFrame frame, Vec3 start)
            throws ReflectiveOperationException {
        var recipient = fixturePlayer(level);
        recipient.setPos(start);
        moving.visible = false;
        assertEquals(Rac1MovingLedge.Replay.PENDING, Rac1MovingLedge.replay(recipient, frame, false));
        moving.visible = true;
        assertEquals(Rac1MovingLedge.Replay.READY, Rac1MovingLedge.replay(recipient, frame, false));
        level.nativeWall = recipient.getBoundingBox();
        assertEquals(Rac1MovingLedge.Replay.BLOCKED, Rac1MovingLedge.replay(recipient, frame, false));
        assertEquals(start, recipient.position(), "Playback proof never installs either pose");
        level.nativeWall = null;
    }

    private static QueuedCarryClient queuedCarryClient(TestMover moving) throws ReflectiveOperationException {
        var world = allocate(MissingViewLevel.class);
        field(Level.class, "dimension").set(world, KerwanLevel.LEVEL);
        var hull = moving.pose.hull();
        var faces = IntStream.range(0, hull.mesh().size()).mapToObj(hull.mesh()::triangle).toList();
        var client = allocate(CarryRecipient.class);
        field(Entity.class, "level").set(client, world);
        field(Entity.class, "position").set(client, Vec3.ZERO);
        field(Entity.class, "blockPosition").set(client, BlockPos.ZERO);
        field(Entity.class, "chunkPosition").set(client, ChunkPos.ZERO);
        client.setLevelCallback(EntityInLevelCallback.NULL);
        KerwanTowerPreview.attach(world, List.of(new KerwanTowerMedia.Route(1, Vec3.ZERO, Vec3.ZERO, faces,
                hull.mesh(), hull.types(), hull.bounds(), 0, 0)));
        return new QueuedCarryClient(world, client);
    }

    private record QueuedCarryClient(MissingViewLevel world, CarryRecipient player) implements AutoCloseable {
        ServerboundAcceptTeleportationPacket applyCorrection(ClientboundPlayerPositionPacket absolute) {
            // This is the absolute XYZ installed by the cached vanilla handler before it emits its ACK.
            player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
            return new ServerboundAcceptTeleportationPacket(absolute.getId());
        }

        PlatformCarryNetwork.Ack applyCarry(PlatformCarryNetwork.Carry carry) throws ReflectiveOperationException {
            var apply = NovalisPlatformClient.class.getDeclaredMethod("applyAcceptedCarry",
                    net.minecraft.world.entity.player.Player.class, PlatformCarryNetwork.Carry.class);
            apply.setAccessible(true);
            var ack = (PlatformCarryNetwork.Ack) apply.invoke(null, player, carry);
            assertNotNull(ack);
            return ack;
        }

        @Override public void close() {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(world));
        }
    }

    private static final class MissingViewLevel extends ClientLevel {
        MissingViewLevel() { super(null, null, null, null, 0, 0, null, null, false, 0); }
        @Override public Entity getEntity(int id) { return null; }
    }

    private static final class CarryRecipient extends LocalPlayer {
        CarryRecipient() { super(null, null, null, null, null, false, false); }
        @Override public void setPos(double x, double y, double z) { setPosRaw(x, y, z); }
    }

    private static Triangle translated(Triangle face, Vec3 offset) {
        return new Triangle(face.a().add(offset), face.b().add(offset), face.c().add(offset));
    }

    private static ProbePlayer fixturePlayer(ProbeLevel level) throws ReflectiveOperationException {
        var player = allocate(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "position").set(player, Vec3.ZERO);
        field(Entity.class, "blockPosition").set(player, BlockPos.ZERO);
        field(Entity.class, "chunkPosition").set(player, ChunkPos.ZERO);
        field(Entity.class, "uuid").set(player, UUID.randomUUID());
        field(Entity.class, "forgeFluidTypeHeight").set(player, new Object2DoubleOpenHashMap<>());
        player.setLevelCallback(EntityInLevelCallback.NULL);
        player.abilities = new Abilities();
        var connection = allocate(ProbeConnection.class);
        connection.player = player;
        field(ServerGamePacketListenerImpl.class, "racmc$platformFrames").set(connection, new PlatformCarryFrames());
        player.connection = connection;
        player.setPos(Vec3.ZERO);
        player.setDeltaMovement(Vec3.ZERO);
        return player;
    }

    private static final class TestMover implements Supplier<List<MovingTriangleViews.Surface>> {
        Rac1MovingLedge.Snapshot pose;
        List<MovingTriangleViews.Surface> extra = List.of();
        boolean visible = true;
        boolean available = true;
        double worldHullOffsetY;

        TestMover(ProbeLevel level, Rac1StaticCollision.Result shelf, String scenario) {
            var face0 = shelf.mesh().triangle(4);
            var face1 = shelf.mesh().triangle(5);
            if (scenario.equals("backface")) {
                face0 = new Triangle(face0.a(), face0.c(), face0.b());
                face1 = new Triangle(face1.a(), face1.c(), face1.b());
            }
            int topType = scenario.equals("wetTop") ? 3 : 31;
            var mesh = new TriangleMesh(List.of(shelf.mesh().triangle(2), shelf.mesh().triangle(3), face0, face1));
            var hull = new Rac1MovingLedge.Hull(mesh, List.of(31, 31, topType, topType), new AABB(0, 64, -3, 4, 67.4, 3));
            var key = new Rac1MovingLedge.Key(ResourceLocation.parse("racmc:test_deck"), 1, UUID.randomUUID());
            pose = new Rac1MovingLedge.Snapshot(level, hull, new Rac1MovingLedge.Stamp(key, 0, Vec3.ZERO), level.tick, null);
        }

        void post(Vec3 pivot) {
            var prior = pose.stamp();
            long revision = prior.revision() + (prior.pivot().equals(pivot) ? 0 : 1);
            pose = new Rac1MovingLedge.Snapshot(pose.level(), pose.hull(),
                    new Rac1MovingLedge.Stamp(prior.key(), revision, pivot), pose.level().getGameTime(), prior);
        }

        MovingTriangleViews.Surface surface() {
            var pivot = pose.stamp().pivot().add(0, worldHullOffsetY, 0);
            var mesh = pose.hull().mesh();
            var world = available ? new TriangleMesh(IntStream.range(0, mesh.size())
                    .mapToObj(index -> translated(mesh.triangle(index), pivot)).toList()) : null;
            return new MovingTriangleViews.Surface(new MovingTriangleViews.Identity(1, 0, 0),
                    pose.placed().bounds(), world, pose);
        }

        @Override public List<MovingTriangleViews.Surface> get() {
            var result = new ArrayList<>(extra);
            if (visible) result.add(surface());
            return result;
        }
    }

    private static Rac1StaticCollision.Result shelf() {
        var a = new Vec3(0, 64, -3);
        var b = new Vec3(0, 64, 3);
        var c = a.add(0, 3.4, 0);
        var d = b.add(0, 3.4, 0);
        var west = a.add(-1.04, 0, 0);
        var westFar = b.add(-1.04, 0, 0);
        var westTop = west.add(0, 5, 0);
        var westFarTop = westFar.add(0, 5, 0);
        var mesh = new TriangleMesh(List.of(
                new Triangle(a.add(-6, 0, 0), b.add(-6, 0, 0), b), new Triangle(a.add(-6, 0, 0), b, a),
                new Triangle(a, b, d), new Triangle(a, d, c),
                new Triangle(c, d, d.add(4, 0, 0)), new Triangle(c, d.add(4, 0, 0), c.add(4, 0, 0)),
                new Triangle(west, westTop, westFarTop), new Triangle(west, westFarTop, westFar)));
        return new Rac1StaticCollision.Result(mesh, List.of(31, 31, 31, 31, 31, 31, 31, 31), List.of(), List.of(),
                Optional.of(new AABB(a.add(-6, 0, 0), new Vec3(4, westTop.y, b.z))), DIGEST,
                new Rac1StaticCollision.Census(0, 0, 8, 0, 0, 0, Map.of(31, 8)), 8, .75);
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        return type.cast(unsafe.getMethod("allocateInstance", Class.class)
                .invoke(field(unsafe, "theUnsafe").get(null), type));
    }

    // Stub world services and the transport; run actual enrollment, controls, probes and travel.
    private static final class ProbeLevel extends ServerLevel {
        private static final WorldBorder BORDER = new WorldBorder();
        long tick;
        TickRateManager clock;
        AABB nativeWall;
        ProbePlayer occupant;
        BlockPos editedBlock;
        boolean hardOccupant;
        boolean entitiesLoaded;
        boolean competing;

        ProbeLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false, null);
        }

        @Override public WorldBorder getWorldBorder() { return BORDER; }
        @Override public long getGameTime() { return tick; }
        @Override public TickRateManager tickRateManager() { return clock; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return this; }
        @Override public int getHeight() { return 256; }
        @Override public int getMinBuildHeight() { return 0; }
        @Override public BlockState getBlockState(BlockPos pos) {
            return (pos.equals(editedBlock) ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos pos) { return Fluids.EMPTY.defaultFluidState(); }
        @Override public boolean containsAnyLiquid(AABB bounds) { return false; }
        @Override public boolean noCollision(Entity entity, AABB bounds) {
            return nativeWall == null || !nativeWall.intersects(bounds);
        }
        @Override public boolean areEntitiesLoaded(long chunk) { return entitiesLoaded; }
        @Override public Iterable<VoxelShape> getBlockCollisions(Entity entity, AABB bounds) {
            return nativeWall != null && nativeWall.intersects(bounds) ? List.of(Shapes.create(nativeWall)) : List.of();
        }
        @Override public List<Entity> getEntities(Entity except, AABB bounds, Predicate<? super Entity> predicate) {
            return occupant != null && occupant != except && bounds.intersects(occupant.getBoundingBox())
                    && predicate.test(occupant) ? List.of(occupant) : List.of();
        }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB bounds) {
            return hardOccupant && occupant != null && bounds.intersects(occupant.getBoundingBox())
                    ? List.of(Shapes.create(occupant.getBoundingBox())) : List.of();
        }
    }

    private static final class ProbeChunks extends ServerChunkCache {
        ProbeChunks() { super(null, null, null, null, null, null, 0, 0, false, null, null, null); }
        @Override public boolean hasChunk(int x, int z) { return true; }
        @Override public void move(ServerPlayer player) {}
        @Override public void broadcastAndSend(Entity entity, Packet<?> packet) {}
    }

    private static final class ProbePlayer extends ServerPlayer {
        Abilities abilities;

        ProbePlayer() { super(null, null, null, null); }

        @Override public void setPos(double x, double y, double z) {
            setPosRaw(x, y, z);
            setBoundingBox(new AABB(x - .3, y, z - .3, x + .3, y + 1.8, z + .3));
        }

        @Override public void move(MoverType type, Vec3 delta) {
            var mesh = LevelTriangleMeshes.get(level()).orElseThrow();
            var path = TriangleMovement.resolve(mesh, getBoundingBox(), delta, List.of(), false, 0);
            setPos(position().add(path.displacement()));
            setOnGround(TriangleMovement.supported(mesh, getBoundingBox()));
        }

        @Override public boolean isAlive() { return true; }
        @Override public float getHealth() { return 20; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean isAutoSpinAttack() { return false; }
        @Override public boolean onClimbable() { return false; }
        @Override public boolean isDescending() { return false; }
        @Override public boolean hasEffect(Holder<MobEffect> effect) { return false; }
        @Override public Abilities getAbilities() { return abilities; }
        @Override public Pose getPose() { return Pose.STANDING; }
        @Override public ItemStack getMainHandItem() { return ItemStack.EMPTY; }
        @Override public float maxUpStep() { return .6f; }
        @Override protected void checkSupportingBlock(boolean onGround, Vec3 movement) {}
        @Override public void doCheckFallDamage(double x, double y, double z, boolean ground) {}
        @Override public void checkMovementStatistics(double x, double y, double z) {}
    }

    private static final class ProbeConnection extends ServerGamePacketListenerImpl implements Rac1ClankConnectionAccess {
        Frame frame;
        Channel channel;
        Object wallFrame;
        boolean shimmy;
        boolean moving;
        boolean gripChannel;
        Grip grip;
        ClientboundPlayerPositionPacket correction;
        MovingFrame movingFrame;
        PlatformCarryNetwork.Carry carry;
        int corrections;
        long clankSerial;
        long clankEpoch = -1;

        ProbeConnection() { super(null, null, null, null); }

        @Override public boolean hasChannel(CustomPacketPayload.Type<?> type) {
            if (type == MovingFrame.TYPE) return moving;
            if (type == Grip.TYPE) return gripChannel;
            return shimmy || type != ShimmyFrame.TYPE && type != ShimmyInput.TYPE;
        }
        @Override public boolean isAcceptingMessages() { return true; }
        @Override public boolean racmc$clankAwaitingTeleport() {
            try {
                return field(ServerGamePacketListenerImpl.class, "awaitingPositionFromClient").get(this) != null;
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        }
        public boolean hasPendingPlatformCarry() {
            try {
                var frames = (PlatformCarryFrames) field(ServerGamePacketListenerImpl.class, "racmc$platformFrames").get(this);
                return frames != null && frames.hasPending();
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        }
        @Override public void resetPosition() {}

        @Override public void send(Packet<?> packet) {
            if (packet instanceof ClientboundPlayerPositionPacket next) {
                correction = next;
                corrections++;
            }
            if (packet instanceof ClientboundCustomPayloadPacket custom) {
                switch (custom.payload()) {
                    case Frame update -> { frame = update; channel = Channel.BASE; grip = null; }
                    case ShimmyFrame update -> { frame = update.base(); channel = Channel.SHIMMY; grip = null; }
                    case MovingFrame update -> {
                        movingFrame = update;
                        frame = update.base();
                        channel = Channel.SHIMMY;
                        grip = null;
                    }
                    case Grip update -> {
                        assertEquals(frame, update.base(), "Send companion only after the exact owner frame");
                        assertEquals(channel, update.channel());
                        assertTrue(update.valid());
                        grip = update;
                    }
                    case PlatformCarryNetwork.Carry update -> carry = update;
                    default -> {
                        if (custom.payload().type().id().getPath().equals("wall_jump_owner_frame_v2")) {
                            wallFrame = custom.payload();
                        }
                    }
                }
            }
        }

        void equipHeli(ProbePlayer player) throws ReflectiveOperationException {
            var server = Class.forName("com.github.giannigr.racmc.gameplay.clank.Rac1ClankServer");
            var session = server.getDeclaredMethod("session", ServerPlayer.class);
            session.setAccessible(true);
            var state = session.invoke(null, player);
            var equip = state.getClass().getDeclaredMethod("testEquipment", Rac1ClankEquipment.Module.class);
            equip.setAccessible(true);
            equip.invoke(state, Rac1ClankEquipment.Module.HELI);
            clankEpoch = field(state.getClass(), "epoch").getLong(state);
        }

        void clearEquipment(ProbePlayer player) throws ReflectiveOperationException {
            var server = Class.forName("com.github.giannigr.racmc.gameplay.clank.Rac1ClankServer");
            ((Map<?, ?>) field(server, "SESSIONS").get(null)).remove(player.getUUID());
        }

        void clankTick(ProbePlayer player, boolean jump) {
            if (clankEpoch < 0) return;
            Rac1ClankRuntime.input(player, new Rac1ClankMovementWire.Input(clankEpoch, ++clankSerial,
                    Rac1ClankInput.digital(jump, jump, false, false, false, false, false, player.getYRot())));
            Rac1ClankRuntime.stepTick(player);
        }

        void wallInput(ProbePlayer player, long serial, boolean jump) throws ReflectiveOperationException {
            // Wall payloads are package-private; feed the same server handler as the channel.
            var epoch = wallFrame.getClass().getDeclaredMethod("epoch");
            epoch.setAccessible(true);
            var inputType = Class.forName(
                    "com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpNetwork$Input");
            var create = inputType.getDeclaredConstructor(long.class, long.class, boolean.class, boolean.class);
            create.setAccessible(true);
            var accept = WallJumpTraversal.class.getDeclaredMethod("accept", ServerPlayer.class, inputType);
            accept.setAccessible(true);
            accept.invoke(null, player, create.newInstance(epoch.invoke(wallFrame), serial, jump, true));
        }

        void press(ProbePlayer player, int serial, boolean jump, boolean left, boolean right) {
            var base = new Input(frame.epoch(), serial, jump, false, false);
            long heldTick = frame.phase() == Phase.HOLD ? frame.tick() : -1;
            switch (channel.encode(base, heldTick, false, left, right)) {
                case Input input -> Rac1LedgeTraversal.accept(player, input);
                case ShimmyInput input -> Rac1LedgeTraversal.accept(player, input);
                default -> throw new AssertionError("Unexpected client controls");
            }
        }
    }
}
