package com.github.giannigr.racmc.ship.travel;

import com.github.giannigr.racmc.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.NovalisRoomVisit;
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
import java.util.UUID;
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
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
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
    private static final Vec3 EXTERIOR_PAD = NovalisLevel.sourceToWorld(158.973312, 139.313293, 60).add(0, .1875, 0);
    private static final Vec3 GOLD_PAD = NovalisGoldRoom.PAD_POSITION.add(0, .125, 0);
    private static final Vec3 DEPARTURE_FLOOR = new Vec3(2, 65, 2);
    private static final TicketType<ChunkPos> FIXTURE_TICKET =
            TicketType.create("racmc_novalis_travel_fixture", Comparator.comparingLong(ChunkPos::toLong), 360);

    private NovalisTravelGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 340)
    public static void routeLifecycle(GameTestHelper h) {
        String stage = System.getProperty("racmc.novalisTravelStage", "check");
        ServerLevel overworld = h.getLevel();
        h.assertTrue(overworld.getServer().getLevel(NovalisLevel.LEVEL) != null, "Missing Novalis dimension");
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
        h.runAfterDelay(40, () -> {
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
                new Probe(seat(ship), ResourceLocation.fromNamespaceAndPath("racmc", "kerwan"), UUID.randomUUID()));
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
        var berth = ship.findRouteBerth(pilot, feet -> NovalisRoomVisit.checkShipBerth(pilot, feet));
        try (var lease = NovalisRoomVisit.reserveShipArrival(pilot, UUID.randomUUID())) {
            h.assertTrue(pose != null && berth != null && lease != null && lease.prepare(),
                    "No ready native arrival: access=" + ship.accessPhase() + ", mounted=" + (pilot.getVehicle() == ship)
                            + ", pose=" + pose + ", berth=" + berth);
            return NovalisRoomVisit.enterFromShip(pilot, ship, berth, pose.yaw(),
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

        private PacketSink() {
            super(PacketFlow.SERVERBOUND);
        }

        @Override
        public void send(Packet<?> packet, PacketSendListener listener, boolean flush) {
            if (packet instanceof ClientboundCustomPayloadPacket payload && payload.payload() instanceof Status status) {
                latest = status;
            }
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
