package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLiftRoutes;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.presentation.level.NovalisPlatformClient;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankCapability.Action;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankClock.Profile;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankInput;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankMotion;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryNetwork;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformRoute;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksRoute;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStoneEntity;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStoneSupport;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.Test;

class TriangleClientMovementTest {
    @Test
    void aridiaFactoryDeckKeepsTheExactCarryPoseThroughTrackingAndDismount() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        field(Level.class, "dimension").set(level, AridiaLevel.KEY);
        level.collisionChunksReady = true;
        var player = player(level);
        var route = AridiaLiftRoutes.byPlacement(565);
        var upper = route.stops().getLast();
        var penultimate = route.stops().getFirst().lerp(upper, 47.0 / 48);
        var previous = penultimate.add(0, -5.5 / route.travelTicks(), 0);

        var deck = platform(level, route, previous);
        level.trackedDeck = deck;
        player.setPos(penultimate);
        deck.alignLocalRider(penultimate, penultimate.subtract(previous));

        var tracker = new VecDeltaCodec();
        tracker.setBase(previous);
        Vec3 rounded = tracker.decode(tracker.encodeX(penultimate), tracker.encodeY(penultimate),
                tracker.encodeZ(penultimate));
        assertTrue(penultimate.y - rounded.y > 1E-5, "The native tracked cap is below the accepted cap");
        deck.lerpTo(rounded.x, rounded.y, rounded.z, 0, 0, 3);
        deck.tick();
        deck.tick();
        Vec3 a = upper.add(1, 0, -2), b = upper.add(1, 0, 2);
        Vec3 c = upper.add(3, 0, 2), d = upper.add(3, 0, -2);
        Vec3 e = upper.add(-1, 2.05, -2), f = upper.add(-1, 2.05, 2);
        Vec3 g = upper.add(1, 2.05, 2), h = upper.add(1, 2.05, -2);
        var shaft = new TriangleMesh(List.of(new TriangleMesh.Triangle(a, b, c), new TriangleMesh.Triangle(a, c, d),
                new TriangleMesh.Triangle(e, f, g), new TriangleMesh.Triangle(e, g, h)));
        LevelTriangleMeshes.register(level, shaft);
        try {
            player.move(MoverType.SELF, new Vec3(.2, -.08, 0));
            Vec3 predicted = player.position();
            assertTrue(player.onGround());

            deck.alignLocalRider(penultimate, Vec3.ZERO);
            player.setPos(penultimate);
            var startBody = player.getBoundingBox();
            // Replay the old rounded packet against the exact cap with baked geometry in the swept region.
            Vec3 roundedWalk = new Vec3(penultimate.x + .2, rounded.y, penultimate.z);
            player.move(MoverType.PLAYER, roundedWalk.subtract(penultimate));
            assertTrue(TriangleMovement.rejectsEndpoint(player, startBody, roundedWalk));

            player.setPos(penultimate);
            player.move(MoverType.PLAYER, predicted.subtract(penultimate));
            assertFalse(TriangleMovement.rejectsEndpoint(player, startBody, predicted),
                    "The local walk packet crossed the exact native cap: " + predicted);
            assertEquals(penultimate.y, predicted.y);

            deck.alignLocalRider(upper, upper.subtract(penultimate));
            player.setPos(upper.add(.8, 0, 0));
            player.move(MoverType.SELF, new Vec3(.6, -.08, 0));
            assertEquals(upper.x + 1.4, player.getX(), 1E-9);
            assertEquals(upper.y, player.getY(), 1E-9);
            assertFalse(route.deck(upper).intersects(player.getBoundingBox().move(0, -.01, 0)));
            assertTrue(TriangleMovement.supported(shaft, player.getBoundingBox()));
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    @Test
    void legacyCarryRetiresInOrderWithMissingOrReplacedDeckAndConveyor() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        field(Level.class, "dimension").set(level, AridiaLevel.KEY);
        var player = player(level);
        var route = AridiaLiftRoutes.byPlacement(565);
        Vec3 upper = route.stops().getLast();
        Vec3 previous = upper.add(0, -.125, 0);
        Vec3 step = upper.subtract(previous);
        var originalDeck = platform(level, route, previous);
        var replacement = platform(level, route, previous);
        var legacy = new PlatformCarryFrames();
        var applyCarry = NovalisPlatformClient.class.getDeclaredMethod("applyAcceptedCarry",
                Player.class, PlatformCarryNetwork.Carry.class);
        applyCarry.setAccessible(true);
        var publishPose = NovalisPlatformEntity.class.getDeclaredMethod("publishAcceptedPose",
                Vec3.class, Vec3.class, List.class);
        publishPose.setAccessible(true);
        LevelTriangleMeshes.register(level, new TriangleMesh(List.of()));
        try {
            player.setPos(previous);
            long missing = legacy.add(step);
            assertEquals(upper, player.position().add(legacy.offset()), "Pre-ACK input rebases to the accepted pose");
            var applied = (PlatformCarryNetwork.Ack) applyCarry.invoke(null, player,
                    new PlatformCarryNetwork.Carry(originalDeck.getId(), missing, upper, step));
            legacy.acknowledge(applied.sequence());
            assertEquals(upper, player.position());
            assertEquals(Vec3.ZERO, legacy.offset());

            // An absolute vanilla correction supplies its own baseline; an old receipt cannot consume the next one.
            long corrected = legacy.add(step);
            legacy.retireForVanillaTeleport(scope -> false);
            player.setPos(previous);
            level.trackedDeck = replacement;
            long replaced = legacy.add(step);
            legacy.acknowledge(corrected);
            assertEquals(step, legacy.offset());
            applied = (PlatformCarryNetwork.Ack) applyCarry.invoke(null, player,
                    new PlatformCarryNetwork.Carry(originalDeck.getId(), replaced, upper, step));
            legacy.acknowledge(applied.sequence());
            assertEquals(previous, replacement.position(), "An old entity ID cannot align the replacement");
            assertEquals(upper, player.position());
            assertEquals(Vec3.ZERO, legacy.offset());

            // The replacement's regular tracked state restores the exact deck without moving the player twice.
            publishPose.invoke(originalDeck, upper, step, List.of());
            replacement.getEntityData().assignValues(originalDeck.getEntityData().getNonDefaultValues());
            assertEquals(upper, replacement.position());
            assertEquals(upper.y, replacement.getBoundingBox().maxY);
            assertEquals(upper, player.position());

            long live = legacy.add(step.reverse());
            applied = (PlatformCarryNetwork.Ack) applyCarry.invoke(null, player,
                    new PlatformCarryNetwork.Carry(replacement.getId(), live, previous, step.reverse()));
            legacy.acknowledge(applied.sequence());
            assertEquals(previous, player.position());
            assertEquals(previous, replacement.position());

            Vec3 beltStep = new Vec3(.125, 0, 0);
            long conveyor = legacy.add(beltStep);
            applied = (PlatformCarryNetwork.Ack) applyCarry.invoke(null, player,
                    new PlatformCarryNetwork.Carry(PlatformCarryNetwork.GROUND_FLOW, conveyor, Vec3.ZERO, beltStep));
            legacy.acknowledge(applied.sequence());
            assertEquals(previous.add(beltStep), player.position());
            assertEquals(previous, replacement.position());
            assertEquals(Vec3.ZERO, legacy.offset());
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    private static NovalisPlatformEntity platform(ProbeLevel level, PlatformRoute route, Vec3 top) throws Exception {
        var create = NovalisPlatformEntity.class.getDeclaredMethod("create", Level.class, PlatformRoute.class, Vec3.class);
        create.setAccessible(true);
        return (NovalisPlatformEntity) create.invoke(null, level, route, top);
    }

    @Test
    void onlyAcceptedWaterworksCarryOwnsLocalWaterAndProfileReplacementRetiresIt() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        field(Level.class, "dimension").set(level, NovalisLevel.LEVEL);
        var player = player(level);
        var feet = new Vec3(1, 0, 1);
        player.setPos(feet);
        field(Entity.class, "onGround").setBoolean(player, true);
        var mesh = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                new Vec3(0, 0, 0), new Vec3(0, 0, 8), new Vec3(8, 0, 0))));
        var collision = new Rac1StaticCollision.Result(mesh, List.of(4), List.of(), List.of(),
                Optional.empty(), "", new Rac1StaticCollision.Census(0, 0, 1, 0, 0, 0, Map.of(4, 1)), 1, 1);
        var route = new WaterworksRoute(List.of(List.of(feet, feet.add(3, 0, 0))));
        var apply = NovalisPlatformClient.class.getDeclaredMethod("applyAcceptedCarry",
                Player.class, PlatformCarryNetwork.Carry.class);
        apply.setAccessible(true);
        WaterworksSlide.attach(level, collision, route);
        try {
            assertFalse(WaterworksSlide.suppressBasinContact(player), "Local route alone confers no ownership");
            var delta = new Vec3(.125, 0, 0);
            var generic = new PlatformCarryNetwork.Carry(PlatformCarryNetwork.GROUND_FLOW, 1, feet.add(delta), delta);
            assertEquals(new PlatformCarryNetwork.Ack(1), apply.invoke(null, player, generic));
            assertEquals(feet.add(delta), player.position());
            assertFalse(WaterworksSlide.suppressBasinContact(player), "Ordinary ground carry owns no swim state");

            var active = new PlatformCarryNetwork.Carry(PlatformCarryNetwork.WATERWORKS_FLOW, 2, feet.add(delta.scale(2)), delta);
            assertEquals(new PlatformCarryNetwork.Ack(2), apply.invoke(null, player, active));
            assertTrue(WaterworksSlide.suppressBasinContact(player));
            player.tickCount++;
            assertTrue(WaterworksSlide.suppressBasinContact(player));
            player.tickCount++;
            assertFalse(WaterworksSlide.suppressBasinContact(player), "The last receipt expired");

            assertEquals(new PlatformCarryNetwork.Ack(3), apply.invoke(null, player, new PlatformCarryNetwork.Carry(
                    PlatformCarryNetwork.WATERWORKS_FLOW, 3, player.position().add(delta), delta)));
            assertTrue(WaterworksSlide.suppressBasinContact(player));
            var corrected = player.position().add(delta);
            assertEquals(new PlatformCarryNetwork.Ack(4), apply.invoke(null, player, new PlatformCarryNetwork.Carry(
                    PlatformCarryNetwork.WATERWORKS_CORRECTION, 4, corrected, delta)));
            assertEquals(corrected, player.position());
            assertFalse(WaterworksSlide.suppressBasinContact(player), "A clipped correction retires the fresh receipt");

            assertEquals(new PlatformCarryNetwork.Ack(5), apply.invoke(null, player, new PlatformCarryNetwork.Carry(
                    PlatformCarryNetwork.WATERWORKS_FLOW, 5, player.position().add(delta), delta)));
            assertTrue(WaterworksSlide.suppressBasinContact(player));
            WaterworksSlide.attach(level, collision, route);
            assertFalse(WaterworksSlide.suppressBasinContact(player), "A replacement binding does not inherit receipts");
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    @Test
    void transformedLocalPlayerPredictsRampAndThinWallWithoutClientStartup() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        var player = player(level);
        player.setPos(1.5, .9, 2);

        Vec3 a = new Vec3(0, 0, 0), b = new Vec3(6, 3, 0), c = new Vec3(6, 3, 5), d = new Vec3(0, 0, 5);
        Vec3 e = new Vec3(3, 0, 0), f = new Vec3(3, 0, 5), g = new Vec3(3, 5, 5), h = new Vec3(3, 5, 0);
        var mesh = new TriangleMesh(List.of(new TriangleMesh.Triangle(a, b, c), new TriangleMesh.Triangle(a, c, d),
                new TriangleMesh.Triangle(e, f, g), new TriangleMesh.Triangle(e, g, h)));
        assertTrue(level.isClientSide && player.isLocalPlayer());
        LevelTriangleMeshes.register(level, mesh);
        try {
            player.move(MoverType.SELF, new Vec3(.4, -.08, .3));
            assertEquals(1.9, player.getX(), 1e-6);
            assertEquals(1.1, player.getY(), 1e-6);
            assertEquals(.4, player.lastAutoJumpX, 1e-6);
            assertTrue(player.onGround());

            player.move(MoverType.SELF, new Vec3(.45, -.08, 0));
            player.move(MoverType.SELF, new Vec3(.45, -.08, 0));
            assertEquals(3 - player.getBbWidth() * .5, player.getX(), 1e-6);
            assertEquals(.35, player.lastAutoJumpX, 1e-6);
            assertTrue(player.horizontalCollision);
            assertFalse(mesh.overlaps(player.getBoundingBox()));
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
        assertTrue(LevelTriangleMeshes.get(level).isEmpty());
    }

    @Test
    void acceptedMovingTrianglesSupportOrdinaryMoveAndLeaveTheBakedShaftSolid() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        level.collisionChunksReady = true;
        var player = player(level);
        player.setPos(-.75, .6, 2);
        Vec3 a = new Vec3(0, .5, 0), b = new Vec3(0, .5, 4), c = new Vec3(4, .5, 0), d = new Vec3(4, .5, 4);
        Vec3 e = new Vec3(3, 0, 0), f = new Vec3(3, 0, 4), g = new Vec3(3, 5, 0), h = new Vec3(3, 5, 4);
        var dockA = new Vec3(-2, .5, 0);
        var dockB = new Vec3(-2, .5, 4);
        var baked = new TriangleMesh(List.of(new TriangleMesh.Triangle(e, f, g), new TriangleMesh.Triangle(g, f, h),
                new TriangleMesh.Triangle(dockA, dockB, a), new TriangleMesh.Triangle(a, dockB, b)));
        var geometry = new TriangleMesh(List.of(new TriangleMesh.Triangle(a, b, c), new TriangleMesh.Triangle(c, b, d)));
        var id = new MovingTriangleViews.Identity(1324, 1, 2);
        var deckBounds = new AABB(a, d);
        var surface = new AtomicReference<>(new MovingTriangleViews.Surface(id, deckBounds, geometry));
        LevelTriangleMeshes.register(level, baked);
        MovingTriangleViews.attach(level, () -> List.of(surface.get()));
        try {
            player.move(MoverType.SELF, new Vec3(0, -.2, 0));
            assertEquals(.5, player.getY(), 1e-6);
            assertTrue(player.onGround());
            player.move(MoverType.SELF, new Vec3(1.75, -.01, 0));
            assertEquals(1, player.getX(), 1e-6);
            assertTrue(player.onGround());
            assertFalse(TriangleMovement.supported(baked, player.getBoundingBox()));
            player.move(MoverType.SELF, new Vec3(3, -.01, 0));
            assertEquals(3 - player.getBbWidth() * .5, player.getX(), 1e-6);
            player.move(MoverType.SELF, new Vec3(-3.45, -.01, 0));
            assertEquals(-.75, player.getX(), 1e-6);
            assertTrue(player.onGround());
            assertFalse(TriangleMovement.supported(geometry, player.getBoundingBox()));
            player.move(MoverType.SELF, new Vec3(1.75, -.01, 0));
            var ray = new ClipContext(new Vec3(1, 2, 2), new Vec3(1, 0, 2),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
            assertEquals(id, MovingTriangleViews.ray(level, ray.getFrom(), ray.getTo()).orElseThrow().mover());
            assertEquals(.5, TriangleRays.clipAccepted(level, ray).orElseThrow().getLocation().y, 1e-6);
            surface.set(new MovingTriangleViews.Surface(id, deckBounds, null));
            Vec3 before = player.position();
            player.move(MoverType.SELF, new Vec3(-.2, -.1, 0));
            assertEquals(before, player.position());
            assertTrue(TriangleRays.clipAccepted(level, ray).isEmpty());
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    @Test
    void clankObservationUsesAcceptedDeckInsteadOfDistantBakedFloor() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        level.collisionChunksReady = true;
        var player = clankProbe(level);
        player.setPos(2, 4.1, 2);

        var deck = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                new Vec3(0, 4, 0), new Vec3(0, 4, 8), new Vec3(8, 4, 0))));
        var baked = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                new Vec3(0, 0, 0), new Vec3(0, 0, 8), new Vec3(8, 0, 0))));
        var id = new MovingTriangleViews.Identity(1324, 1, 2);
        var bounds = new AABB(0, 4, 0, 8, 4, 8);
        var surface = new AtomicReference<>(new MovingTriangleViews.Surface(id, bounds, deck));
        LevelTriangleMeshes.register(level, baked);
        MovingTriangleViews.attach(level, () -> surface.get() == null ? List.of() : List.of(surface.get()));
        try {
            player.move(MoverType.SELF, new Vec3(0, -.2, 0));
            assertTrue(player.onGround());
            assertEquals(4, player.getY(), 1e-6);
            assertFalse(TriangleMovement.supported(baked, player.getBoundingBox()));
            var accepted = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            assertTrue(accepted.compatible());
            assertTrue(accepted.grounded());
            assertEquals(0, accepted.groundDistance());
            assertFalse(accepted.forwardBlocked());

            surface.set(new MovingTriangleViews.Surface(id, bounds, null));
            var unavailable = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            assertFalse(unavailable.compatible());
            assertFalse(unavailable.grounded());
            assertTrue(unavailable.forwardBlocked());

            surface.set(null);
            var retired = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            assertTrue(retired.compatible());
            assertFalse(retired.grounded());
            assertEquals(4, retired.groundDistance(), 1e-6);
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    @Test
    void ordinaryJumpOnTrackedWaterworksStoneDoesNotStartGlide() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        level.collisionChunksReady = true;
        var player = clankProbe(level);
        player.setPos(1.5, 4.1, 2);

        var home = new Vec3(2, 7, 2);
        var acceptedPose = home.add(0, -3, 0);
        int row = WaterworksStones.ROWS.getFirst();
        var create = WaterworksStoneEntity.class.getDeclaredMethod("create", Level.class, int.class, Vec3.class);
        create.setAccessible(true);
        level.trackedStone = (WaterworksStoneEntity) create.invoke(null, level, row, acceptedPose);
        var top = new WaterworksStoneSupport(List.of(new TriangleMesh.Triangle(
                new Vec3(-2, .005, -2), new Vec3(0, .005, 2), new Vec3(0, .005, -2))));
        WaterworksStones.attach(level, new WaterworksStones.Script(home,
                List.of(new WaterworksStones.Stone(row, home, 0))), Map.of(row, top));
        var baked = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                new Vec3(0, 0, 0), new Vec3(0, 0, 8), new Vec3(8, 0, 0))));
        LevelTriangleMeshes.register(level, baked);
        try {
            player.move(MoverType.SELF, new Vec3(0, -.2, 0));
            assertTrue(player.onGround());
            assertEquals(4.005, player.getY(), 1e-6);
            assertFalse(TriangleMovement.supported(baked, player.getBoundingBox()));
            var feet = player.position();

            var heli = new Rac1ClankEquipment(true, true, false, true, Rac1ClankEquipment.Module.HELI);
            var motion = new Rac1ClankMotion(Profile.ORIGINAL_60);
            var glideHold = new Rac1ClankInput.GlideHold();
            var jump = Rac1ClankInput.digital(true, true, false, false, false, false, false, 0);
            var onStone = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            assertTrue(onStone.compatible());
            assertTrue(onStone.grounded());
            assertEquals(0, onStone.groundDistance());
            assertFalse(motion.eligibleGlideHold(heli, onStone), "The tracked stone excludes this tick from Glide entry");
            motion.input(jump, glideHold.sample(0, jump.jumpHeld() && motion.eligibleGlideHold(heli, onStone), false));
            assertFalse(motion.step(heli, onStone).controlled(), "Fresh Jump must stay with vanilla");
            motion.input(jump, glideHold.sample(1, jump.jumpHeld() && motion.eligibleGlideHold(heli, onStone), false));
            assertFalse(motion.step(heli, onStone).controlled(), "Held Jump on the top must not start glide");

            level.block = Shapes.create(new AABB(1, player.getBoundingBox().maxY + .05, 1, 2, 8, 3));
            var up = new Vec3(0, .42, 0);
            player.move(MoverType.SELF, up);
            assertEquals(feet.y + .05, player.getY(), 1e-6, "Vanilla ceiling still clips takeoff");
            level.block = null;
            player.setPos(feet);
            player.move(MoverType.SELF, up);
            assertEquals(feet.y + up.y, player.getY(), 1e-6);
            assertFalse(player.onGround());

            player.setPos(2.6, feet.y, feet.z); // Inside the legacy cap, beyond the exact triangle.
            var offStone = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            assertFalse(offStone.grounded());
            assertEquals(feet.y, offStone.groundDistance(), 1e-6);
            for (int tick = 2; tick < 4; tick++) {
                var openAir = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
                motion.input(jump, glideHold.sample(tick,
                        jump.jumpHeld() && motion.eligibleGlideHold(heli, openAir), false));
                for (int substep = 0; substep < 3; substep++) {
                    assertFalse(motion.step(heli, openAir).controlled(), "The first two open-air ticks stay with vanilla");
                }
            }
            var thirdOpenAirTick = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            motion.input(jump, glideHold.sample(4,
                    jump.jumpHeld() && motion.eligibleGlideHold(heli, thirdOpenAirTick), false));
            assertEquals(Action.GLIDE, motion.step(heli, thirdOpenAirTick).action(),
                    "The held key starts Glide on the third eligible open-air tick");

            player.setPos(feet);
            level.collisionChunksReady = false;
            assertFalse(Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO).grounded());
            level.collisionChunksReady = true;
            level.trackedStone = null;
            assertFalse(Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO).grounded());

            player.setPos(feet.x, 0, feet.z);
            assertTrue(Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO).grounded());
            player.setPos(feet);
            level.block = Shapes.create(new AABB(1, 4, 1, 2, feet.y, 3));
            assertTrue(Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO).grounded());
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    private static ProbePlayer clankProbe(ProbeLevel level) throws Exception {
        var player = player(level);
        field(Entity.class, "forgeFluidTypeHeight").set(player, new Object2DoubleOpenHashMap<>());
        field(Entity.class, "firstTick").setBoolean(player, true);
        field(LivingEntity.class, "activeEffects").set(player, Map.of());
        return player;
    }

    private static ProbePlayer player(ProbeLevel level) throws Exception {
        var player = allocate(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "type").set(player, EntityType.PLAYER);
        field(Entity.class, "dimensions").set(player, EntityType.PLAYER.getDimensions());
        field(Entity.class, "position").set(player, Vec3.ZERO);
        field(Entity.class, "blockPosition").set(player, BlockPos.ZERO);
        field(Entity.class, "chunkPosition").set(player, ChunkPos.ZERO);
        field(Entity.class, "stuckSpeedMultiplier").set(player, Vec3.ZERO);
        field(Entity.class, "mainSupportingBlockPos").set(player, Optional.empty());
        field(Entity.class, "passengers").set(player, com.google.common.collect.ImmutableList.of());
        field(Player.class, "abilities").set(player, new Abilities());
        player.input = new Input();
        player.setLevelCallback(EntityInLevelCallback.NULL);
        player.setDeltaMovement(Vec3.ZERO);
        return player;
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

    // Stub only the world services; use the transformed LocalPlayer -> Entity move and pose bounds.
    private static final class ProbeLevel extends ClientLevel {
        private static final WorldBorder BORDER = new WorldBorder();
        private boolean collisionChunksReady;
        private WaterworksStoneEntity trackedStone;
        private NovalisPlatformEntity trackedDeck;
        private VoxelShape block;

        private ProbeLevel() {
            super(null, null, null, null, 0, 0, null, null, false, 0);
        }

        @Override public WorldBorder getWorldBorder() { return BORDER; }
        @Override public boolean hasChunk(int x, int z) { return collisionChunksReady; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return collisionChunksReady ? this : null; }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public ProfilerFiller getProfiler() { return InactiveProfiler.INSTANCE; }
        @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.defaultBlockState(); }
        @Override public FluidState getFluidState(BlockPos pos) { return Fluids.EMPTY.defaultFluidState(); }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB bounds) {
            return trackedDeck != null && trackedDeck.getBoundingBox().intersects(bounds.inflate(1E-7))
                    ? List.of(Shapes.create(trackedDeck.getBoundingBox())) : List.of();
        }
        @Override public Entity getEntity(int id) {
            return trackedDeck != null && trackedDeck.getId() == id ? trackedDeck : null;
        }
        @Override public Iterable<VoxelShape> getBlockCollisions(Entity entity, AABB bounds) {
            return block != null && block.bounds().intersects(bounds) ? List.of(block) : List.of();
        }
        @Override public <T extends Entity> List<T> getEntitiesOfClass(Class<T> type, AABB bounds, Predicate<? super T> filter) {
            if (!type.isInstance(trackedStone) || !trackedStone.getBoundingBox().intersects(bounds)) return List.of();
            T entity = type.cast(trackedStone);
            return filter.test(entity) ? List.of(entity) : List.of();
        }
        @Override public Optional<BlockPos> findSupportingBlock(Entity entity, AABB bounds) { return Optional.empty(); }
        @Override public Stream<BlockState> getBlockStatesIfLoaded(AABB bounds) { return Stream.empty(); }
    }

    private static final class ProbePlayer extends LocalPlayer {
        private float lastAutoJumpX;

        private ProbePlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override public float maxUpStep() { return .6F; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean onClimbable() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isAutoSpinAttack() { return false; }
        @Override public boolean isOnFire() { return false; }
        @Override protected void tryCheckInsideBlocks() {}
        @Override protected void checkFallDamage(double dy, boolean onGround, BlockState state, BlockPos pos) {}
        @Override protected float getBlockSpeedFactor() { return 1; }
        @Override protected MovementEmission getMovementEmission() { return MovementEmission.NONE; }
        @Override protected void updateAutoJump(float x, float z) { lastAutoJumpX = x; }
    }
}
