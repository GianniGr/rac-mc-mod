package com.github.giannigr.racmc.ship.travel;

import com.github.giannigr.racmc.kerwan.KerwanLevel;
import com.github.giannigr.racmc.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.NovalisRoomVisit;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatforms;
import com.github.giannigr.racmc.novalis.platform.PlatformCarryNetwork.Carry;
import com.github.giannigr.racmc.novalis.platform.PlatformMovement;
import com.github.giannigr.racmc.novalis.platform.PlatformRoute;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainBlock;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.ship.Rac1Ships;
import com.github.giannigr.racmc.ship.Rac1TravelShip;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.BlastOff;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Presentation;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Status;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Actual levels, dedicated travel handlers, native interaction, player NBT and seat lifecycle; no listening socket. */
@GameTestHolder("racmc_novalis_travel")
@PrefixGameTestTemplate(false)
public final class NovalisTravelGameTests {
    private static final String ANCHOR = "racmc:novalis_test_return";
    private static final GameProfile SAVED = new GameProfile(
            UUID.fromString("266b264b-a3c1-4efb-8b35-b84b3a5ab70c"), "NovalisVisitor");
    private static final GameProfile RIDER = new GameProfile(
            UUID.fromString("672c7e38-5023-4f4b-8e10-dc81262010a0"), "NovalisRider");
    private static final GameProfile KERWAN_VISITOR = new GameProfile(
            UUID.fromString("16043c82-d13b-4bb5-bef7-db0249a33af6"), "KerwanVisitor");
    private static final String RIDE_TAG = "racmc:novalis_platform_ride";
    private static final Vec3 UPPER_DECK = PlatformRoute.CRATER.stops().getFirst();
    private static final Vec3 LOWER_DECK = PlatformRoute.CRATER.stops().getLast();
    private static final Vec3 EXTERIOR_PAD = NovalisLevel.sourceToWorld(158.973312, 139.313293, 60).add(0, .1875, 0);
    private static final Vec3 GOLD_PAD = NovalisGoldRoom.PAD_POSITION.add(0, .125, 0);
    private static final Vec3 DEPARTURE_FLOOR = new Vec3(2, 65, 2);
    private static final TicketType<ChunkPos> FIXTURE_TICKET =
            TicketType.create("racmc_novalis_travel_fixture", Comparator.comparingLong(ChunkPos::toLong), 360);

    private NovalisTravelGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 340)
    public static void routeLifecycle(GameTestHelper h) {
        String stage = System.getProperty("racmc.novalisTravelStage", "check");
        if (stage.startsWith("kerwan")) {
            h.succeed();
            return;
        }
        ServerLevel overworld = h.getLevel();
        h.assertTrue(overworld.getServer().getLevel(NovalisLevel.LEVEL) != null, "Missing Novalis dimension");
        if (stage.startsWith("platform")) {
            platformLifecycle(h, overworld, stage);
            return;
        }
        if (stage.equals("read")) {
            ServerPlayer saved = login(overworld, SAVED);
            assertLinkedRoom(h, saved);
            Vec3 berth = berth(saved);
            use(h, saved, GOLD_PAD);
            h.assertTrue(saved.serverLevel().dimension().equals(NovalisLevel.LEVEL), "Restart lost pad partner");
            depart(h, saved);
            assertOverworld(h, saved, berth);
            logout(saved);
            h.succeed();
            return;
        }

        // GameTest places its structure at a randomized remote location, which is not guaranteed
        // to be entity-ticking. Keep the synthetic ships near the scratch world's spawn chunks.
        BlockPos first = new BlockPos(34, 65, 34);
        BlockPos second = first.offset(0, 0, 13);
        for (BlockPos stand : new BlockPos[]{first, second, first.offset(19, 0, 0)}) {
            var chunk = new ChunkPos(stand);
            overworld.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 2, chunk);
        }
        ServerPlayer pilot = login(overworld, stage.equals("write") ? SAVED : fresh("NovalisPilot"));
        ServerPlayer other = login(overworld, fresh("NovalisOther"));
        Rac1TravelShip ship = board(h, pilot, first);
        Rac1TravelShip secondShip = board(h, other, second);
        h.startSequence().thenWaitUntil(() -> {
            boolean ready = ship.routePose(pilot) != null && secondShip.routePose(other) != null;
            if (!ready) allowBackgroundChunkTime();
            h.assertTrue(ready, "Both Novalis pilots must be parked before the route test");
        }).thenExecute(() -> {
            rejectCanceledDismount(h, pilot, ship);
            denyBrowseRoute(h, pilot, ship);
            Status firstOffer = start(h, pilot, ship);
            if (stage.equals("write")) {
                h.runAfterDelay(ShipTravelNetwork.MIN_TRAVEL_TICKS + 3, () -> {
                    Status result = latest(pilot);
                    h.assertTrue(result != null && result.stage() == Stage.ARRIVED, "Restart writer did not arrive");
                    checkPad(h, pilot);
                    logout(pilot); // Writes native Dimension and ForgeData to playerdata.
                    logout(other);
                    h.succeed();
                });
                return;
            }
            Status secondOffer = start(h, other, secondShip);
            h.runAfterDelay(ShipTravelNetwork.MIN_TRAVEL_TICKS + 3, () -> {
                Status firstResult = latest(pilot);
                Status secondResult = latest(other);
                h.assertTrue(firstResult != null && secondResult != null, "Missing final ship status");
                boolean firstArrived = firstResult.stage() == Stage.ARRIVED;
                h.assertTrue(firstArrived ^ (secondResult.stage() == Stage.ARRIVED),
                        "A fixed landing must admit exactly one pilot at a time");
                ServerPlayer visitor = firstArrived ? pilot : other;
                ServerPlayer denied = firstArrived ? other : pilot;
                Rac1TravelShip stayed = firstArrived ? ship : secondShip;
                Status rejected = firstArrived ? secondResult : firstResult;
                h.assertTrue(rejected.failure() == Failure.ARRIVAL_BLOCKED && denied.isPassenger()
                                && !denied.getPersistentData().contains(ANCHOR),
                        "Blocked concurrent arrival detached its pilot or wrote an anchor");
                h.assertTrue(visitor.serverLevel().dimension().equals(NovalisLevel.LEVEL)
                                && visitor.position().distanceToSqr(NovalisLevel.WORLD_ORIGIN) < .001
                                && !visitor.isPassenger() && stayed.level() == overworld && !stayed.isVehicle(),
                        "Blast Off did not place the player at the Novalis landing with the ship left behind");
                h.assertTrue("novalis_landing".equals(context(visitor).getString("route")), "Wrong exterior visit phase");
                Status accepted = firstArrived ? firstOffer : secondOffer;
                replay(visitor, accepted);
                h.assertTrue(visitor.serverLevel().dimension().equals(NovalisLevel.LEVEL), "Stale Blast Off moved visitor");

                Vec3 berth = berth(visitor);
                checkPad(h, visitor);
                GameProfile profile = visitor.getGameProfile();
                logout(visitor);
                visitor = login(overworld, profile);
                assertLinkedRoom(h, visitor);
                blockPartnerAndRetry(h, visitor);
                BlockPos support = BlockPos.containing(berth.add(0, -.01, 0));
                var previous = overworld.getBlockState(support);
                overworld.setBlockAndUpdate(support, Blocks.AIR.defaultBlockState());
                depart(h, visitor);
                h.assertTrue(visitor.serverLevel().dimension().equals(NovalisLevel.LEVEL) && berth.equals(berth(visitor)),
                        "Blocked berth moved the player or lost the Overworld anchor");
                overworld.setBlockAndUpdate(support, previous);
                depart(h, visitor);
                assertOverworld(h, visitor, berth);
                logout(visitor);
                Rac1TravelShip deniedShip = firstArrived ? secondShip : ship;
                h.assertTrue(directArrival(h, denied, deniedShip) == NovalisRoomVisit.Result.OK,
                        "Could not stage death after a real ship arrival");
                denied.kill();
                ServerPlayer respawned = denied.server.getPlayerList().respawn(denied, false, Entity.RemovalReason.KILLED);
                h.assertTrue(respawned.serverLevel() == overworld && !respawned.getPersistentData().contains(ANCHOR),
                        "Death carried a ship expedition into the respawn");
                logout(respawned);
                legacyAndDeath(h, overworld, first.offset(19, 0, 0));
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 700)
    public static void kerwanLifecycle(GameTestHelper h) {
        var stage = System.getProperty("racmc.novalisTravelStage", "check");
        if (!stage.startsWith("kerwan")) {
            h.succeed();
            return;
        }
        ServerLevel overworld = h.getLevel();
        ServerLevel city = overworld.getServer().getLevel(KerwanLevel.LEVEL);
        h.assertTrue(city != null, "Missing production Kerwan dimension");
        ServerPlayer pilot = login(overworld, KERWAN_VISITOR);
        var arrivalChunks = travelHalo(pilot, KerwanLevel.ARRIVAL);
        if (stage.equals("kerwanRead")) {
            h.assertTrue(pilot.serverLevel() == city && "kerwan_landing".equals(context(pilot).getString("route")),
                    "Native save did not restore the Kerwan visit");
            h.startSequence().thenWaitUntil(() -> awaitTicketsClosed(h, city))
                    .thenExecute(() -> tryKerwanReturn(h, pilot, true));
            return;
        }

        BlockPos port = stage.equals("kerwanWrite") ? new BlockPos(514, 65, 514) : new BlockPos(34, 65, 34);
        ChunkPos portChunk = new ChunkPos(port);
        overworld.getChunkSource().addRegionTicket(FIXTURE_TICKET, portChunk, 2, portChunk);
        AABB fixtureDeck = new AABB(port).inflate(7, 1, 7);
        h.startSequence().thenWaitUntil(() -> {
            boolean ready = NovalisTerrainSupport.requiredChunks(fixtureDeck).stream()
                    .allMatch(chunk -> overworld.getChunkSource().getChunkNow(chunk.x, chunk.z) != null);
            if (!ready) allowBackgroundChunkTime();
            h.assertTrue(ready, "The fixture's remote ship berth is still loading");
        }).thenExecute(() -> sailToKerwan(h, pilot, city, port, stage, arrivalChunks));
    }

    private static void sailToKerwan(GameTestHelper h, ServerPlayer pilot, ServerLevel city, BlockPos port,
                                     String stage, Set<ChunkPos> arrivalChunks) {
        var overworld = h.getLevel();
        Rac1TravelShip ship = board(h, pilot, port);
        h.startSequence().thenWaitUntil(() -> {
            if (ship.routePose(pilot) == null) allowBackgroundChunkTime();
            h.assertTrue(ship.routePose(pilot) != null, "Kerwan pilot did not finish boarding a parked ship");
        }).thenExecute(() -> {
            h.assertTrue(arrivalChunks.stream().anyMatch(pos -> city.getChunkSource().getChunkNow(pos.x, pos.z) == null),
                    "The first offer must run with a cold native arrival");
            Probe abandoned = probeKerwan(pilot, ship);
            assertTickets(h, city, arrivalChunks);
            h.assertTrue(latest(pilot) == null, "Cold probe prepared synchronously");
            ShipTravelServer.handle(pilot, connection(pilot),
                    new Presentation(abandoned.seat(), abandoned.route(), abandoned.requestId(),
                            ShipTravelNetwork.NO_OFFER, false));
            assertTickets(h, city, Set.of());

            var offered = new Status[1];
            h.startSequence().thenExecuteAfter(1, () -> {
                        probeKerwan(pilot, ship);
                        assertTickets(h, city, arrivalChunks);
                    })
                    .thenWaitUntil(() -> {
                        if (offered[0] == null) offered[0] = latest(pilot);
                        if (offered[0] == null) allowBackgroundChunkTime();
                        h.assertTrue(offered[0] != null && offered[0].stage() == Stage.AVAILABLE,
                                "Kerwan did not offer the prepared arrival: " + offered[0]);
                    }).thenExecute(() -> {
                        h.assertTrue(arrivalChunks.stream().allMatch(pos -> city.areEntitiesLoaded(pos.toLong())),
                                "Offer did not await entity readiness");
                        replay(pilot, offered[0]);
                        Status accepted = latest(pilot);
                        h.assertTrue(accepted != null && accepted.stage() == Stage.ACCEPTED,
                                "Kerwan Blast Off denied: " + accepted);
                        ShipTravelServer.handle(pilot, connection(pilot),
                                new Presentation(accepted.seat(), accepted.route(), accepted.requestId(),
                                        accepted.offerId(), true));
                    }).thenExecuteAfter(ShipTravelNetwork.MIN_TRAVEL_TICKS + 3, () -> {
                        Status arrived = latest(pilot);
                        h.assertTrue(arrived != null && arrived.stage() == Stage.ARRIVED && pilot.serverLevel() == city
                                        && pilot.position().equals(KerwanLevel.ARRIVAL) && !pilot.isPassenger()
                                        && ship.level() == overworld && !ship.isVehicle(),
                                "Did not arrive at the exact supported Kerwan pose: " + arrived + " / " + pilot.position());
                        assertTickets(h, city, Set.of());
                        h.assertTrue("kerwan_landing".equals(context(pilot).getString("route")),
                                "Incorrect saved Kerwan route or a missing berth");
                        if (stage.equals("kerwanWrite")) {
                            overworld.setBlockAndUpdate(BlockPos.containing(berth(pilot)), Blocks.GLASS.defaultBlockState());
                            logout(pilot);
                            h.succeed();
                            return;
                        }
                        checkKerwanTerrain(h, pilot);
                    });
        });
    }

    private static void checkKerwanTerrain(GameTestHelper h, ServerPlayer pilot) {
        var city = pilot.serverLevel();
        Set<ChunkPos> chunks = new HashSet<>();
        for (int x = -2; x <= 1; x++) {
            for (int z = -3; z <= 0; z++) {
                var chunk = new ChunkPos(x, z);
                chunks.add(chunk);
                city.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 0, chunk);
            }
        }
        h.startSequence().thenWaitUntil(() -> {
            boolean ready = chunks.stream().allMatch(pos -> city.getChunkSource().getChunkNow(pos.x, pos.z) != null);
            if (!ready) allowBackgroundChunkTime();
            h.assertTrue(ready, "Kerwan traversal fixture chunks are still loading");
        }).thenExecute(() -> {
            List<Vec3> route = List.of(KerwanLevel.ARRIVAL, new Vec3(.5, 65, -17.5),
                    new Vec3(.5, 64.25, -20.5), new Vec3(.5, 62.75, -23.5), new Vec3(.5, 61.5, -28.5),
                    new Vec3(-1.5, 61.5, -32.5), new Vec3(.5, 61.5, -28.5), new Vec3(-9.5, 61, -28.5),
                    new Vec3(-15.5, 60.25, -29.5), new Vec3(-18.5, 60.25, -30.5),
                    new Vec3(-20.5, 60.5, -30.5), new Vec3(-23.5, 60.75, -30.5), new Vec3(-28.5, 60.25, -30.5));
            walkKerwan(h, pilot, route);
            walkKerwan(h, pilot, route.reversed());
            walkKerwan(h, pilot, List.of(KerwanLevel.ARRIVAL, KerwanLevel.DEPARTURE));
            for (var mode : new ClipContext.Block[]{ClipContext.Block.COLLIDER, ClipContext.Block.OUTLINE,
                    ClipContext.Block.VISUAL}) {
                var gate = city.clip(new ClipContext(new Vec3(.5, 66, -4.5), new Vec3(4.5, 66, -4.5),
                        mode, ClipContext.Fluid.NONE, pilot));
                var arch = city.clip(new ClipContext(new Vec3(.5, 66, -4.5), new Vec3(.5, 72, -4.5),
                        mode, ClipContext.Fluid.NONE, pilot));
                var gap = city.clip(new ClipContext(new Vec3(.5, 67, 13), new Vec3(.5, 57, 13),
                        mode, ClipContext.Fluid.NONE, pilot));
                var cutoff = city.clip(new ClipContext(new Vec3(-28.5, 61.75, -30.5), new Vec3(-31, 61.75, -30.5),
                        mode, ClipContext.Fluid.NONE, pilot));
                h.assertTrue(gate.getType() == HitResult.Type.BLOCK && gate.getLocation().x == 3,
                        "Covered gate jamb missing from " + mode);
                h.assertTrue(arch.getType() == HitResult.Type.BLOCK && arch.getLocation().y == 70.75,
                        "Covered passage ceiling missing from " + mode);
                h.assertTrue(gap.getType() == HitResult.Type.MISS, "The original taxi gap has a fabricated floor");
                h.assertTrue(cutoff.getType() == HitResult.Type.BLOCK
                                && !NovalisTerrainBlock.hasRetailSurface(city.getBlockState(cutoff.getBlockPos())),
                        "The authored cutoff must remain visible with original art");
                h.assertTrue(NovalisTerrainBlock.hasRetailSurface(city.getBlockState(gate.getBlockPos())),
                        "The art-backed gate must use the shared fallback state");
            }
            chunks.forEach(pos -> city.getChunkSource().removeRegionTicket(FIXTURE_TICKET, pos, 0, pos));
            var overworld = h.getLevel();
            use(h, pilot, KerwanLevel.DEPARTURE);
            assertTickets(h, overworld, travelHalo(pilot, berth(pilot)));
            logout(pilot);
            assertTickets(h, overworld, Set.of());
            ServerPlayer rejoined = login(overworld, KERWAN_VISITOR);
            h.startSequence().thenWaitUntil(() -> awaitTicketsClosed(h, city)).thenExecute(() -> {
                h.assertTrue(rejoined.serverLevel() == city, "Disconnect during return lost the Kerwan visit");
                tryKerwanReturn(h, rejoined, false);
            });
        });
    }

    private static void walkKerwan(GameTestHelper h, ServerPlayer pilot, List<Vec3> path) {
        place(pilot, path.getFirst(), 0);
        for (int i = 1; i < path.size(); i++) {
            var start = path.get(i - 1);
            var end = path.get(i);
            int steps = (int) Math.ceil(end.subtract(start).horizontalDistance() * 4);
            for (int step = 1; step <= steps; step++) {
                var expected = start.lerp(end, (double) step / steps);
                pilot.move(MoverType.SELF, new Vec3(expected.x - pilot.getX(), -.08, expected.z - pilot.getZ()));
                pilot.move(MoverType.SELF, new Vec3(0, -1.125, 0));
                h.assertTrue(pilot.position().subtract(expected).horizontalDistanceSqr() < 1E-10
                                && Math.abs(pilot.getY() - expected.y) < .75 && pilot.onGround(),
                        "Dry walk stalled or lacked footing at " + expected + ": " + pilot.position());
            }
        }
    }

    private static void allowBackgroundChunkTime() {
        // GameTest advances ticks faster than dedicated play. Give generation and disk I/O normal tick time.
        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(25));
    }

    private static void awaitTicketsClosed(GameTestHelper h, ServerLevel level) {
        try {
            assertTickets(h, level, Set.of());
        } catch (net.minecraft.gametest.framework.GameTestAssertException pending) {
            allowBackgroundChunkTime();
            throw pending;
        }
    }

    private static Probe probeKerwan(ServerPlayer pilot, Rac1TravelShip ship) {
        var probe = new Probe(seat(ship), ShipTravelNetwork.KERWAN, UUID.randomUUID());
        ShipTravelServer.handle(pilot, connection(pilot), probe);
        return probe;
    }

    private static void tryKerwanReturn(GameTestHelper h, ServerPlayer pilot, boolean alreadyBlocked) {
        var orig = h.getLevel();
        var city = pilot.serverLevel();
        var saved = context(pilot).copy();
        var berth = berth(pilot);
        var halo = travelHalo(pilot, berth);
        BlockPos block = BlockPos.containing(berth);
        if (alreadyBlocked) {
            h.assertTrue(halo.stream().anyMatch(pos -> orig.getChunkSource().getChunkNow(pos.x, pos.z) == null),
                    "Restart must exercise a cold exact return halo");
        } else {
            orig.setBlockAndUpdate(block, Blocks.GLASS.defaultBlockState());
        }
        use(h, pilot, KerwanLevel.DEPARTURE);
        assertTickets(h, orig, halo);
        h.startSequence().thenWaitUntil(() -> awaitTicketsClosed(h, orig))
                .thenExecute(() -> {
                    h.assertTrue(pilot.serverLevel() == city && saved.equals(context(pilot)),
                            "Blocked return moved the pilot or changed the saved berth");
                    h.assertTrue(((PacketSink) connection(pilot)).feedback.contains("obstructed")
                                    && orig.getBlockState(block).is(Blocks.GLASS),
                            "Missing exact saved berth obstruction");
                    orig.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
                    use(h, pilot, KerwanLevel.DEPARTURE);
                    assertTickets(h, orig, halo);
                }).thenWaitUntil(() -> {
                    if (pilot.serverLevel() != orig) allowBackgroundChunkTime();
                    h.assertTrue(pilot.serverLevel() == orig, "Kerwan return did not reach the exact Overworld berth");
                }).thenExecute(() -> {
                    h.assertTrue(pilot.position().equals(berth)
                                    && pilot.getYRot() == saved.getCompound("overworld").getFloat("yaw")
                                    && pilot.getXRot() == saved.getCompound("overworld").getFloat("pitch")
                                    && !pilot.getPersistentData().contains(ANCHOR),
                            "Return did not use and consume the exact saved position and view");
                    assertTickets(h, orig, Set.of());
                    logout(pilot);
                }).thenSucceed();
    }

    private static Set<ChunkPos> travelHalo(ServerPlayer player, Vec3 feet) {
        return Set.copyOf(NovalisTerrainSupport.requiredChunks(
                player.getDimensions(Pose.STANDING).makeBoundingBox(feet)));
    }

    private static void assertTickets(GameTestHelper h, ServerLevel level, Set<ChunkPos> expected) {
        Set<ChunkPos> actual = new HashSet<>();
        try {
            // Fixture-only inspection of native tickets. No production inspection seam or forced chunks.
            var field = DistanceManager.class.getDeclaredField("tickets");
            field.setAccessible(true);
            var rows = (java.util.Map<?, ?>) field.get(level.getChunkSource().chunkMap.getDistanceManager());
            rows.forEach((key, tickets) -> {
                for (Object value : (Iterable<?>) tickets) {
                    if (value instanceof Ticket<?> ticket && ticket.getType().toString().equals("racmc_novalis_arrival")) {
                        actual.add(new ChunkPos((Long) key));
                    }
                }
            });
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not inspect native travel tickets", error);
        }
        // The GameTest structure itself force-loads its unrelated Overworld chunk.
        h.assertTrue(actual.equals(expected)
                        && expected.stream().noneMatch(pos -> level.getForcedChunks().contains(pos.toLong())),
                "Travel lease coverage differs: expected " + expected + ", got " + actual);
    }

    private static void platformLifecycle(GameTestHelper h, ServerLevel overworld, String stage) {
        ServerLevel exterior = overworld.getServer().getLevel(NovalisLevel.LEVEL);
        for (ChunkPos chunk : new ChunkPos[]{new ChunkPos(-1, -1), new ChunkPos(0, -2), new ChunkPos(0, -1)}) {
            exterior.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 2, chunk);
            exterior.getChunk(chunk.x, chunk.z);
        }
        BlockPos port = new BlockPos(34, 65, 34);
        if (stage.equals("platformRead")) {
            var rider = login(overworld, RIDER);
            assertOverworld(h, rider, new Vec3(33.1, 65, 34.5));
            h.startSequence().thenWaitUntil(() -> craterDeck(h, exterior)).thenExecute(() -> {
                var deck = craterDeck(h, exterior);
                h.assertTrue(deck.position().equals(LOWER_DECK), "Progress did not survive the native world restart");
                logout(rider);
                System.out.println("NOVALIS PLATFORM READ PASS");
            }).thenSucceed();
            return;
        }
        // This fixture isolates platform motion from the separately authored static geometry.
        BlockPos.betweenClosedStream(-2, 50, -19, 11, 68, -5)
                .forEach(pos -> exterior.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
        for (int x = -2; x <= 2; x++) exterior.setBlockAndUpdate(new BlockPos(x, 64, -5), Blocks.STONE.defaultBlockState());
        for (int x = 7; x <= 11; x++) exterior.setBlockAndUpdate(new BlockPos(x, 49, -19), Blocks.STONE.defaultBlockState());
        var berthChunk = new ChunkPos(port);
        overworld.getChunkSource().addRegionTicket(FIXTURE_TICKET, berthChunk, 2, berthChunk);
        var rider = login(overworld, RIDER);
        var ship = board(h, rider, port);
        var sink = (PacketSink) connection(rider);
        h.onEachTick(() -> {
            if (rider.isRemoved()) return;
            if (!sink.holdTeleport) acknowledgeTeleport(rider, sink);
            acceptCarriage(h, rider, sink);
        });
        h.runAfterDelay(40, () -> {
            // Some GameTestServer seeds defer this remote chunk's entity tick despite the fixture ticket.
            ship.tick();
            ship.tick();
            h.assertTrue(directArrival(h, rider, ship) == NovalisRoomVisit.Result.OK, "Could not create the exterior visit");
            Vec3 berth = berth(rider);
            h.startSequence().thenWaitUntil(() -> craterDeck(h, exterior))
                    .thenExecute(() -> h.runAfterDelay(10, () -> platformRide(h, exterior, stage, berth, rider, sink)));
        });
    }

    private static void platformRide(GameTestHelper h, ServerLevel exterior, String stage, Vec3 berth,
                                     ServerPlayer rider, PacketSink sink) {
        ServerLevel overworld = h.getLevel();
        acknowledgeTeleport(rider, sink);
        var deck = craterDeck(h, exterior);
        h.assertTrue(deck.position().equals(UPPER_DECK), "Lift did not wait at the upper stop");
        place(rider, deck.position().add(0, .2, 0), 0);
        rider.move(MoverType.SELF, new Vec3(0, -.3, 0));
        h.assertTrue(rider.onGround() && rider.position().distanceToSqr(deck.position()) < 1E-12,
                "Native entity collision failed to land the rider on the deck");
        rider.connection.resetPosition();
        h.assertTrue(((PlatformMovement) rider.connection).canCarryOnPlatform(),
                "The embedded client did not finish its native arrival teleport ID " + sink.teleportId);

        Vec3 startingFeet = rider.position();
        sink.holdTeleport = true;
        // A native same-pose correction starts the usual ACK barrier without moving this rider.
        rider.connection.teleport(startingFeet.x, startingFeet.y, startingFeet.z, rider.getYRot(), rider.getXRot());
        int heldTeleport = sink.teleportId;
        h.runAfterDelay(12, () -> {
            h.assertTrue(heldTeleport != sink.acceptedTeleport && heldTeleport == sink.teleportId
                            && !((PlatformMovement) rider.connection).canCarryOnPlatform()
                            && UPPER_DECK.equals(deck.position()) && rider.position().equals(startingFeet) && sink.carried == 0,
                    "Unacknowledged native correction did not hold the deck and rider");
            sink.holdTeleport = false;
            acknowledgeTeleport(rider, sink);
            h.assertTrue(sink.acceptedTeleport == heldTeleport && rider.position().equals(startingFeet)
                            && ((PlatformMovement) rider.connection).canCarryOnPlatform(),
                    "Exact native ACK did not release the movement gate with the rider still standing");
            System.out.println("NOVALIS PLATFORM NATIVE ACK " + heldTeleport + " blocked then released at " + startingFeet);
        });

        var obstruction = new BlockPos(0, 66, -9);
        exterior.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        h.runAfterDelay(47, () -> {
            var held = deck.position();
            h.assertTrue(!held.equals(UPPER_DECK) && held.y > 62 && sink.carried > 0,
                    "A headroom obstruction failed to stop an already moving lift: deck=" + held
                            + ", rider=" + rider.position() + ", frames=" + sink.carried
                            + ", chunks=" + platformChunks(exterior, deck.getBoundingBox())
                            + ", ticking=" + exterior.isPositionEntityTicking(deck.blockPosition())
                            + ", canCarry=" + ((PlatformMovement) rider.connection).canCarryOnPlatform());
            h.runAfterDelay(14, () -> {
                h.assertTrue(held.equals(deck.position()), "Blocked carriage consumed travel distance");
                exterior.setBlockAndUpdate(obstruction, Blocks.AIR.defaultBlockState());
            });
        });
        h.runAfterDelay(177, () -> {
            h.assertTrue(deck.position().equals(LOWER_DECK) && rider.position().distanceToSqr(LOWER_DECK) < 1E-10
                            && rider.fallDistance == 0 && rider.getVehicle() == null,
                    "Cleared lift failed to reach the lower stop with the unmounted rider");
            h.assertTrue(NovalisPlatforms.hasSavedSupport(rider), "Live saved stand is not recognized");
            place(rider, LOWER_DECK.add(0, -0.0000005, 0), 0);
            h.assertTrue(!NovalisPlatforms.hasSavedSupport(rider), "Body overlapping the deck was accepted");
            place(rider, LOWER_DECK, 0);
            var occupant = EntityType.PIG.create(exterior);
            occupant.setPos(LOWER_DECK);
            exterior.addFreshEntity(occupant);
            h.assertTrue(!NovalisPlatforms.hasSavedSupport(rider), "Occupied deck stand was accepted");
            occupant.discard();
            var head = BlockPos.containing(rider.position().add(0, 1, 0));
            exterior.setBlockAndUpdate(head, Blocks.STONE.defaultBlockState());
            h.assertTrue(!NovalisPlatforms.hasSavedSupport(rider), "Blocked headroom was accepted on rejoin");
            exterior.setBlockAndUpdate(head, Blocks.AIR.defaultBlockState());
            var ride = rider.getPersistentData().getCompound(RIDE_TAG);
            var id = ride.getUUID("Entity");
            ride.putUUID("Entity", UUID.randomUUID());
            h.assertTrue(!NovalisPlatforms.hasSavedSupport(rider), "A different live identity was accepted");
            ride.putUUID("Entity", id);
            ride.putDouble("Progress", .5);
            h.assertTrue(!NovalisPlatforms.hasSavedSupport(rider), "A changed saved phase was accepted");
            ride.putDouble("Progress", 1);
            System.out.println("NOVALIS PLATFORM CARRIAGE " + sink.carried + " frames, lower stop " + deck.position());
            rider.move(MoverType.PLAYER, new Vec3(0, 0, -1.875));
            rider.move(MoverType.PLAYER, new Vec3(0, -1, 0));
            h.assertTrue(rider.onGround() && Math.abs(rider.getY() - 50) < 1E-8
                            && !NovalisPlatforms.hasCurrentDeckFooting(rider),
                    "Unmodified native walking did not dismount safely to the bank");
            place(rider, LOWER_DECK, 0);
            logout(rider);
            if (stage.equals("platformWrite")) {
                System.out.println("NOVALIS PLATFORM WRITE PASS " + berth);
                h.succeed();
                return;
            }
            var rejoined = login(overworld, RIDER);
            h.assertTrue(rejoined.serverLevel() == exterior && rejoined.position().equals(LOWER_DECK)
                            && rejoined.getPersistentData().contains(ANCHOR),
                    "A genuinely supported rejoin lost the existing exterior visit");
            logout(rejoined);
            deck.discard();
            var recovered = login(overworld, RIDER);
            assertOverworld(h, recovered, berth);
            h.assertTrue(!NovalisPlatforms.hasSavedSupport(recovered), "Recovery outside Novalis admitted a deck");
            logout(recovered);
            h.succeed();
        });
    }

    private static NovalisPlatformEntity craterDeck(GameTestHelper h, ServerLevel exterior) {
        var local = new AABB(UPPER_DECK, LOWER_DECK).inflate(3, 1, 3);
        var decks = exterior.getEntitiesOfClass(NovalisPlatformEntity.class, local,
                deck -> deck.route() == PlatformRoute.CRATER);
        var top = PlatformRoute.CRATER.deck(UPPER_DECK);
        h.assertTrue(decks.size() == 1, "Expected exactly one authoritative class-726 body, got " + decks.size()
                + ", available=" + platformChunks(exterior, top) + ", upper-clear=" + exterior.noBlockCollision(null, top));
        return decks.getFirst();
    }

    private static List<String> platformChunks(ServerLevel exterior, AABB area) {
        return NovalisTerrainSupport.requiredChunks(area).stream().map(pos -> {
            var chunk = exterior.getChunkSource().getChunkNow(pos.x, pos.z);
            return pos + ":" + (chunk == null ? "missing" : chunk.getFullStatus())
                    + "/entity-data=" + exterior.areEntitiesLoaded(pos.toLong());
        }).toList();
    }

    private static void acceptCarriage(GameTestHelper h, ServerPlayer player, PacketSink sink) {
        var frame = sink.carry;
        if (frame == null) return;
        sink.carry = null;
        int before = sink.teleportId;
        Vec3 current = player.position();
        Vec3 previous = current.subtract(frame.displacement());
        player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(previous.x, previous.y, previous.z, true));
        ((PlatformMovement) player.connection).acknowledgePlatformStep(frame.sequence());
        player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(current.x, current.y, current.z, true));
        h.assertTrue(before == sink.teleportId && player.position().distanceToSqr(current) < 1E-12,
                "Stale or acknowledged native movement undid carriage or caused a correction");
    }

    private static void acknowledgeTeleport(ServerPlayer player, PacketSink sink) {
        if (sink.teleportId != sink.acceptedTeleport) {
            sink.acceptedTeleport = sink.teleportId;
            player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(sink.teleportId));
        }
    }

    private static void checkPad(GameTestHelper h, ServerPlayer visitor) {
        // A real pad cell sent from the landing cannot authorize a use at a distance.
        useAt(visitor, EXTERIOR_PAD, InteractionHand.MAIN_HAND);
        place(visitor, EXTERIOR_PAD, 0);
        useAt(visitor, EXTERIOR_PAD, InteractionHand.MAIN_HAND); // server view is level, not looking at the pad
        h.assertTrue(visitor.serverLevel().dimension().equals(NovalisLevel.LEVEL), "Wrong pose or forged hit moved visitor");
        place(visitor, EXTERIOR_PAD, 90);
        useAt(visitor, EXTERIOR_PAD, InteractionHand.OFF_HAND);
        visitor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        useAt(visitor, EXTERIOR_PAD, InteractionHand.MAIN_HAND);
        visitor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        h.assertTrue(visitor.serverLevel().dimension().equals(NovalisLevel.LEVEL), "Wrong hand or held item used pad");

        // A listener can try reentry and then cancel the native move. The original anchor remains unchanged.
        CompoundTag before = context(visitor).copy();
        ServerLevel source = visitor.serverLevel();
        int[] callbacks = {0};
        Consumer<EntityTravelToDimensionEvent> denial = event -> {
            if (event.getEntity() != visitor || !event.getDimension().equals(NovalisGoldRoom.LEVEL)) return;
            callbacks[0]++;
            useAt(visitor, EXTERIOR_PAD, InteractionHand.MAIN_HAND);
            event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(denial);
        try {
            use(h, visitor, EXTERIOR_PAD);
        } finally {
            NeoForge.EVENT_BUS.unregister(denial);
        }
        h.assertTrue(callbacks[0] == 1 && visitor.serverLevel() == source && before.equals(context(visitor)),
                "Canceled or reentrant transfer changed the saved route");
        use(h, visitor, EXTERIOR_PAD);
        assertLinkedRoom(h, visitor);
    }

    private static void blockPartnerAndRetry(GameTestHelper h, ServerPlayer visitor) {
        ServerLevel exterior = visitor.server.getLevel(NovalisLevel.LEVEL);
        Vec3 partner = EXTERIOR_PAD;
        var cell = BlockPos.containing(partner);
        var previous = exterior.getBlockState(cell);
        exterior.setBlockAndUpdate(cell, Blocks.STONE.defaultBlockState());
        use(h, visitor, GOLD_PAD);
        assertLinkedRoom(h, visitor);
        exterior.setBlockAndUpdate(cell, previous);
        use(h, visitor, GOLD_PAD);
        h.assertTrue(visitor.serverLevel() == exterior && visitor.position().distanceToSqr(partner) < .001
                        && "novalis_landing".equals(context(visitor).getString("route")),
                "Gold Pad did not return to the supported stand near the original exterior pad");
        // The stale Gold pad coordinates after the move do not activate any exterior route.
        useAt(visitor, GOLD_PAD, InteractionHand.MAIN_HAND);
        h.assertTrue(visitor.serverLevel() == exterior, "Old room use applied in the exterior dimension");
    }

    private static void legacyAndDeath(GameTestHelper h, ServerLevel overworld, BlockPos stand) {
        overworld.getChunk(stand);
        overworld.setBlockAndUpdate(stand.below(), Blocks.STONE.defaultBlockState());
        ServerPlayer legacy = login(overworld, fresh("NovalisLegacy"));
        Vec3 feet = Vec3.atBottomCenterOf(stand);
        place(legacy, feet, 0);
        h.assertTrue(NovalisRoomVisit.tryEnter(legacy) == NovalisRoomVisit.Result.ENTRY_DENIED,
                "Non-operator opened the direct-to-room test route");
        // GameTestServer's default op level is zero.
        legacy.server.getPlayerList().getOps().add(new ServerOpListEntry(legacy.getGameProfile(), 2, false));
        var entry = NovalisRoomVisit.tryEnter(legacy);
        h.assertTrue(entry == NovalisRoomVisit.Result.OK
                        && context(legacy).getInt("version") == 1,
                "Legacy operator route did not save its original format: " + entry);
        use(h, legacy, GOLD_PAD);
        assertOverworld(h, legacy, feet);
        place(legacy, feet, 0);
        h.assertTrue(NovalisRoomVisit.tryEnter(legacy) == NovalisRoomVisit.Result.OK, "Could not stage beta ship save");
        context(legacy).putInt("version", 2);
        GameProfile profile = legacy.getGameProfile();
        logout(legacy);
        legacy = login(overworld, profile);
        h.assertTrue(legacy.serverLevel().dimension().equals(NovalisGoldRoom.LEVEL), "Beta save did not rejoin in room");
        use(h, legacy, GOLD_PAD);
        assertOverworld(h, legacy, feet);
        place(legacy, feet, 0);
        h.assertTrue(NovalisRoomVisit.tryEnter(legacy) == NovalisRoomVisit.Result.OK, "Could not stage death in room");
        legacy.kill();
        legacy = overworld.getServer().getPlayerList().respawn(legacy, false, Entity.RemovalReason.KILLED);
        h.assertTrue(legacy.serverLevel() == overworld && !legacy.getPersistentData().contains(ANCHOR),
                "Death kept a stale Novalis visit or respawned into managed space");
        logout(legacy);
    }

    private static void denyBrowseRoute(GameTestHelper h, ServerPlayer pilot, Rac1TravelShip ship) {
        h.assertTrue(pilot.connection.isAcceptingMessages() && pilot.connection.hasChannel(Status.TYPE)
                        && pilot.server.getPlayerList().getPlayer(pilot.getUUID()) == pilot,
                "Fixture connection is not the current negotiated player");
        ShipTravelServer.handle(pilot, connection(pilot),
                new Probe(seat(ship), ResourceLocation.fromNamespaceAndPath("racmc", "aridia"), UUID.randomUUID()));
        Status denied = latest(pilot);
        h.assertTrue(denied != null && denied.failure() == Failure.UNSUPPORTED_ROUTE && pilot.isPassenger(),
                "Browse-only destination was not denied on the current seat: " + denied);
    }

    private static void rejectCanceledDismount(GameTestHelper h, ServerPlayer pilot, Rac1TravelShip ship) {
        int[] callbacks = {0};
        Consumer<EntityMountEvent> veto = event -> {
            if (event.isDismounting() && event.getEntityMounting() == pilot && event.getEntityBeingMounted() == ship) {
                callbacks[0]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            h.assertTrue(directArrival(h, pilot, ship) == NovalisRoomVisit.Result.TRANSFER_DENIED,
                    "Canceled native dismount did not deny arrival");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        h.assertTrue(callbacks[0] == 1 && pilot.getVehicle() == ship && !pilot.getPersistentData().contains(ANCHOR),
                "Canceled native dismount lost the pilot or installed a visit");
    }

    private static NovalisRoomVisit.Result directArrival(GameTestHelper h, ServerPlayer pilot, Rac1TravelShip ship) {
        var pose = ship.routePose(pilot);
        var berth = ship.findRouteBerth(pilot, feet -> NovalisRoomVisit.checkShipBerth(pilot, ShipTravelNetwork.NOVALIS, feet));
        try (var lease = NovalisRoomVisit.reserveShipArrival(pilot, ShipTravelNetwork.NOVALIS, UUID.randomUUID())) {
            h.assertTrue(pose != null && berth != null && lease != null && lease.prepare(),
                    "No ready native arrival: access=" + ship.accessPhase() + ", mounted=" + (pilot.getVehicle() == ship)
                            + ", pose=" + pose + ", berth=" + berth);
            return NovalisRoomVisit.enterFromShip(pilot, ShipTravelNetwork.NOVALIS, ship, berth, pose.yaw(),
                    () -> pose.equals(ship.routePose(pilot)) && ship.isRouteBerth(pilot, berth)
                            ? NovalisRoomVisit.Result.OK : NovalisRoomVisit.Result.ENTRY_DENIED);
        }
    }

    private static Status start(GameTestHelper h, ServerPlayer pilot, Rac1TravelShip ship) {
        var probe = new Probe(seat(ship), ShipTravelNetwork.NOVALIS, UUID.randomUUID());
        ShipTravelServer.handle(pilot, connection(pilot), probe);
        Status offered = latest(pilot);
        h.assertTrue(offered != null && offered.stage() == Stage.AVAILABLE,
                "No supported ship offer: " + offered + ", access=" + ship.accessPhase() + ", mounted="
                        + (pilot.getVehicle() == ship));
        replay(pilot, offered);
        Status accepted = latest(pilot);
        h.assertTrue(accepted != null && accepted.stage() == Stage.ACCEPTED, "Valid Blast Off was denied: " + accepted);
        ShipTravelServer.handle(pilot, connection(pilot), new Presentation(probe.seat(), probe.route(),
                probe.requestId(), offered.offerId(), true));
        h.assertTrue(pilot.isPassenger(), "Client completion bypassed the cinematic window");
        return offered;
    }

    private static void replay(ServerPlayer pilot, Status offered) {
        ShipTravelServer.handle(pilot, connection(pilot),
                new BlastOff(offered.seat(), offered.route(), offered.requestId(), offered.offerId()));
    }

    private static Status latest(ServerPlayer player) {
        var channel = (EmbeddedChannel) connection(player).channel();
        channel.runPendingTasks();
        Object packet;
        while ((packet = channel.readOutbound()) != null) ReferenceCountUtil.release(packet);
        var sink = (PacketSink) connection(player);
        Status status = sink.latest;
        sink.latest = null;
        return status;
    }

    private static Seat seat(Rac1TravelShip ship) {
        return new Seat(ship.getId(), ship.getUUID(), ship.seatSession());
    }

    private static Rac1TravelShip board(GameTestHelper h, ServerPlayer pilot, BlockPos base) {
        ServerLevel level = pilot.serverLevel();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) level.setBlockAndUpdate(base.offset(x, -1, z), Blocks.STONE.defaultBlockState());
        }
        Vec3 center = Vec3.atBottomCenterOf(base);
        var ship = new Rac1TravelShip(Rac1Ships.SHIP.get(), level);
        ship.setPos(center);
        level.addFreshEntity(ship);
        place(pilot, center.add(-2, 0, 0), 0);
        h.assertTrue(ship.interact(pilot, InteractionHand.MAIN_HAND).consumesAction() && pilot.getVehicle() == ship,
                "Fixture cannot board supported ship at " + base);
        return ship;
    }

    private static void leaveSeat(ServerPlayer pilot) {
        pilot.removeVehicle();
    }

    private static void assertLinkedRoom(GameTestHelper h, ServerPlayer player) {
        h.assertTrue(player.serverLevel().dimension().equals(NovalisGoldRoom.LEVEL)
                        && "novalis_gold_link".equals(context(player).getString("route")),
                "Expected a linked Gold Room visitor");
    }

    private static void assertOverworld(GameTestHelper h, ServerPlayer player, Vec3 berth) {
        h.assertTrue(player.serverLevel() == h.getLevel() && player.position().distanceToSqr(berth) < .001
                        && !player.getPersistentData().contains(ANCHOR),
                "Return did not consume the exact Overworld anchor: current=" + player.serverLevel().dimension()
                        + ", feet=" + player.position() + ", berth=" + berth + ", feedback="
                        + ((PacketSink) connection(player)).feedback);
    }

    private static CompoundTag context(ServerPlayer player) {
        return player.getPersistentData().getCompound(ANCHOR);
    }

    private static Vec3 berth(ServerPlayer player) {
        CompoundTag overworld = context(player).getCompound("overworld");
        return new Vec3(overworld.getDouble("x"), overworld.getDouble("y"), overworld.getDouble("z"));
    }

    private static void place(ServerPlayer player, Vec3 feet, float pitch) {
        player.moveTo(feet.x, feet.y, feet.z, 0, pitch);
        player.setOnGround(true);
    }

    private static void use(GameTestHelper h, ServerPlayer player, Vec3 feet) {
        place(player, feet, 90);
        var source = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        var hit = source.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(3)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        h.assertTrue(player.gameMode.useItemOn(player, source, player.getMainHandItem(), InteractionHand.MAIN_HAND,
                hit).consumesAction(), "No interaction surface at " + feet);
    }

    private static net.minecraft.world.InteractionResult useAt(ServerPlayer player, Vec3 at, InteractionHand hand) {
        BlockPos pos = BlockPos.containing(at.add(0, -.00001, 0));
        return player.gameMode.useItemOn(player, player.serverLevel(), player.getItemInHand(hand), hand,
                new BlockHitResult(at, Direction.UP, pos, false));
    }

    private static Connection connection(ServerPlayer player) {
        return player.connection.getConnection();
    }

    private static ServerPlayer login(ServerLevel overworld, GameProfile profile) {
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(overworld.getServer(), overworld, profile, cookie.clientInformation());
        var connection = new PacketSink();
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        player.server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void logout(ServerPlayer player) {
        var connection = connection(player);
        if (player.isPassenger()) leaveSeat(player);
        player.server.getPlayerList().remove(player);
        connection.disconnect(Component.literal("Novalis test logout"));
    }

    private static GameProfile fresh(String name) {
        return new GameProfile(UUID.randomUUID(), name);
    }

    private static final class PacketSink extends Connection {
        private Status latest;
        private String feedback = "";
        private int teleportId;
        private int acceptedTeleport;
        private boolean holdTeleport;
        private int carried;
        private Carry carry;

        private PacketSink() {
            super(PacketFlow.SERVERBOUND);
        }

        @Override
        public void send(Packet<?> packet, PacketSendListener listener, boolean flush) {
            if (packet instanceof ClientboundCustomPayloadPacket payload && payload.payload() instanceof Status status) {
                latest = status;
            }
            if (packet instanceof ClientboundCustomPayloadPacket payload && payload.payload() instanceof Carry step) {
                carry = step;
                carried++;
            }
            if (packet instanceof ClientboundPlayerPositionPacket position) teleportId = position.getId();
            if (packet instanceof ClientboundSystemChatPacket chat && chat.overlay()) {
                feedback = chat.content().getString();
            }
            super.send(packet, listener, flush);
        }
    }

    private static void depart(GameTestHelper h, ServerPlayer player) {
        use(h, player, DEPARTURE_FLOOR);
    }
}
