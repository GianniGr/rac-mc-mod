package com.github.giannigr.racmc.gameplay.ship.travel;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankTravel;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.gold.GoldCaseFixtureFunds;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltProgress;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanHelgaCourseFixture;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Decision;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Offer;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpc;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcProgress;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcSite;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomVisit;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionServerAccess;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryNetwork.Carry;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformRoute;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainBlock;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCity;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCityUpgrade;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTrackBlock;
import com.github.giannigr.racmc.gameplay.ship.Rac1Ships;
import com.github.giannigr.racmc.gameplay.ship.Rac1TravelShip;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.BlastOff;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Presentation;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
import com.github.giannigr.racmc.gameplay.story.StoryServer;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Actual levels, dedicated travel handlers, native interaction, player NBT and seat lifecycle; no listening socket. */
@GameTestHolder("racmc_novalis_travel")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisTravelGameTests {
    private static final String ANCHOR = "racmc:novalis_test_return";
    private static final GameProfile PLANET_VISITOR = new GameProfile(
            UUID.fromString("266b264b-a3c1-4efb-8b35-b84b3a5ab70d"), "PlanetVisitor");
    private static final Vec3 PLANET_BERTH = new Vec3(35.625, 65, 36.375);
    private static final Vec3 CRATER_CHECKPOINT = NovalisLevel.sourceToWorld(159.50531006, 208.44345093, 40);
    private static final Vec3 ARIDIA_CHECKPOINT = AridiaLevel.sourceToWorld(191.26690674, 126.43125916, 25.25);
    private static final BlockPos PLAYER_SPAWN = new BlockPos(55, 66, 55);
    private static final GameProfile SAVED = new GameProfile(
            UUID.fromString("266b264b-a3c1-4efb-8b35-b84b3a5ab70c"), "NovalisVisitor");
    private static final GameProfile RIDER = new GameProfile(
            UUID.fromString("672c7e38-5023-4f4b-8e10-dc81262010a0"), "NovalisRider");
    private static final GameProfile KERWAN_VISITOR = new GameProfile(
            UUID.fromString("16043c82-d13b-4bb5-bef7-db0249a33af6"), "KerwanVisitor");
    private static final GameProfile RILGAR_VISITOR = new GameProfile(
            UUID.fromString("d2c193d9-acc0-414d-80e1-4ceaa1421f57"), "RilgarVisitor");
    private static final GameProfile RILGAR_OTHER = new GameProfile(
            UUID.fromString("29e5fc6e-389c-4cfd-a37b-a71a33996784"), "RilgarOther");
    private static final List<GameProfile> ARIDIA_VISITORS = List.of(
            new GameProfile(UUID.fromString("19715700-8c43-4045-8a13-c037e0ab4128"), "AridiaSurvival"),
            new GameProfile(UUID.fromString("19715700-8c43-4045-8a13-c037e0ab4129"), "AridiaCreative"));
    private static final String RIDE_TAG = "racmc:novalis_platform_ride";
    private static final Vec3 UPPER_DECK = PlatformRoute.CRATER.stops().getFirst();
    private static final Vec3 LOWER_DECK = PlatformRoute.CRATER.stops().getLast();
    private static final Vec3 EXTERIOR_PAD = NovalisLevel.sourceToWorld(158.973312, 139.313293, 60).add(0, .1875, 0);
    private static final Vec3 GOLD_PAD = NovalisGoldRoom.PAD_POSITION.add(0, .125, 0);
    // Both-region R48 survey: case placements 298 through 307, in native room coordinates.
    private static final List<Rac1GoldWeapon> GOLD_CASE_ORDER = List.of(
            Rac1GoldWeapon.SUCK_CANNON, Rac1GoldWeapon.DECOY_GLOVE, Rac1GoldWeapon.GLOVE_OF_DOOM,
            Rac1GoldWeapon.MORPH_O_RAY, Rac1GoldWeapon.BLASTER, Rac1GoldWeapon.MINE_GLOVE,
            Rac1GoldWeapon.PYROCITOR, Rac1GoldWeapon.DEVASTATOR, Rac1GoldWeapon.BOMB_GLOVE, Rac1GoldWeapon.TESLA_CLAW);
    private static final List<Vec3> GOLD_CASE_CENTERS = List.of(new Vec3(12.4375, 65.75, 5.375),
            new Vec3(12, 65.75, 2.6875), new Vec3(10.375, 65.75, .5), new Vec3(7.8125, 65.75, -.0625),
            new Vec3(5.0625, 65.75, .03125), new Vec3(2.8125, 65.75, .75), new Vec3(1.34375, 65.75, 3.0625),
            new Vec3(1.125, 65.75, 5.78125), new Vec3(2.1875, 65.75, 8.3125), new Vec3(4.28125, 65.75, 10.03125));
    private static final Vec3 DEPARTURE_FLOOR = new Vec3(2, 65, 2);
    private static final TicketType<ChunkPos> FIXTURE_TICKET =
            TicketType.create("racmc_novalis_travel_fixture", Comparator.comparingLong(ChunkPos::toLong), 360);

    private NovalisTravelGameTests() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void originalRoomLaunch(ServerAboutToStartEvent event) {
        String stage = System.getProperty("racmc.novalisTravelStage", "");
        if ("originalRoom".equals(stage) || "oldOriginalRoom".equals(stage)
                || "planetWrite".equals(stage) || "planetRead".equals(stage) || "novalisSitesOriginal".equals(stage)
                || stage.startsWith("kerwanOriginal")) {
            var storage = ((NovalisCollisionServerAccess) event.getServer()).racmc$novalisStorage();
            NovalisCollisionWorld.dedicatedLaunch(storage, storage.hasWorldData());
        }
    }

    @GameTest(template = "empty", timeoutTicks = 560)
    public static void routeLifecycle(GameTestHelper h) {
        String stage = System.getProperty("racmc.novalisTravelStage", "check");
        if (stage.startsWith("kerwan") || stage.startsWith("rilgar") || stage.startsWith("aridia")
                || stage.startsWith("planet") || stage.startsWith("novalisSites")) {
            h.succeed();
            return;
        }
        ServerLevel overworld = h.getLevel();
        h.assertTrue(overworld.getServer().getLevel(NovalisLevel.LEVEL) != null, "Missing Novalis dimension");
        if (stage.equals("operator") || stage.equals("originalRoom") || stage.equals("oldOriginalRoom")) {
            if (stage.equals("oldOriginalRoom")) {
                var server = overworld.getServer();
                h.assertTrue(LevelTriangleMeshes.get(server.getLevel(NovalisLevel.LEVEL)).isPresent()
                                && !NovalisGoldRoom.original(server.getLevel(NovalisGoldRoom.LEVEL)),
                        "A saved original exterior must not activate original collision in its native room");
            }
            operatorLifecycle(h, overworld, stage.equals("originalRoom"));
            return;
        }
        if (stage.startsWith("platform")) {
            platformLifecycle(h, overworld, stage);
            return;
        }
        if (stage.equals("read")) {
            ServerPlayer saved = login(overworld, SAVED);
            assertLinkedRoom(h, saved);
            Vec3 berth = berth(saved);
            assertRestartedGoldOffer(h, saved);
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
                    writePendingGoldOffer(h, pilot);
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
                var expiryBuyer = verifyGoldCases(h, overworld, visitor, first.offset(19, 0, 0));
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
                var savedBerth = context(denied).copy();
                acknowledgeTeleport(denied, sink(denied));
                denied.kill();
                ServerPlayer respawned = clientRespawn(denied);
                h.assertTrue(respawned.serverLevel().dimension().equals(NovalisLevel.LEVEL)
                                && respawned.position().equals(NovalisLevel.WORLD_ORIGIN)
                                && context(respawned).equals(savedBerth),
                        "Death lost the ship expedition or missed the authored landing");
                logout(respawned);
                legacyAndDeath(h, overworld, first.offset(19, 0, 0), () -> {
                    var pending = openGoldCase(h, expiryBuyer, Rac1GoldWeapon.BLASTER, 2.1, 0);
                    h.runAfterDelay(201, () -> {
                        expectGoldResult(h, expiryBuyer, pending, NovalisGoldCaseNetwork.Status.STALE);
                        use(h, expiryBuyer, GOLD_PAD);
                        assertOverworld(h, expiryBuyer, Vec3.atBottomCenterOf(first.offset(19, 0, 0)));
                        logout(expiryBuyer);
                        h.succeed();
                    });
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 700)
    public static void rilgarLifecycle(GameTestHelper h) {
        var stage = System.getProperty("racmc.novalisTravelStage", "check");
        if (!stage.startsWith("rilgar")) {
            h.succeed();
            return;
        }
        var overworld = h.getLevel();
        var course = overworld.getServer().getLevel(RilgarRaceCourse.LEVEL);
        h.assertTrue(course != null, "Missing production race-course dimension");
        if (stage.equals("rilgarUpgradeRead")) {
            verifyRilgarUpgrade(h, course, true, h::succeed);
            return;
        }
        if (stage.equals("rilgarOccupiedRead")) {
            verifyOccupiedLegacyLanding(h, overworld, course);
            return;
        }
        if (stage.equals("rilgarRead") || stage.equals("rilgarLegacyRead")) {
            var firstPilot = login(overworld, RILGAR_VISITOR);
            if (firstPilot.serverLevel() != course) logout(firstPilot);
            var visitor = firstPilot.serverLevel() == course ? firstPilot : login(overworld, RILGAR_OTHER);
            h.assertTrue(visitor.serverLevel() == course && "rilgar_landing".equals(context(visitor).getString("route"))
                    && !visitor.isPassenger(), "Native restart did not load the Rilgar visit on foot");
            Vec3 expected = stage.equals("rilgarLegacyRead") ? RilgarRaceCourse.exit().position() : RilgarCity.LANDING;
            h.assertTrue(visitor.position().equals(expected), "Restart moved the saved Rilgar visitor");
            Runnable returnHome = () -> h.startSequence().thenWaitUntil(() -> awaitTicketsClosed(h, course))
                    .thenExecute(() -> tryRilgarReturn(h, visitor));
            if (stage.equals("rilgarLegacyRead")) verifyRilgarUpgrade(h, course, false, returnHome);
            else returnHome.run();
            return;
        }

        var pilot = login(overworld, RILGAR_VISITOR);
        var other = login(overworld, RILGAR_OTHER);
        var firstPort = new BlockPos(514, 65, 514);
        var secondPort = firstPort.offset(0, 0, 21);
        for (var port : List.of(firstPort, secondPort)) {
            var chunk = new ChunkPos(port);
            overworld.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 2, chunk);
            for (var pos : NovalisTerrainSupport.requiredChunks(new AABB(port).inflate(7, 1, 7))) {
                overworld.getChunk(pos.x, pos.z);
            }
        }
        var ship = board(h, pilot, firstPort);
        var secondShip = board(h, other, secondPort);
        h.assertTrue(ship.hasRefitCockpit() && secondShip.hasRefitCockpit(), "Rilgar must use the production cockpit");
        var landing = RilgarCity.LANDING;
        var halo = travelHalo(pilot, landing);
        var offered = new Status[2];
        var requests = new Probe[2];
        h.startSequence().thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(ship.routePose(pilot) != null && secondShip.routePose(other) != null, "Parked ships are not ready");
        }).thenExecute(() -> {
            h.assertTrue(halo.stream().noneMatch(pos -> course.getChunkSource().getChunkNow(pos.x, pos.z) != null),
                    "Rilgar must start with a cold arrival halo");
            var abandoned = probeRilgar(pilot, ship);
            assertTickets(h, course, halo);
            h.assertTrue(latest(pilot) == null, "Cold Rilgar prep published synchronously");
            new ServerboundCustomPayloadPacket(new Presentation(abandoned.seat(), abandoned.route(),
                    abandoned.requestId(), ShipTravelNetwork.NO_OFFER, false)).handle(pilot.connection);
            assertTickets(h, course, Set.of());
        }).thenExecuteAfter(1, () -> {
            requests[0] = probeRilgar(pilot, ship);
            requests[1] = probeRilgar(other, secondShip);
            assertTickets(h, course, halo);
        }).thenWaitUntil(() -> {
            if (offered[0] == null) offered[0] = latest(pilot);
            if (offered[1] == null) offered[1] = latest(other);
            if (offered[0] == null || offered[1] == null) {
                // The fixture uses turbo server ticks; budget the normal wall time for real cold generation.
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(75));
            }
            h.assertTrue(offered[0] != null && offered[0].stage() == Stage.AVAILABLE
                            && offered[1] != null && offered[1].stage() == Stage.AVAILABLE,
                    "Rilgar did not publish both offers: " + java.util.Arrays.toString(offered)
                            + "; halo " + halo.stream().map(pos -> {
                                var chunk = course.getChunkSource().getChunkNow(pos.x, pos.z);
                                return pos + "=" + (chunk == null ? "missing" : chunk.getFullStatus()
                                        + "/entities=" + course.areEntitiesLoaded(pos.toLong())
                                        + "/city=" + RilgarCityUpgrade.settled(course, chunk));
                            }).toList());
        }).thenExecute(() -> {
            h.assertTrue(halo.stream().allMatch(pos -> course.areEntitiesLoaded(pos.toLong()))
                            && NovalisRoomVisit.checkShipArrival(pilot, ShipTravelNetwork.RILGAR) == NovalisRoomVisit.Result.OK,
                     "Rilgar offer preceded entity or exact support readiness");
            var landingBody = BlockPos.containing(landing).above();
            course.setBlockAndUpdate(landingBody, Blocks.GLASS.defaultBlockState());
            h.assertTrue(NovalisRoomVisit.checkShipArrival(pilot, ShipTravelNetwork.RILGAR)
                            == NovalisRoomVisit.Result.BLOCKED_LANDING,
                    "The city arrival accepted a live obstruction");
            course.setBlockAndUpdate(landingBody, Blocks.AIR.defaultBlockState());
            new ServerboundCustomPayloadPacket(new BlastOff(offered[0].seat(), ShipTravelNetwork.KERWAN,
                    requests[0].requestId(), offered[0].offerId())).handle(pilot.connection);
            h.assertTrue(latest(pilot).failure() == Failure.STALE, "Cross-route Blast Off changed the Rilgar offer");
            acceptRilgar(h, pilot, requests[0], offered[0]);
            acceptRilgar(h, other, requests[1], offered[1]);
        }).thenExecuteAfter(ShipTravelNetwork.MIN_TRAVEL_TICKS + 3, () -> {
            var a = latest(pilot);
            var b = latest(other);
            h.assertTrue(a != null && b != null && (a.stage() == Stage.ARRIVED ^ b.stage() == Stage.ARRIVED),
                    "Competing Rilgar offers did not admit exactly one pilot: " + a + " / " + b);
            boolean first = a.stage() == Stage.ARRIVED;
            var arrived = first ? a : b;
            var denied = first ? b : a;
            var visitor = first ? pilot : other;
            var waiting = first ? other : pilot;
            h.assertTrue(arrived.serverTick() == denied.serverTick() && denied.stage() == Stage.CANCELLED
                    && denied.failure() == Failure.ARRIVAL_BLOCKED && waiting.isPassenger()
                    && !waiting.getPersistentData().contains(ANCHOR), "Same-tick loser was not retained at its ship");
            h.assertTrue(visitor.serverLevel() == course && visitor.position().equals(landing)
                    && visitor.getYRot() == RilgarCity.LANDING_YAW && !visitor.isPassenger()
                    && "rilgar_landing".equals(context(visitor).getString("route"))
                    && !visitor.getPersistentData().contains("racmc:rilgar_test_return"),
                    "Wrong Rilgar arrival: level=" + visitor.serverLevel().dimension().location()
                            + ", feet=" + visitor.position() + ", yaw=" + visitor.getYRot()
                             + ", expected=" + landing + ", mounted=" + visitor.isPassenger()
                            + ", ship anchor=" + context(visitor) + ", admin anchor="
                            + visitor.getPersistentData().contains("racmc:rilgar_test_return"));
            assertTickets(h, course, Set.of());
             var entry = RilgarRaceCourse.entry();
             for (var pos : travelHalo(visitor, entry.position())) course.getChunk(pos.x, pos.z);
            for (var pos : travelHalo(visitor, RilgarRaceCourse.startGrid().getFirst().position())) course.getChunk(pos.x, pos.z);
            acknowledgeTeleport(visitor, (PacketSink) connection(visitor));
            visitor.setOnGround(true);
             h.assertTrue(!visitor.hasPermissions(2) && command(visitor, "leave") == 0
                     && command(visitor, "start") == 0, "City landing was treated as the operator exit or race grid");
             place(visitor, entry.position(), 0);
             visitor.setYRot(entry.yaw());
             acknowledgeTeleport(visitor, (PacketSink) connection(visitor));
             visitor.setOnGround(true);
             h.assertTrue(command(visitor, "start") == 1 && command(visitor, "return") == 0
                     && command(visitor, "cancel") == 1, "Legacy grid broke race start/cancel or mounted return");
            place(visitor, entry.position(), 0);
            visitor.setYRot(entry.yaw());
            h.assertTrue(command(visitor, "start") == 1 && visitor.isPassenger(), "Could not stage an active mounted race");
            var saved = context(visitor).copy();
            visitor.kill();
            var respawned = clientRespawn(visitor);
            h.assertTrue(respawned.serverLevel() == course && respawned.position().equals(landing)
                            && !respawned.isPassenger() && context(respawned).equals(saved),
                    "Race death did not clean up and restore the city landing");
            course.getChunkSource().move(respawned);
            overworld.setBlockAndUpdate(BlockPos.containing(berth(respawned)), Blocks.GLASS.defaultBlockState());
            System.out.println("RILGAR SHIP WRITE: cold ready arrival, canceled selection, same-tick occupancy; writer="
                    + respawned.getUUID() + ", berth=" + berth(respawned));
            logout(respawned);
            logout(waiting);
        }).thenSucceed();
    }

    private static void verifyOccupiedLegacyLanding(GameTestHelper h, ServerLevel overworld, ServerLevel course) {
        var pos = BlockPos.containing(RilgarCity.LANDING);
        var column = new ChunkPos(pos);
        course.getChunkSource().addRegionTicket(FIXTURE_TICKET, column, 0, column);
        var oldChunk = course.getChunk(column.x, column.z);
        h.assertTrue(!RilgarCityUpgrade.settled(course, oldChunk) && oldChunk.getBlockState(pos).isAir(),
                "The occupant fixture needs an untouched FULL beta landing chunk");
        var stand = new ArmorStand(course, RilgarCity.LANDING.x, 54.25, RilgarCity.LANDING.z);
        stand.setNoGravity(true);
        h.assertTrue(course.addFreshEntity(stand), "Could not insert an occupant before the retrofit tick");
        var viewer = new ServerPlayer(overworld.getServer(), overworld, RILGAR_OTHER, ClientInformation.createDefault());
        var lease = new NovalisRoomVisit.ArrivalLease[1];
        h.startSequence().thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(course.areEntitiesLoaded(column.toLong()), "Old landing entities are still loading");
        }).thenExecuteAfter(25, () -> {
            h.assertTrue(!RilgarCityUpgrade.settled(course, oldChunk) && oldChunk.getBlockState(pos).isAir(),
                    "A temporary occupant permanently settled or partially filled the empty feature");
            h.assertTrue(NovalisRoomVisit.checkShipArrival(viewer, ShipTravelNetwork.RILGAR)
                            == NovalisRoomVisit.Result.ROOM_UNAVAILABLE,
                    "Arrival was admitted before occupied feature cells could be installed");
            assertTickets(h, course, Set.of());
            course.getChunkSource().removeRegionTicket(FIXTURE_TICKET, column, 0, column);
        }).thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(course.getChunkSource().getChunkNow(column.x, column.z) == null
                            && course.getEntity(stand.getUUID()) == null,
                    "An occupied retrofit retained its chunk or saved occupant after its fixture ticket closed");
        }).thenExecute(() -> {
            h.assertTrue(ticketChunks(course, FIXTURE_TICKET.toString()).isEmpty(), "Fixture kept its old chunk ticket");
            lease[0] = NovalisRoomVisit.reserveShipArrival(viewer, ShipTravelNetwork.RILGAR, UUID.randomUUID());
            h.assertTrue(lease[0] != null, "Could not prepare the native city pose again");
            assertTickets(h, course, Set.of(column));
        }).thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(course.getChunkSource().getChunkNow(column.x, column.z) != null
                            && course.areEntitiesLoaded(column.toLong())
                            && course.getEntity(stand.getUUID()) != null,
                    "The saved occupant and old void have not reloaded");
        }).thenExecute(() -> {
            var reloaded = course.getChunkSource().getChunkNow(column.x, column.z);
            var occupant = course.getEntity(stand.getUUID());
            h.assertTrue(reloaded != oldChunk && !lease[0].ready() && reloaded.getBlockState(pos).isAir(),
                    "The occupied chunk failed to unload or unexpectedly settled upon reload");
            occupant.setPos(76.5, 65, 138.5);
        }).thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(lease[0].ready(), "The city arrival did not become ready after the occupant moved");
        }).thenExecute(() -> {
            try (var arrival = lease[0]) {
                h.assertTrue(NovalisRoomVisit.checkShipArrival(viewer, ShipTravelNetwork.RILGAR)
                                == NovalisRoomVisit.Result.OK && course.getEntity(stand.getUUID()).isAlive(),
                        "A moved occupant or the settled city support blocked the exact arrival");
                course.getEntity(stand.getUUID()).discard();
            }
            assertTickets(h, course, Set.of());
            System.out.println("RILGAR OCCUPIED LEGACY: deferred without a ticket, unloaded, reloaded and became safe after movement");
        }).thenSucceed();
    }

    private static void verifyRilgarUpgrade(GameTestHelper h, ServerLevel course, boolean restart, Runnable complete) {
        var oldLanding = BlockPos.containing(RilgarCity.LANDING);
        var editedDockCell = new BlockPos(100, 54, 60);
        var untouchedNeighbor = editedDockCell.north();
        var removableCityTile = new BlockPos(66, 54, 133);
        var raceEdit = new BlockPos(4, 67, 0);
        var originalDeck = new BlockPos(0, 64, 0);
        var chunks = List.of(new ChunkPos(oldLanding), new ChunkPos(editedDockCell), new ChunkPos(raceEdit));
        for (var chunk : chunks) {
            course.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 0, chunk);
            course.getChunk(chunk.x, chunk.z);
        }
        if (!restart) {
            h.assertTrue(!RilgarCityUpgrade.settled(course, course.getChunkAt(oldLanding))
                            && !RilgarCityUpgrade.settled(course, course.getChunkAt(editedDockCell))
                            && course.getBlockState(oldLanding).isAir()
                            && course.getBlockState(editedDockCell).is(Blocks.DIAMOND_BLOCK)
                            && course.getBlockState(raceEdit).is(Blocks.EMERALD_BLOCK),
                    "Expected a pre-extension beta save with void at the landing and both edit sentinels");
        }
        h.startSequence().thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(chunks.stream().allMatch(pos -> {
                var chunk = course.getChunkSource().getChunkNow(pos.x, pos.z);
                return chunk != null && RilgarCityUpgrade.settled(course, chunk);
            }), "Old city chunk extension has not settled");
        }).thenExecute(() -> {
            h.assertTrue(!course.getBlockState(oldLanding).isAir()
                            && course.getBlockState(editedDockCell).is(Blocks.DIAMOND_BLOCK)
                            && course.getBlockState(untouchedNeighbor).isAir(),
                    "Retrofit missed the empty landing or modified the edited feature chunk");
            h.assertTrue(course.getBlockState(originalDeck).getBlock() instanceof RilgarTrackBlock
                            && course.getBlockState(raceEdit).is(Blocks.EMERALD_BLOCK),
                    "Retrofit changed the original track or a saved course edit");
            if (restart) {
                h.assertTrue(course.getBlockState(removableCityTile).isAir(), "Reload repaired a deliberate city edit");
            } else {
                h.assertTrue(!course.getBlockState(removableCityTile).isAir(), "The empty city chunk was only partly added");
                course.setBlockAndUpdate(removableCityTile, Blocks.AIR.defaultBlockState());
            }
            chunks.forEach(pos -> course.getChunkSource().removeRegionTicket(FIXTURE_TICKET, pos, 0, pos));
            h.assertTrue(ticketChunks(course, FIXTURE_TICKET.toString()).isEmpty(), "Upgrade fixture retained its tickets");
            System.out.println("RILGAR " + (restart ? "UPGRADE RESTART" : "LEGACY UPGRADE")
                    + ": old course/edit preserved, untouched landing installed, edited feature skipped");
            complete.run();
        });
    }

    private static Probe probeRilgar(ServerPlayer pilot, Rac1TravelShip ship) {
        var probe = new Probe(seat(ship), ShipTravelNetwork.RILGAR, UUID.randomUUID());
        new ServerboundCustomPayloadPacket(probe).handle(pilot.connection);
        return probe;
    }

    private static void acceptRilgar(GameTestHelper h, ServerPlayer player, Probe probe, Status offer) {
        h.assertTrue(offer.seat().equals(probe.seat()) && offer.route().equals(probe.route())
                && offer.requestId().equals(probe.requestId()), "Rilgar offer lost correlation");
        new ServerboundCustomPayloadPacket(new BlastOff(offer.seat(), offer.route(), offer.requestId(),
                offer.offerId())).handle(player.connection);
        var accepted = latest(player);
        h.assertTrue(accepted != null && accepted.stage() == Stage.ACCEPTED
                && accepted.offerId().equals(offer.offerId()), "Rilgar Blast Off was not accepted: " + accepted);
        new ServerboundCustomPayloadPacket(new Presentation(accepted.seat(), accepted.route(),
                accepted.requestId(), accepted.offerId(), true)).handle(player.connection);
        h.assertTrue(player.isPassenger(), "Presentation completion moved the pilot before the server clock");
    }

    private static void tryRilgarReturn(GameTestHelper h, ServerPlayer pilot) {
        var overworld = h.getLevel();
        var course = pilot.serverLevel();
        var saved = context(pilot).copy();
        var berth = berth(pilot);
        var halo = travelHalo(pilot, berth);
        var block = BlockPos.containing(berth);
        h.assertTrue(halo.stream().anyMatch(pos -> overworld.getChunkSource().getChunkNow(pos.x, pos.z) == null),
                "Reader did not test a cold return halo");
        var sink = (PacketSink) connection(pilot);
        var departure = pilot.position();
        boolean cityDeparture = RilgarCity.nearReturnMarker(departure);
        acknowledgeTeleport(pilot, sink);
        pilot.setOnGround(true);
        h.assertTrue(command(pilot, "return") == 1, "Restart visitor could not request their own return");
        assertTickets(h, overworld, halo);
        h.startSequence().thenWaitUntil(() -> awaitTicketsClosed(h, overworld)).thenExecute(() -> {
            h.assertTrue(pilot.serverLevel() == course && saved.equals(context(pilot))
                    && overworld.getBlockState(block).is(Blocks.GLASS)
                    && sink.feedbackKey.equals("command.racmc.rilgar.ship.blocked_return"),
                    "Blocked return moved pilot, consumed ship berth or gave the wrong feedback: " + sink.feedbackKey);
            overworld.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
            pilot.setOnGround(true);
            h.assertTrue(command(pilot, "return") == 1, "Cleared berth could not be retried");
            assertTickets(h, overworld, halo);
            if (cityDeparture) place(pilot, departure.add(.25, 0, 0), 0);
        }).thenWaitUntil(() -> {
            if (cityDeparture) awaitTicketsClosed(h, overworld);
        }).thenExecute(() -> {
            if (cityDeparture) {
                h.assertTrue(pilot.serverLevel() == course && context(pilot).equals(saved)
                                && sink.feedbackKey.equals("command.racmc.rilgar.ship.transfer_denied"),
                        "A moving visitor consumed the saved Overworld berth");
                place(pilot, departure, 0);
                h.assertTrue(command(pilot, "return") == 1, "Still visitor could not retry the same berth");
            }
        }).thenWaitUntil(() -> {
            if (pilot.serverLevel() != overworld) allowBackgroundChunkTime();
            h.assertTrue(pilot.serverLevel() == overworld, "Retry did not return: " + sink.feedback);
        }).thenExecute(() -> {
            var pose = saved.getCompound("overworld");
            h.assertTrue(pilot.position().equals(berth) && pilot.getYRot() == pose.getFloat("yaw")
                    && pilot.getXRot() == pose.getFloat("pitch") && !pilot.getPersistentData().contains(ANCHOR),
                    "Return did not consume the exact saved ship pose");
            assertTickets(h, overworld, Set.of());
            logout(pilot);
            System.out.println("RILGAR SHIP READ: blocked cold berth preserved, exact return and ticket cleanup at " + berth);
        }).thenSucceed();
    }

    private static int command(ServerPlayer player, String action) {
        try {
            return player.server.getCommands().getDispatcher().execute("racmc_rilgar " + action,
                    player.createCommandSourceStack());
        } catch (CommandSyntaxException denied) {
            return 0;
        }
    }

    @GameTest(template = "empty", timeoutTicks = 1400)
    public static void aridiaLifecycle(GameTestHelper h) {
        String stage = System.getProperty("racmc.novalisTravelStage", "check");
        var server = h.getLevel().getServer();
        if (!stage.startsWith("aridia")) {
            if (stage.equals("check") && !NovalisCollisionWorld.identity(server, AridiaLevel.KEY).original()) {
                var pilot = login(h.getLevel(), fresh("AridiaNoMedia"));
                try (var lease = NovalisRoomVisit.reserveShipArrival(pilot, ShipTravelNetwork.ARIDIA, UUID.randomUUID())) {
                    h.assertTrue(lease == null && NovalisRoomVisit.checkShipArrival(pilot, ShipTravelNetwork.ARIDIA)
                                    == NovalisRoomVisit.Result.ROOM_UNAVAILABLE,
                            "Aridia travel must refuse a world without admitted original collision");
                } finally {
                    logout(pilot);
                }
            }
            h.succeed();
            return;
        }
        var aridia = server.getLevel(AridiaLevel.KEY);
        h.assertTrue(aridia != null && NovalisCollisionWorld.identity(server, AridiaLevel.KEY).original()
                        && LevelTriangleMeshes.get(aridia).isPresent(),
                "Fixture requires the original Aridia mesh through normal world startup");
        if (stage.endsWith("Write")) {
            writeAridiaVisit(h, aridia, 0);
        } else {
            readAridiaVisit(h, aridia, 0);
        }
    }

    private static void writeAridiaVisit(GameTestHelper h, ServerLevel aridia, int index) {
        if (index == ARIDIA_VISITORS.size()) {
            h.succeed();
            return;
        }
        var overworld = h.getLevel();
        var pilot = login(overworld, ARIDIA_VISITORS.get(index));
        if (index == 1) pilot.setGameMode(GameType.CREATIVE);
        var port = new BlockPos(514 + 64 * index, 65, 514);
        var portChunk = new ChunkPos(port);
        overworld.getChunkSource().addRegionTicket(FIXTURE_TICKET, portChunk, 2, portChunk);
        var fixtureDeck = new AABB(port).inflate(7, 1, 7);
        h.startSequence().thenWaitUntil(() -> {
            boolean ready = NovalisTerrainSupport.requiredChunks(fixtureDeck).stream()
                    .allMatch(chunk -> overworld.getChunkSource().getChunkNow(chunk.x, chunk.z) != null);
            if (!ready) allowBackgroundChunkTime();
            h.assertTrue(ready, "Aridia fixture berth is loading");
        }).thenExecute(() -> {
            var ship = board(h, pilot, port);
            h.assertTrue(ship.hasRefitCockpit(), "Aridia fixture must use the normal refit cockpit");
            h.startSequence().thenWaitUntil(() -> {
                if (ship.routePose(pilot) == null) allowBackgroundChunkTime();
                h.assertTrue(ship.routePose(pilot) != null, "Refit pilot is not parked");
            }).thenExecute(() -> {
                if (index == 0) {
                    var obstruction = BlockPos.containing(AridiaLevel.ENTRY);
                    var editedChunk = new ChunkPos(obstruction);
                    // Keep the fixture edits resident after each denied offer closes its travel lease.
                    aridia.getChunkSource().addRegionTicket(FIXTURE_TICKET, editedChunk, 2, editedChunk);
                    aridia.setBlockAndUpdate(obstruction, Blocks.GLASS.defaultBlockState());
                    aridiaOffer(h, pilot, ship, status -> {
                        h.assertTrue(status.stage() == Stage.DENIED && status.failure() == Failure.ARRIVAL_BLOCKED
                                        && pilot.getVehicle() == ship && !pilot.getPersistentData().contains(ANCHOR),
                                "Obstructed native offer was not denied: " + status);
                        aridia.setBlockAndUpdate(obstruction, Blocks.AIR.defaultBlockState());
                        h.assertTrue(aridia.getBlockState(obstruction).isAir(), "Fixture did not clear the obstruction");
                        h.startSequence().thenExecuteAfter(1, () -> flyToAridia(h, aridia, pilot, ship, index, true));
                    });
                } else {
                    flyToAridia(h, aridia, pilot, ship, index, false);
                }
            });
        });
    }

    private static void aridiaOffer(GameTestHelper h, ServerPlayer pilot, Rac1TravelShip ship, Consumer<Status> done) {
        var probe = new Probe(seat(ship), ShipTravelNetwork.ARIDIA, UUID.randomUUID());
        var status = new Status[1];
        ShipTravelServer.handle(pilot, connection(pilot), probe);
        h.startSequence().thenWaitUntil(() -> {
            status[0] = latest(pilot);
            if (status[0] == null) allowBackgroundChunkTime();
            h.assertTrue(status[0] != null && status[0].requestId().equals(probe.requestId()),
                    "Awaiting correlated Aridia offer: " + status[0]);
        }).thenExecute(() -> done.accept(status[0]));
    }

    private static void flyToAridia(GameTestHelper h, ServerLevel aridia, ServerPlayer pilot, Rac1TravelShip ship,
                                   int index, boolean occupyAtCommit) {
        aridiaOffer(h, pilot, ship, offer -> {
            h.assertTrue(offer.stage() == Stage.AVAILABLE, "No available Aridia offer: " + offer);
            replay(pilot, offer);
            var accepted = latest(pilot);
            h.assertTrue(accepted != null && accepted.stage() == Stage.ACCEPTED, "Aridia Blast Off refused: " + accepted);
            var occupants = new ArmorStand[1];
            Consumer<EntityMountEvent> occupy = event -> {
                if (!event.isDismounting() || event.getEntityMounting() != pilot || occupants[0] != null) return;
                var feet = AridiaLevel.ENTRY;
                var stand = new ArmorStand(aridia, feet.x, feet.y, feet.z);
                stand.setNoGravity(true);
                if (aridia.addFreshEntity(stand)) occupants[0] = stand;
            };
            if (occupyAtCommit) NeoForge.EVENT_BUS.addListener(occupy);
            ShipTravelServer.handle(pilot, connection(pilot), new Presentation(accepted.seat(), accepted.route(),
                    accepted.requestId(), accepted.offerId(), true));
            h.assertTrue(pilot.getVehicle() == ship, "Aridia presentation skipped the cinematic window");
            h.startSequence().thenExecuteAfter(ShipTravelNetwork.MIN_TRAVEL_TICKS + 3, () -> {
                var result = latest(pilot);
                if (occupyAtCommit) {
                    NeoForge.EVENT_BUS.unregister(occupy);
                    h.assertTrue(occupants[0] != null && result != null && result.stage() == Stage.CANCELLED
                                    && result.failure() == Failure.ARRIVAL_BLOCKED && pilot.getVehicle() == ship
                                    && !pilot.getPersistentData().contains(ANCHOR),
                            "Last native check did not stop occupied arrival: " + result);
                    occupants[0].discard();
                    flyToAridia(h, aridia, pilot, ship, index, false);
                    var editedChunk = new ChunkPos(BlockPos.containing(AridiaLevel.ENTRY));
                    aridia.getChunkSource().removeRegionTicket(FIXTURE_TICKET, editedChunk, 2, editedChunk);
                    return;
                }
                h.assertTrue(result != null && result.stage() == Stage.ARRIVED && pilot.serverLevel() == aridia
                                && pilot.position().equals(AridiaLevel.ENTRY)
                                && Math.abs(pilot.getYRot() - AridiaLevel.ENTRY_YAW) < 1E-4
                                && !pilot.isPassenger() && !ship.isVehicle() && ship.level() == h.getLevel(),
                        "Expected exact native Aridia arrival: " + result + " / " + pilot.position());
                h.assertTrue("aridia_landing".equals(context(pilot).getString("route")), "Missing saved Aridia route");
                h.getLevel().setBlockAndUpdate(BlockPos.containing(berth(pilot)), Blocks.GLASS.defaultBlockState());
                if (index == 1 || !aridiaCheckpointStage()) {
                    if (index == 1) place(pilot, Vec3.atBottomCenterOf(AridiaLevel.DEPARTURE_MARKER.above()), 90);
                    logout(pilot);
                    writeAridiaVisit(h, aridia, index + 1);
                } else {
                    var checkpointChunks = travelHalo(pilot, ARIDIA_CHECKPOINT);
                    acknowledgeTeleport(pilot, sink(pilot));
                    for (var chunk : checkpointChunks) aridia.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 2, chunk);
                    h.startSequence().thenWaitUntil(() -> {
                        allowBackgroundChunkTime();
                        h.assertTrue(checkpointChunks.stream().allMatch(pos -> aridia.areEntitiesLoaded(pos.toLong())),
                                "Canyon checkpoint halo still loading");
                    }).thenExecute(() -> {
                        walkIntoAridiaCheckpoint(h, pilot, aridia);
                        logout(pilot);
                        writeAridiaVisit(h, aridia, index + 1);
                    });
                }
            });
        });
    }

    private static void readAridiaVisit(GameTestHelper h, ServerLevel aridia, int index) {
        if (index == ARIDIA_VISITORS.size()) {
            h.succeed();
            return;
        }
        var overworld = h.getLevel();
        var pilot = login(overworld, ARIDIA_VISITORS.get(index));
        if (index == 1) pilot.setGameMode(GameType.CREATIVE);
        var saved = context(pilot).copy();
        var berth = berth(pilot);
        var obstruction = BlockPos.containing(berth);
        var markerTop = Vec3.atBottomCenterOf(AridiaLevel.DEPARTURE_MARKER.above());
        h.assertTrue(pilot.serverLevel() == aridia && "aridia_landing".equals(saved.getString("route")),
                "Native save did not restore the typed Aridia visit");
        var sink = (PacketSink) connection(pilot);
        acknowledgeTeleport(pilot, sink);
        aridia.getChunkSource().move(pilot);
        h.startSequence().thenWaitUntil(() -> {
            awaitTicketsClosed(h, aridia);
            h.assertTrue(pilot.serverLevel() == aridia && saved.equals(context(pilot)),
                    "A supported Aridia visit did not resume after restart");
            boolean ready = travelHalo(pilot, markerTop).stream().allMatch(pos ->
                    aridia.getChunkSource().getChunkNow(pos.x, pos.z) != null && aridia.areEntitiesLoaded(pos.toLong()));
            if (!ready) allowBackgroundChunkTime();
            h.assertTrue(ready, "The restarted visitor is still loading the native marker halo");
        }).thenExecute(() -> {
            if (index == 0 && aridiaCheckpointStage()) {
                h.assertTrue("aridia/canyon".equals(saved.getString("checkpoint")), "Aridia checkpoint did not survive restart");
                pilot.kill();
                var respawned = clientRespawn(pilot);
                h.assertTrue(respawned.serverLevel() == aridia && respawned.position().equals(ARIDIA_CHECKPOINT)
                                && context(respawned).equals(saved),
                        "Restarted Aridia visitor did not respawn at the authored canyon checkpoint: " + respawned.position());
                returnAridiaVisitor(h, aridia, index, respawned, markerTop, obstruction, berth, saved);
            } else {
                returnAridiaVisitor(h, aridia, index, pilot, markerTop, obstruction, berth, saved);
            }
        });
    }

    private static boolean aridiaCheckpointStage() {
        return System.getProperty("racmc.novalisTravelStage", "").startsWith("aridiaCheckpoint");
    }

    private static void returnAridiaVisitor(GameTestHelper h, ServerLevel aridia, int index, ServerPlayer pilot,
                                            Vec3 markerTop, BlockPos obstruction, Vec3 berth, CompoundTag saved) {
        var overworld = h.getLevel();
        var sink = sink(pilot);
        use(h, pilot, markerTop);
        h.assertTrue(sink.feedback.isBlank(), "Aridia marker refused the return request: " + sink.feedback);
        assertTickets(h, overworld, travelHalo(pilot, berth));
        var editedChunk = new ChunkPos(obstruction);
        overworld.getChunkSource().addRegionTicket(FIXTURE_TICKET, editedChunk, 2, editedChunk);
        h.startSequence().thenWaitUntil(() -> awaitTicketsClosed(h, overworld)).thenExecute(() -> {
            h.assertTrue(pilot.serverLevel() == aridia && saved.equals(context(pilot))
                            && overworld.getBlockState(obstruction).is(Blocks.GLASS)
                            && sink.feedback.contains("Aridia return anchor"),
                    "Obstructed Aridia return erased the visit or overwrote the block");
            overworld.setBlockAndUpdate(obstruction, Blocks.AIR.defaultBlockState());
            use(h, pilot, markerTop);
            overworld.getChunkSource().removeRegionTicket(FIXTURE_TICKET, editedChunk, 2, editedChunk);
            h.startSequence().thenWaitUntil(() -> {
                if (pilot.serverLevel() != overworld) allowBackgroundChunkTime();
                h.assertTrue(pilot.serverLevel() == overworld, "Awaiting exact Aridia berth retry");
            }).thenExecute(() -> {
                assertOverworld(h, pilot, berth);
                h.assertTrue(berth.equals(pilot.position()), "Aridia return shifted the exact berth");
                logout(pilot);
                readAridiaVisit(h, aridia, index + 1);
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 700)
    public static void kerwanLifecycle(GameTestHelper h) {
        var stage = System.getProperty("racmc.novalisTravelStage", "check");
        if (!stage.startsWith("kerwan") || stage.equals("kerwanWallCompatibility") || stage.equals("kerwanLedgeDispatch")
                || stage.startsWith("kerwanOriginalLowerWall")) {
            h.succeed();
            return;
        }
        ServerLevel overworld = h.getLevel();
        ServerLevel city = overworld.getServer().getLevel(KerwanLevel.LEVEL);
        h.assertTrue(city != null, "Missing production Kerwan dimension");
        if (stage.equals("kerwanCableWiring")) {
            kerwanCableWiring(h, city);
            return;
        }
        if (stage.startsWith("kerwanOriginal")) {
            h.assertTrue(LevelTriangleMeshes.get(city).isPresent()
                            && NovalisCollisionWorld.identity(overworld.getServer(), KerwanLevel.LEVEL).original(),
                    "This fixture requires the admitted original Kerwan profile");
        }
        ServerPlayer pilot = login(overworld, KERWAN_VISITOR);
        if (stage.startsWith("kerwanOriginal") && stage.endsWith("Creative")) pilot.setGameMode(GameType.CREATIVE);
        if (stage.startsWith("kerwanOriginalHelga") || stage.startsWith("kerwanOriginalCable")) {
            // Fixture starting equipment, equivalent to carrying the normal tool into Kerwan.
            pilot.getInventory().setItem(17, new ItemStack(RacMcItems.OMNIWRENCH.get()));
        }
        var arrivalChunks = travelHalo(pilot, KerwanLevel.ARRIVAL);
        if (stage.equals("kerwanRead")) {
            h.assertTrue(pilot.serverLevel() == city && "kerwan_landing".equals(context(pilot).getString("route")),
                    "Native save did not restore the Kerwan visit");
            h.startSequence().thenWaitUntil(() -> awaitTicketsClosed(h, city))
                    .thenExecute(() -> {
                        var saved = context(pilot).copy();
                        pilot.kill();
                        var respawned = clientRespawn(pilot);
                        h.assertTrue(respawned.serverLevel() == city && respawned.position().equals(KerwanLevel.ARRIVAL)
                                        && context(respawned).equals(saved), "Kerwan death did not restore the exact landing");
                        tryKerwanReturn(h, respawned, true);
                    });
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
                        checkKerwanTerrain(h, pilot, stage);
                    });
        });
    }

    private static void checkKerwanTerrain(GameTestHelper h, ServerPlayer pilot, String stage) {
        boolean original = stage.startsWith("kerwanOriginal");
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
            var route = new ArrayList<>(List.of(KerwanLevel.ARRIVAL, new Vec3(.5, 65, -17.5),
                    new Vec3(.5, 64.25, -20.5), new Vec3(.5, 62.75, -23.5), new Vec3(.5, 61.5, -28.5),
                    new Vec3(-1.5, 61.5, -32.5), new Vec3(.5, 61.5, -28.5), new Vec3(-9.5, 61, -28.5),
                    new Vec3(-15.5, 60.25, -29.5), new Vec3(-18.5, 60.25, -30.5),
                    new Vec3(-20.5, 60.5, -30.5), new Vec3(-23.5, 60.75, -30.5), new Vec3(-28.5, 60.25, -30.5)));
            if (original) {
                // R42's last supported point is in front of course greeter #942 / UID 870.
                route.add(KerwanLevel.sourceToWorld(224, 143, 48));
            }
            double heightTolerance = original ? .85 : .75;
            walkKerwan(h, pilot, route, heightTolerance);
            if (original) {
                var greeter = KerwanLevel.sourceToWorld(222.8500061, 142.9299927, 48.0289993);
                h.assertTrue(pilot.position().distanceToSqr(greeter) < 1 && pilot.onGround(),
                        "Could not walk from the original landing to the course greeter's apron");
                if (stage.startsWith("kerwanOriginalHelga")) {
                    KerwanHelgaCourseFixture.verifyFront(h, pilot, stage.startsWith("kerwanOriginalHelgaCourse"));
                    if (stage.startsWith("kerwanOriginalHelgaCourse")) return;
                }
                if (stage.startsWith("kerwanOriginalCable")) {
                    chunks.forEach(pos -> city.getChunkSource().removeRegionTicket(FIXTURE_TICKET, pos, 0, pos));
                    var witness = KerwanHelgaCourseFixture.prePurchaseCable(stage.startsWith("kerwanOriginalCable0") ? 0 : 1);
                    isolatedOriginalCable(h, pilot, witness);
                    return;
                }
            }
            walkKerwan(h, pilot, route.reversed(), heightTolerance);
            walkKerwan(h, pilot, List.of(KerwanLevel.ARRIVAL, KerwanLevel.DEPARTURE), heightTolerance);
            if (original) {
                returnFromOriginalKerwanApproach(h, pilot, chunks);
                return;
            }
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

    private static void returnFromOriginalKerwanApproach(GameTestHelper h, ServerPlayer pilot, Set<ChunkPos> chunks) {
        var city = pilot.serverLevel();
        var overworld = h.getLevel();
        var saved = context(pilot).copy();
        var berth = berth(pilot);
        pilot.setXRot(90);
        Vec3 eye = pilot.getEyePosition();
        var hit = city.clip(new ClipContext(eye, eye.add(pilot.getLookAngle().scale(3)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, pilot));
        h.assertTrue(hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(KerwanLevel.DEPARTURE_FLOOR)
                        && pilot.gameMode.useItemOn(pilot, city, pilot.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                        .consumesAction(), "Walked to the original Kerwan return marker but could not use it");
        chunks.forEach(pos -> city.getChunkSource().removeRegionTicket(FIXTURE_TICKET, pos, 0, pos));
        h.startSequence().thenWaitUntil(() -> {
            if (pilot.serverLevel() != overworld) allowBackgroundChunkTime();
            h.assertTrue(pilot.serverLevel() == overworld, "Original Kerwan return did not reach the Overworld");
        }).thenExecute(() -> {
            h.assertTrue(pilot.position().equals(berth)
                            && pilot.getYRot() == saved.getCompound("overworld").getFloat("yaw")
                            && pilot.getXRot() == saved.getCompound("overworld").getFloat("pitch")
                            && !pilot.getPersistentData().contains(ANCHOR),
                    "Original Kerwan return did not use and consume the exact saved berth");
            logout(pilot);
        }).thenSucceed();
    }

    private static void isolatedOriginalCable(GameTestHelper h, ServerPlayer pilot,
                                               KerwanHelgaCourseFixture.CableWitness witness) {
        var city = pilot.serverLevel();
        var sink = (PacketSink) connection(pilot);
        var span = new AABB(witness.entry(), witness.landing()).inflate(2);
        var start = new ChunkPos(BlockPos.containing(span.minX, span.minY, span.minZ));
        var end = new ChunkPos(BlockPos.containing(span.maxX, span.maxY, span.maxZ));
        Set<ChunkPos> chunks = new HashSet<>();
        for (int x = start.x; x <= end.x; x++) {
            for (int z = start.z; z <= end.z; z++) {
                var at = new ChunkPos(x, z);
                city.getChunkSource().addRegionTicket(FIXTURE_TICKET, at, 0, at);
                chunks.add(at);
            }
        }
        h.startSequence().thenWaitUntil(() -> {
            boolean ready = chunks.stream().allMatch(pos -> city.getChunkSource().getChunkNow(pos.x, pos.z) != null
                    && city.areEntitiesLoaded(pos.toLong()));
            if (!ready) allowBackgroundChunkTime();
            h.assertTrue(ready, "Isolated cable corridor has not loaded");
        }).thenExecute(() -> {
            KerwanHelgaCourseFixture.verifyEquipment(h, pilot);
            System.out.printf("P173_COURSE_ISOLATED_RELOCATION cable=%d reachedFrom=QWARK_APRON%n", witness.row());
            pilot.teleportTo(witness.entry().x, witness.entry().y, witness.entry().z);
            acknowledgeTeleport(pilot, sink);
            pilot.setYRot(witness.yaw());
            pilot.setOnGround(true);
            pilot.jumpFromGround();
            var wrench = pilot.getInventory().getItem(17);
            int[] jumpSteps = {0};
            boolean[] slid = {false};
            h.startSequence().thenWaitUntil(() -> {
                if (KerwanCablePose.of(pilot) == KerwanCablePose.IDLE && !slid[0] && jumpSteps[0] < 12) {
                    var delta = pilot.getDeltaMovement();
                    pilot.move(MoverType.SELF, new Vec3(0, delta.y, 0));
                    pilot.setDeltaMovement(0, (delta.y - .08) * .98, 0);
                    jumpSteps[0]++;
                }
                acknowledgeTeleport(pilot, sink);
                pilot.doTick();
                int phase = KerwanCablePose.of(pilot);
                slid[0] |= phase == KerwanCablePose.SLIDE;
                h.assertTrue(slid[0] && phase == KerwanCablePose.IDLE,
                        "Isolated cable " + witness.row() + " has not released: " + pilot.position());
            }).thenExecute(() -> {
                h.assertTrue(pilot.position().distanceToSqr(witness.release()) < .25
                                && pilot.getDeltaMovement().lengthSqr() > .001,
                        "Isolated cable released outside its witnessed envelope or lost momentum");
                verifyIsolatedCableLanding(h, pilot, witness, wrench, chunks);
            });
        });
    }

    private static void verifyIsolatedCableLanding(GameTestHelper h, ServerPlayer pilot,
                                                   KerwanHelgaCourseFixture.CableWitness witness,
                                                   ItemStack wrench, Set<ChunkPos> chunks) {
        var city = pilot.serverLevel();
        h.startSequence().thenWaitUntil(() -> {
            pilot.doTick();
            h.assertTrue(pilot.onGround() && NovalisTerrainSupport.hasSafeSupport(city, pilot, pilot.getBoundingBox()),
                    "Isolated cable " + witness.row() + " has not landed on real support");
        }).thenExecute(() -> {
            h.assertTrue(pilot.position().distanceToSqr(witness.landing()) < 2.25,
                    "Isolated cable missed its witnessed landing: " + pilot.position());
            KerwanHelgaCourseFixture.verifyEquipment(h, pilot);
            h.assertTrue(pilot.getInventory().getItem(17) == wrench && wrench.getCount() == 1
                            && wrench.getDamageValue() == 0,
                    "Isolated cable changed the carried wrench");
            System.out.printf("P173_COURSE_ISOLATED_CABLE_PASS row=%d feet=%s%n", witness.row(), pilot.position());
            chunks.forEach(pos -> city.getChunkSource().removeRegionTicket(FIXTURE_TICKET, pos, 0, pos));
            logout(pilot);
        }).thenSucceed();
    }

    private static void kerwanCableWiring(GameTestHelper h, ServerLevel city) {
        h.assertTrue(LevelTriangleMeshes.get(city).isEmpty(), "Synthetic cable test must start without original media");
        var faces = new ArrayList<TriangleMesh.Triangle>();
        cableFixtureFloor(faces, -96, -86, 104);
        cableFixtureFloor(faces, -51, -42, 99);
        var mesh = new TriangleMesh(faces);
        var start = new Vec3(-91, 106, -106);
        var end = new Vec3(-51, 102, -106);
        KerwanCableLayout.Route route;
        try {
            route = KerwanCableLayout.fit(KerwanLevel.ORIGINAL_COLLISION, mesh, 0, start, end, start.lerp(end, .5), 28);
        } catch (IOException ex) {
            throw new IllegalStateException("Synthetic isolated cable does not fit", ex);
        }
        LevelTriangleMeshes.register(city, mesh);
        KerwanCableTravel.attach(city, mesh, List.of(route));
        Set<ChunkPos> chunks = new HashSet<>();
        for (int x = -7; x <= -3; x++) {
            for (int z = -8; z <= -6; z++) {
                var at = new ChunkPos(x, z);
                city.getChunkSource().addRegionTicket(FIXTURE_TICKET, at, 0, at);
                chunks.add(at);
            }
        }
        h.startSequence().thenWaitUntil(() -> {
            boolean ready = chunks.stream().allMatch(at -> city.getChunkSource().getChunkNow(at.x, at.z) != null
                    && city.areEntitiesLoaded(at.toLong()));
            if (!ready) allowBackgroundChunkTime();
            h.assertTrue(ready, "Synthetic cable region has not loaded");
        }).thenExecute(() -> {
            Vec3 entry = route.entry();
            var profile = fresh("CableVisitor");
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var pilot = new ServerPlayer(city.getServer(), city, profile, cookie.clientInformation());
            var sink = new PacketSink();
            new EmbeddedChannel(sink);
            NetworkRegistry.configureMockConnection(sink);
            pilot.connection = new ServerGamePacketListenerImpl(city.getServer(), sink, pilot, cookie);
            pilot.setGameMode(GameType.SURVIVAL);
            pilot.moveTo(entry.x, entry.y, entry.z, -90, 0);
            city.addNewPlayer(pilot);
            pilot.connection.resetPosition();
            h.assertTrue(pilot.serverLevel() == city, "Synthetic pilot must start in the cable dimension");
            h.startSequence().thenExecuteAfter(1, () -> {
                pilot.setOnGround(true);
                pilot.jumpFromGround();
                pilot.move(MoverType.SELF, new Vec3(0, .75, 0));
                pilot.doTick();
            }).thenExecuteAfter(1, () -> {
                h.assertTrue(!KerwanCableTravel.ownsTravel(pilot), "Unwrenched pilot acquired a live cable");
                var wrench = new ItemStack(RacMcItems.OMNIWRENCH.get());
                pilot.getInventory().setItem(17, wrench);
                var selected = new ItemStack(Items.STONE_AXE);
                pilot.getInventory().setItem(pilot.getInventory().selected, selected);
                var obstruction = BlockPos.containing(route.landing().add(0, .05, 0));
                city.setBlockAndUpdate(obstruction, Blocks.GLASS.defaultBlockState());
                enterFixtureCable(pilot, sink, entry);
                pilot.doTick();
                h.startSequence().thenExecuteAfter(1, () -> {
                    h.assertTrue(!KerwanCableTravel.ownsTravel(pilot), "An edited landing admitted a live cable rider");
                    city.setBlockAndUpdate(obstruction, Blocks.AIR.defaultBlockState());
                    enterFixtureCable(pilot, sink, entry);
                    verifyKerwanCableRide(h, pilot, route, wrench, selected, chunks);
                });
            });
        });
    }

    private static void enterFixtureCable(ServerPlayer pilot, PacketSink sink, Vec3 entry) {
        pilot.teleportTo(entry.x, entry.y + .75, entry.z);
        acknowledgeTeleport(pilot, sink);
        pilot.setYRot(-90);
        pilot.setDeltaMovement(0, .32, 0);
        pilot.setOnGround(false);
    }

    private static void verifyKerwanCableRide(GameTestHelper h, ServerPlayer pilot, KerwanCableLayout.Route route,
                                              ItemStack wrench, ItemStack selected, Set<ChunkPos> chunks) {
        var sink = (PacketSink) connection(pilot);
        var city = pilot.serverLevel();
        int[] lastPose = {KerwanCablePose.IDLE};
        boolean[] slid = {false};
        h.startSequence().thenWaitUntil(() -> {
            acknowledgeTeleport(pilot, sink);
            pilot.doTick();
            int pose = KerwanCablePose.of(pilot);
            if (pose == KerwanCablePose.SLIDE) {
                h.assertTrue(slid[0] || lastPose[0] == KerwanCablePose.GRAB, "Live slide skipped the grab pose");
                var input = new ServerboundMovePlayerPacket.PosRot(pilot.getX() + 1, pilot.getY() + 1,
                        pilot.getZ() + 1, 12, 16, true);
                var accepted = KerwanCableTravel.authoritativePacket(pilot, input);
                h.assertTrue(KerwanCableTravel.ownsTravel(pilot)
                                && Rac1ClankTravel.replace(pilot) == Rac1ClankTravel.Result.OTHER_REPLACEMENT
                                && accepted.getX(0) == pilot.getX() && accepted.getY(0) == pilot.getY()
                                && accepted.getZ(0) == pilot.getZ() && accepted.getYRot(0) == 12,
                        "A live cable must own shared travel and retain accepted feet");
                slid[0] = true;
            }
            lastPose[0] = pose;
            h.assertTrue(slid[0] && pose == KerwanCablePose.IDLE,
                    "Live cable has not completed: position=" + pilot.position() + ", phase=" + pose
                            + ", sawSlide=" + slid[0]);
        }).thenExecute(() -> {
            h.assertTrue(pilot.position().x > route.end().x && pilot.getDeltaMovement().x > 0,
                    "Live release failed to hand native travel forward momentum");
            h.assertTrue(pilot.getInventory().getItem(17) == wrench && wrench.getCount() == 1
                            && wrench.getDamageValue() == 0 && pilot.getMainHandItem() == selected,
                    "Live cable changed the wrench or selected stack");
            System.out.printf("P173_LIVE_CABLE_PASS level=%s release=%s velocity=%s%n", city.dimension().location(),
                    pilot.position(), pilot.getDeltaMovement());
            pilot.discard();
            chunks.forEach(pos -> city.getChunkSource().removeRegionTicket(FIXTURE_TICKET, pos, 0, pos));
        }).thenSucceed();
    }

    private static void cableFixtureFloor(List<TriangleMesh.Triangle> faces, double minX, double maxX, double y) {
        var a = new Vec3(minX, y, -108);
        var b = new Vec3(minX, y, -104);
        var c = new Vec3(maxX, y, -104);
        var d = new Vec3(maxX, y, -108);
        faces.add(new TriangleMesh.Triangle(a, b, c));
        faces.add(new TriangleMesh.Triangle(a, c, d));
    }

    private static void walkKerwan(GameTestHelper h, ServerPlayer pilot, List<Vec3> path, double heightTolerance) {
        var initial = path.getFirst();
        h.assertTrue(pilot.position().subtract(initial).horizontalDistanceSqr() < 1E-10
                        && Math.abs(pilot.getY() - initial.y) < heightTolerance,
                "Kerwan walk must begin at the arrived pose or end of the last leg");
        for (int i = 1; i < path.size(); i++) {
            var start = path.get(i - 1);
            var end = path.get(i);
            int steps = (int) Math.ceil(end.subtract(start).horizontalDistance() * 4);
            for (int step = 1; step <= steps; step++) {
                var expected = start.lerp(end, (double) step / steps);
                pilot.move(MoverType.SELF, new Vec3(expected.x - pilot.getX(), -.08, expected.z - pilot.getZ()));
                pilot.move(MoverType.SELF, new Vec3(0, -1.125, 0));
                h.assertTrue(pilot.position().subtract(expected).horizontalDistanceSqr() < 1E-10
                                && Math.abs(pilot.getY() - expected.y) < heightTolerance && pilot.onGround(),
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
        Set<ChunkPos> actual = ticketChunks(level, "racmc_novalis_arrival");
        // The GameTest structure itself force-loads its unrelated Overworld chunk.
        h.assertTrue(actual.equals(expected)
                        && expected.stream().noneMatch(pos -> level.getForcedChunks().contains(pos.toLong())),
                "Travel lease coverage differs: expected " + expected + ", got " + actual);
    }

    private static Set<ChunkPos> ticketChunks(ServerLevel level, String type) {
        Set<ChunkPos> actual = new HashSet<>();
        try {
            // Fixture-only inspection of native tickets. No production inspection seam or forced chunks.
            var field = DistanceManager.class.getDeclaredField("tickets");
            field.setAccessible(true);
            var rows = (java.util.Map<?, ?>) field.get(level.getChunkSource().chunkMap.getDistanceManager());
            rows.forEach((key, tickets) -> {
                for (Object value : (Iterable<?>) tickets) {
                    if (value instanceof Ticket<?> ticket && ticket.getType().toString().equals(type)) {
                        actual.add(new ChunkPos((Long) key));
                    }
                }
            });
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not inspect native travel tickets", error);
        }
        return actual;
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
        // The dismount body's minimum Z is -19.05; also clear the neighboring lip it overlaps.
        BlockPos.betweenClosedStream(-2, 50, -20, 11, 68, -5)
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

    private static void operatorLifecycle(GameTestHelper h, ServerLevel overworld, boolean original) {
        var player = login(overworld, fresh("NovalisOperator"));
        var stand = new BlockPos(34, 65, 34);
        var feet = new Vec3(34.4375, 65, 34.5625);
        var yaw = 132.25F;
        var pitch = -17.5F;
        overworld.getChunk(stand);
        overworld.setBlockAndUpdate(stand.below(), Blocks.STONE.defaultBlockState());
        place(player, feet, pitch);
        player.setYRot(yaw);
        h.assertTrue(operatorCommand(player, "enter") == 0 && player.serverLevel() == overworld,
                "The entry command admitted a non-operator");
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(player.getGameProfile(), 2, false));

        var vetoCount = new int[1];
        Consumer<EntityTravelToDimensionEvent> veto = event -> {
            if (event.getEntity() == player && event.getDimension().equals(NovalisLevel.LEVEL)) {
                vetoCount[0]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            h.assertTrue(operatorCommand(player, "enter") == 0 && vetoCount[0] == 1
                            && player.serverLevel() == overworld && player.position().equals(feet)
                            && !player.getPersistentData().contains(ANCHOR),
                    "Canceled operator entry changed the player or recorded a visit");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        var exterior = player.server.getLevel(NovalisLevel.LEVEL);
        var landing = BlockPos.containing(NovalisLevel.WORLD_ORIGIN);
        var previous = exterior.getBlockState(landing);
        exterior.setBlockAndUpdate(landing, Blocks.STONE.defaultBlockState());
        h.assertTrue(operatorCommand(player, "enter") == 0 && player.serverLevel() == overworld
                        && !player.getPersistentData().contains(ANCHOR),
                "The entry command used a blocked landing");
        exterior.setBlockAndUpdate(landing, previous);

        h.assertTrue(operatorCommand(player, "enter") == 1 && player.serverLevel() == exterior
                        && player.position().equals(NovalisLevel.WORLD_ORIGIN)
                        && "novalis_landing".equals(context(player).getString("route")) && berth(player).equals(feet),
                "The entry command did not land an on-foot operator on Novalis");
        var other = login(overworld, fresh("NovalisOperator2"));
        var otherFeet = feet.add(0, 0, 2);
        overworld.setBlockAndUpdate(BlockPos.containing(otherFeet).below(), Blocks.STONE.defaultBlockState());
        place(other, otherFeet, 0);
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(other.getGameProfile(), 2, false));
        h.assertTrue(operatorCommand(other, "enter") == 0 && other.serverLevel() == overworld
                        && !other.getPersistentData().contains(ANCHOR),
                "The entry command used the occupied landing");
        logout(other);

        use(h, player, EXTERIOR_PAD);
        assertLinkedRoom(h, player);
        if (original) verifyOriginalRoom(h, player);
        blockPartnerAndRetry(h, player);
        if (original) verifyRoomEdits(h, player);
        depart(h, player);
        assertOverworld(h, player, feet);
        h.assertTrue(player.position().equals(feet) && player.getYRot() == yaw && player.getXRot() == pitch,
                "Operator round trip did not restore the exact saved pose");

        h.assertTrue(operatorCommand(player, "enter_gold_room") == 1 && player.serverLevel().dimension().equals(NovalisGoldRoom.LEVEL),
                "The explicit operator shortcut did not go directly to the Gold Room");
        var saved = context(player).copy();
        var room = player.serverLevel();
        var arrival = player.position();
        acknowledgeTeleport(player, sink(player));
        var chunks = travelHalo(player, arrival);
        h.startSequence().thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(chunks.stream().allMatch(pos -> room.areEntitiesLoaded(pos.toLong())),
                    "Gold Room respawn halo still loading");
        }).thenExecute(() -> {
            player.kill();
            var replacement = clientRespawn(player);
            h.assertTrue(replacement.serverLevel() == room && replacement.position().equals(arrival)
                            && context(replacement).equals(saved),
                    "Gold Room death did not restore its legacy visit and room landing");
            use(h, replacement, GOLD_PAD);
            assertOverworld(h, replacement, feet);
            h.assertTrue(replacement.position().equals(feet) && replacement.getYRot() == yaw && replacement.getXRot() == pitch,
                    "Gold Room death changed the original Overworld pose");
            logout(replacement);
            System.out.println("NOVALIS_OPERATOR_ROUND_TRIP_PASS");
        }).thenSucceed();
    }

    private static void verifyOriginalRoom(GameTestHelper h, ServerPlayer player) {
        var room = player.serverLevel();
        var mesh = LevelTriangleMeshes.get(room).orElseThrow();
        h.assertTrue(mesh.size() == 1152, "Wrong room mesh size");
        long blocks = BlockPos.betweenClosedStream(-16, 63, -16, 15, 70, 15)
                .filter(pos -> !room.getBlockState(pos).isAir()).count();
        h.assertTrue(blocks == 5, "Generated room blocks: " + blocks);
        var origin = player.position();
        h.assertTrue(origin.y > 65 && origin.y < 65.01 && !mesh.overlaps(player.getBoundingBox()),
                "The entry is not clear over the baked center floor");

        walkOriginalRoom(h, player, new Vec3(6.4375, 65, 1));
        walkOriginalRoom(h, player, new Vec3(6.4375, 65, -1.25));
        h.assertTrue(player.getY() > 65.04, "North route did not reach the raised rim across Z=0");
        walkOriginalRoom(h, player, new Vec3(6.4375, 65, 1));
        walkOriginalRoom(h, player, origin);
        walkOriginalRoom(h, player, new Vec3(8.5, 65, 4.05));
        walkOriginalRoom(h, player, new Vec3(12.85, 65, 4.05));
        h.assertTrue(player.getY() > 65.04, "East route did not reach the raised rim");
        walkOriginalRoom(h, player, new Vec3(8.5, 65, 4.05));
        walkOriginalRoom(h, player, origin);

        for (var weapon : GOLD_CASE_ORDER) {
            var offer = openOriginalCase(h, player, weapon);
            h.assertTrue(offer.normalPrice() == weapon.normalBoltPrice() && offer.goldPrice() == 4
                            && offer.blockingStatus() == NovalisGoldCaseNetwork.Status.MISSING_BASE,
                    "Wrong original case quote: " + offer);
        }
        var survival = Rac1GoldWeapon.BLASTER;
        var creative = Rac1GoldWeapon.MORPH_O_RAY;
        fundGoldCase(player, survival);
        aimGoldCase(player, survival, 2.2, 0);
        useOriginalCase(player, creative);
        h.assertTrue(sink(player).goldOffer == null, "A request selected a case different from the first hit");
        var denied = openOriginalCase(h, player, survival);
        var eye = player.getEyePosition();
        var obstruction = BlockPos.containing(eye.add(player.getLookAngle().scale(.8)));
        var previous = room.getBlockState(obstruction);
        room.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        expectGoldResult(h, player, denied, NovalisGoldCaseNetwork.Status.BLOCKED);
        room.setBlockAndUpdate(obstruction, previous);
        assertGoldState(h, player, survival, false, survival.normalBoltPrice(), 4);

        var first = openOriginalCase(h, player, survival);
        expectGoldResult(h, player, first, NovalisGoldCaseNetwork.Status.PURCHASED);
        expectGoldResult(h, player, first, NovalisGoldCaseNetwork.Status.STALE);
        assertGoldState(h, player, survival, true, 0, 0);

        player.setGameMode(GameType.CREATIVE);
        fundGoldCase(player, creative);
        expectGoldResult(h, player, openOriginalCase(h, player, creative), NovalisGoldCaseNetwork.Status.PURCHASED);
        assertGoldState(h, player, creative, true, 0, 0);
        System.out.println("NOVALIS_ORIGINAL_ROOM_PASS routes=2x2 cases=10 survival=1 creative=1 padBlocks=" + blocks);
    }

    private static void verifyRoomEdits(GameTestHelper h, ServerPlayer player) {
        var room = player.server.getLevel(NovalisGoldRoom.LEVEL);
        var pad = BlockPos.containing(NovalisGoldRoom.PAD_POSITION).east();
        var marker = room.getBlockState(pad);
        h.assertTrue(!marker.isAir(), "Missing generated edge of the pad");
        var edit = new BlockPos(-1, 66, -2);
        room.setBlockAndUpdate(pad, Blocks.AIR.defaultBlockState());
        room.setBlockAndUpdate(edit, Blocks.STONE.defaultBlockState());
        use(h, player, EXTERIOR_PAD);
        h.assertTrue(player.serverLevel().dimension().equals(NovalisLevel.LEVEL) && room.getBlockState(pad).isAir()
                        && room.getBlockState(edit).is(Blocks.STONE),
                "Room admission overwrote an edit or used a removed pad");
        room.setBlockAndUpdate(pad, marker);
        use(h, player, EXTERIOR_PAD);
        assertLinkedRoom(h, player);
        h.assertTrue(room.getBlockState(edit).is(Blocks.STONE), "Room entry overwrote an unrelated edit");
        room.setBlockAndUpdate(edit, Blocks.AIR.defaultBlockState());
        use(h, player, GOLD_PAD);
        h.assertTrue(player.serverLevel().dimension().equals(NovalisLevel.LEVEL), "Edited room did not return after retry");
    }

    private static Offer openOriginalCase(GameTestHelper h, ServerPlayer player, Rac1GoldWeapon weapon) {
        // The real block picker finds no display block here; use the non-block case payload.
        var hit = aimGoldCase(player, weapon, 1.8, .25);
        h.assertTrue(hit.getType() == HitResult.Type.MISS, "A removed case proxy is still pickable");
        useOriginalCase(player, weapon);
        var offer = sink(player).goldOffer;
        sink(player).goldOffer = null;
        h.assertTrue(offer != null && offer.weapon() == weapon, "No original case offer for " + weapon);
        return offer;
    }

    private static void useOriginalCase(ServerPlayer player, Rac1GoldWeapon weapon) {
        NetworkRegistry.handleModdedPayload(player.connection,
                new ServerboundCustomPayloadPacket(new NovalisGoldCaseNetwork.Use(weapon)));
    }

    private static void walkOriginalRoom(GameTestHelper h, ServerPlayer player, Vec3 point) {
        var displacement = point.subtract(player.position()).multiply(1, 0, 1);
        int ticks = Math.max(1, (int) Math.ceil(displacement.length() / .055));
        var step = displacement.scale(1.0 / ticks).add(0, -.09, 0);
        for (int tick = 0; tick < ticks; tick++) player.move(MoverType.SELF, step);
        var error = player.position().subtract(point).multiply(1, 0, 1);
        h.assertTrue(error.lengthSqr() < .025 * .025 && player.onGround(),
                "Room route did not reach " + point + " on foot. Actual: " + player.position());
    }

    private static int operatorCommand(ServerPlayer player, String literal) {
        try {
            return player.server.getCommands().getDispatcher().execute("racmc_novalis " + literal,
                    player.createCommandSourceStack());
        } catch (CommandSyntaxException denied) {
            return 0;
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

    private static ServerPlayer verifyGoldCases(GameTestHelper h, ServerLevel overworld, ServerPlayer pilot,
                                               BlockPos stand) {
        var savedRoute = context(pilot).copy();
        var witness = login(overworld, fresh("NovalisGoldPeer"));
        useAt(witness, GOLD_CASE_CENTERS.getFirst(), InteractionHand.MAIN_HAND);
        h.assertTrue(sink(witness).goldOffer == null, "A room case opened outside the room dimension");
        overworld.getChunk(stand);
        overworld.setBlockAndUpdate(stand.below(), Blocks.STONE.defaultBlockState());
        place(witness, Vec3.atBottomCenterOf(stand), 0);
        witness.server.getPlayerList().getOps().add(new ServerOpListEntry(witness.getGameProfile(), 2, false));
        h.assertTrue(NovalisRoomVisit.tryEnter(witness) == NovalisRoomVisit.Result.OK, "Could not open legacy visit");
        place(witness, new Vec3(8, 65, 6), 0);

        for (var weapon : GOLD_CASE_ORDER) {
            var offer = openGoldCase(h, pilot, weapon, 1.8, .25);
            h.assertTrue(offer.normalPrice() == weapon.normalBoltPrice() && offer.goldPrice() == 4
                            && !offer.owned() && !offer.hasBase() && offer.blockingStatus() == NovalisGoldCaseNetwork.Status.MISSING_BASE
                            && sink(witness).goldOffer == null,
                    "Wrong private initial quote for " + weapon + ": " + offer);
        }

        var weapon = Rac1GoldWeapon.BLASTER;
        fundGoldCase(pilot, weapon);
        fundGoldCase(witness, weapon);
        var hit = aimGoldCase(pilot, weapon, 2.2, -.65);
        pilot.gameMode.useItemOn(pilot, pilot.serverLevel(), pilot.getOffhandItem(), InteractionHand.OFF_HAND, hit);
        h.assertTrue(sink(pilot).goldOffer == null, "Offhand use opened a case");
        var distant = aimGoldCase(pilot, weapon, pilot.blockInteractionRange() + 1.6, 0);
        h.assertTrue(distant.getType() == HitResult.Type.MISS, "Fixture did not aim outside native reach");
        pilot.gameMode.useItemOn(pilot, pilot.serverLevel(), pilot.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        h.assertTrue(sink(pilot).goldOffer == null, "Forged distant hit opened a case");

        var a = openGoldCase(h, pilot, weapon, 2.2, -.65);
        var b = openGoldCase(h, witness, weapon, 2.2, .65);
        h.assertTrue(!a.quoteId().equals(b.quoteId()) && sink(pilot).goldOffer == null && sink(witness).goldOffer == null,
                "The same physical case did not issue independent private quotes");
        expectGoldResult(h, witness, a, NovalisGoldCaseNetwork.Status.STALE);
        goldDecision(witness, b, false);
        expectGoldResult(h, witness, b, NovalisGoldCaseNetwork.Status.STALE);
        goldDecision(pilot, new Decision(a.quoteId(), Rac1GoldWeapon.TESLA_CLAW, true));
        h.assertTrue(sink(pilot).goldResult.status() == NovalisGoldCaseNetwork.Status.STALE,
                "A different case accepted the live quote");

        var level = pilot.serverLevel();
        var obstruction = new BlockPos(6, 66, 3);
        var previous = level.getBlockState(obstruction);
        level.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        expectGoldResult(h, pilot, a, NovalisGoldCaseNetwork.Status.BLOCKED);
        level.setBlockAndUpdate(obstruction, previous);

        var lostAim = openGoldCase(h, pilot, weapon, 2.2, -.65);
        aimGoldCase(pilot, Rac1GoldWeapon.MORPH_O_RAY, 1.8, 0);
        expectGoldResult(h, pilot, lostAim, NovalisGoldCaseNetwork.Status.BLOCKED);

        var vetoed = openGoldCase(h, pilot, weapon, 2.2, -.65);
        Consumer<PlayerInteractEvent.RightClickBlock> veto = event -> {
            if (event.getEntity() == pilot) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            expectGoldResult(h, pilot, vetoed, NovalisGoldCaseNetwork.Status.BLOCKED);
            var aimed = aimGoldCase(pilot, weapon, 2.2, -.65);
            pilot.gameMode.useItemOn(pilot, level, pilot.getMainHandItem(), InteractionHand.MAIN_HAND, aimed);
            h.assertTrue(sink(pilot).goldOffer == null, "Native use opened a case after a permission veto");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        assertGoldState(h, pilot, weapon, false, weapon.normalBoltPrice(), 4);
        var noLongerCarried = openGoldCase(h, pilot, weapon, 2.2, -.65);
        var base = pilot.getInventory().removeItemNoUpdate(9 + weapon.index());
        expectGoldResult(h, pilot, noLongerCarried, NovalisGoldCaseNetwork.Status.MISSING_BASE);
        pilot.getInventory().setItem(9 + weapon.index(), base);
        var successful = openGoldCase(h, pilot, weapon, 2.2, -.65);
        expectGoldResult(h, pilot, successful, NovalisGoldCaseNetwork.Status.PURCHASED);
        h.assertTrue(sink(witness).goldResult == null, "A private purchase was sent to the other player");
        expectGoldResult(h, pilot, successful, NovalisGoldCaseNetwork.Status.STALE);
        assertGoldState(h, pilot, weapon, true, 0, 0);
        assertGoldState(h, witness, weapon, false, weapon.normalBoltPrice(), 4);
        h.assertTrue(openGoldCase(h, pilot, weapon, 2.2, -.65).owned()
                        && !openGoldCase(h, witness, weapon, 2.2, .65).owned() && savedRoute.equals(context(pilot)),
                "Purchased status leaked to another player or modified the travel record");
        place(pilot, new Vec3(6.7, 65, 4.65), 0);
        place(witness, new Vec3(7.5, 65, 3.8), 0);
        System.out.println("NOVALIS TEN NATIVE GOLD CASES PASS (ISO-FREE)");
        return witness;
    }

    private static void writePendingGoldOffer(GameTestHelper h, ServerPlayer player) {
        var weapon = Rac1GoldWeapon.BLASTER;
        var next = Rac1GoldWeapon.SUCK_CANNON;
        fundGoldCase(player, weapon);
        fundGoldCase(player, next);
        var purchase = openGoldCase(h, player, weapon, 2.1, 0.3);
        expectGoldResult(h, player, purchase, NovalisGoldCaseNetwork.Status.PURCHASED);
        var pending = openGoldCase(h, player, next, 2.1, .2);
        h.assertTrue(pending.blockingStatus() == null, "Restart writer must leave an eligible quote open");
        try {
            Files.writeString(player.server.getWorldPath(LevelResource.ROOT).resolve("p134-pending-quote.txt"),
                    pending.quoteId().toString());
        } catch (IOException failure) {
            throw new IllegalStateException("Could not save fixture quote ID", failure);
        }
        place(player, new Vec3(6.7, 65, 4.65), 0);
    }

    private static void assertRestartedGoldOffer(GameTestHelper h, ServerPlayer player) {
        var pendingWeapon = Rac1GoldWeapon.SUCK_CANNON;
        UUID quoteId;
        try {
            quoteId = UUID.fromString(Files.readString(
                    player.server.getWorldPath(LevelResource.ROOT).resolve("p134-pending-quote.txt")));
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read fixture quote ID", failure);
        }
        aimGoldCase(player, pendingWeapon, 2.1, .2);
        goldDecision(player, new Decision(quoteId, pendingWeapon, true));
        h.assertTrue(sink(player).goldResult != null
                        && sink(player).goldResult.status() == NovalisGoldCaseNetwork.Status.STALE,
                "Restart restored a stale case confirmation");
        assertGoldState(h, player, Rac1GoldWeapon.BLASTER, true, pendingWeapon.normalBoltPrice(), 4);
        h.assertTrue(!openGoldCase(h, player, pendingWeapon, 2.1, .2).owned(), "Restart purchased the pending weapon");
    }

    private static void fundGoldCase(ServerPlayer player, Rac1GoldWeapon weapon) {
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(weapon.baseItemId()));
        player.getInventory().setItem(9 + weapon.index(), new ItemStack(item));
        player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(2),
                "bolts " + weapon.normalBoltPrice());
        GoldCaseFixtureFunds.collect(player, 4);
    }

    private static void assertGoldState(GameTestHelper h, ServerPlayer player, Rac1GoldWeapon weapon,
                                        boolean owned, long normal, int gold) {
        var level = player.serverLevel();
        var ledger = Rac1BoltLedger.get(level);
        var id = player.getUUID();
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(weapon.baseItemId()));
        h.assertTrue(ledger.ownsGoldWeapon(id, weapon) == owned && ledger.balance(id) == normal
                        && ledger.availableGoldBolts(id, Rac1GoldBoltProgress.collected(level, id)) == gold
                        && player.getInventory().countItem(item) == 1,
                "Gold result changed the wrong entitlement, balances, or base stack of " + player.getScoreboardName());
    }

    private static Offer openGoldCase(GameTestHelper h, ServerPlayer player, Rac1GoldWeapon weapon,
                                      double distance, double offset) {
        var hit = aimGoldCase(player, weapon, distance, offset);
        h.assertTrue(hit.getType() == HitResult.Type.BLOCK, "No native case outline for " + weapon);
        player.gameMode.useItemOn(player, player.serverLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        var packet = sink(player).goldOffer;
        sink(player).goldOffer = null;
        h.assertTrue(packet != null && packet.weapon() == weapon && packet.pos().equals(hit.getBlockPos()),
                "Expected case " + weapon + " at " + hit + ", got " + packet);
        return packet;
    }

    private static BlockHitResult aimGoldCase(ServerPlayer player, Rac1GoldWeapon weapon, double distance, double offset) {
        Vec3 center = GOLD_CASE_CENTERS.get(GOLD_CASE_ORDER.indexOf(weapon));
        Vec3 inward = new Vec3(6.78 - center.x, 0, 4.875 - center.z).normalize();
        double height = NovalisGoldRoom.original(player.serverLevel()) ? -.749 : -.75;
        Vec3 feet = center.add(inward.scale(distance)).add(new Vec3(-inward.z, 0, inward.x).scale(offset)).add(0, height, 0);
        place(player, feet, 0);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, center);
        Vec3 eye = player.getEyePosition();
        return player.serverLevel().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(player.blockInteractionRange())),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    private static void expectGoldResult(GameTestHelper h, ServerPlayer player, Offer offer,
                                         NovalisGoldCaseNetwork.Status status) {
        goldDecision(player, offer, true);
        var result = sink(player).goldResult;
        sink(player).goldResult = null;
        h.assertTrue(result != null && result.quoteId().equals(offer.quoteId()) && result.status() == status,
                "Expected " + status + " for " + offer.weapon() + ", got " + result);
    }

    private static void goldDecision(ServerPlayer player, Offer offer, boolean confirm) {
        goldDecision(player, new Decision(offer.quoteId(), offer.weapon(), confirm));
    }

    private static void goldDecision(ServerPlayer player, Decision decision) {
        NetworkRegistry.handleModdedPayload(player.connection, new ServerboundCustomPayloadPacket(decision));
    }

    private static PacketSink sink(ServerPlayer player) {
        return (PacketSink) connection(player);
    }

    private static void legacyAndDeath(GameTestHelper h, ServerLevel overworld, BlockPos stand, Runnable complete) {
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
        openGoldCase(h, legacy, Rac1GoldWeapon.BOMB_GLOVE, 2, 0);
        use(h, legacy, GOLD_PAD);
        assertOverworld(h, legacy, feet);
        place(legacy, feet, 0);
        h.assertTrue(NovalisRoomVisit.tryEnter(legacy) == NovalisRoomVisit.Result.OK, "Could not stage beta ship save");
        context(legacy).putInt("version", 2);
        GameProfile profile = legacy.getGameProfile();
        logout(legacy);
        legacy = login(overworld, profile);
        h.assertTrue(legacy.serverLevel().dimension().equals(NovalisGoldRoom.LEVEL), "Beta save did not rejoin in room");
        openGoldCase(h, legacy, Rac1GoldWeapon.TESLA_CLAW, 2, 0);
        use(h, legacy, GOLD_PAD);
        assertOverworld(h, legacy, feet);
        place(legacy, feet, 0);
        h.assertTrue(NovalisRoomVisit.tryEnter(legacy) == NovalisRoomVisit.Result.OK, "Could not stage death in room");
        acknowledgeTeleport(legacy, sink(legacy));
        var saved = context(legacy).copy();
        var original = legacy;
        var room = original.serverLevel();
        var halo = travelHalo(original, original.position());
        h.startSequence().thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(halo.stream().allMatch(pos -> room.areEntitiesLoaded(pos.toLong())),
                    "Legacy room respawn halo still loading");
        }).thenExecute(() -> {
            original.kill();
            var replacement = clientRespawn(original);
            h.assertTrue(replacement.serverLevel() == room && saved.getInt("version") == 1
                            && context(replacement).equals(saved),
                    "Death lost the legacy room visit: " + replacement.serverLevel().dimension() + " " + context(replacement));
            use(h, replacement, GOLD_PAD);
            assertOverworld(h, replacement, feet);
            logout(replacement);
            complete.run();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 560)
    public static void planetInventory(GameTestHelper h) {
        if (!"planetInventory".equals(System.getProperty("racmc.novalisTravelStage"))) {
            h.succeed();
            return;
        }
        ServerLevel overworld = h.getLevel();
        var server = overworld.getServer();
        var keepRule = overworld.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean startingRule = keepRule.get();
        try {
            keepRule.set(false, server);
            for (var key : List.of(NovalisLevel.LEVEL, NovalisGoldRoom.LEVEL, KerwanLevel.LEVEL,
                    RilgarRaceCourse.LEVEL, AridiaLevel.KEY)) {
                var planet = server.getLevel(key);
                verifyDeathInventory(h, planet, true, GameType.SURVIVAL);
                verifyDeathInventory(h, planet, true, GameType.CREATIVE);
                h.assertTrue(!keepRule.get(), "Planet death changed the server gamerule");
            }
            verifyDeathInventory(h, overworld, false, GameType.SURVIVAL);
            keepRule.set(true, server);
            verifyDeathInventory(h, overworld, true, GameType.SURVIVAL);
            h.assertTrue(keepRule.get(), "Overworld death changed the server gamerule");
        } finally {
            keepRule.set(startingRule, server);
        }
        h.succeed();
    }

    private static void verifyDeathInventory(GameTestHelper h, ServerLevel deathLevel, boolean keeps, GameType mode) {
        ServerLevel overworld = deathLevel.getServer().overworld();
        var player = login(overworld, fresh("DeathInventory"));
        var attacker = login(overworld, fresh("DeathAttacker"));
        if (deathLevel != overworld) {
            // Fixture-only placement isolates the dimension rule from visit admission.
            insertInDeathLevel(player, deathLevel);
            insertInDeathLevel(attacker, deathLevel);
        }
        var feet = new Vec3(8.5, 135, 8.5);
        place(player, feet, 0);
        place(attacker, feet.add(2, 0, 0), 0);
        player.setGameMode(mode);
        player.getInventory().setItem(5, new ItemStack(Items.DIAMOND, 7));
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        player.experienceLevel = 12;
        player.totalExperience = 211;
        player.experienceProgress = .625F;
        player.getFoodData().setFoodLevel(5);
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 600));
        player.tick();
        player.setLastHurtByPlayer(attacker);
        player.kill();
        h.assertTrue(player.isDeadOrDying(), "Fixture did not actually kill " + mode);
        var around = new AABB(feet, feet).inflate(3);
        var drops = deathLevel.getEntitiesOfClass(ItemEntity.class, around);
        var xp = deathLevel.getEntitiesOfClass(ExperienceOrb.class, around);
        h.assertTrue(drops.size() == (keeps ? 0 : 3) && xp.isEmpty() == keeps,
                "Wrong death drops or XP orbs in " + deathLevel.dimension().location() + ": " + drops.size() + "/" + xp.size());
        var replacement = clientRespawn(player);
        h.assertTrue(replacement.serverLevel() == overworld && replacement.gameMode.getGameModeForPlayer() == mode,
                "Unmanaged death did not use the normal Overworld respawn");
        h.assertTrue(replacement.getInventory().getItem(5).getCount() == (keeps ? 7 : 0)
                        && replacement.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET) == keeps
                        && replacement.getOffhandItem().is(Items.SHIELD) == keeps
                        && replacement.experienceLevel == (keeps ? 12 : 0)
                        && replacement.totalExperience == (keeps ? 211 : 0)
                        && replacement.experienceProgress == (keeps ? .625F : 0),
                "Incorrect native restore after death in " + deathLevel.dimension().location());
        h.assertTrue(replacement.getHealth() == replacement.getMaxHealth() && replacement.getFoodData().getFoodLevel() == 20
                        && replacement.getActiveEffects().isEmpty(), "Inventory changed vanilla health/food/effect reset");
        drops.forEach(Entity::discard);
        xp.forEach(Entity::discard);
        if (attacker.serverLevel() != overworld) insertInDeathLevel(attacker, overworld);
        logout(attacker);
        logout(replacement);
    }

    private static void insertInDeathLevel(ServerPlayer player, ServerLevel level) {
        player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.CHANGED_DIMENSION);
        player.revive();
        player.setServerLevel(level);
        level.addDuringTeleport(player);
    }

    private static ServerPlayer clientRespawn(ServerPlayer previous) {
        previous.connection.handleClientCommand(new ServerboundClientCommandPacket(
                ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var replacement = previous.server.getPlayerList().getPlayer(previous.getUUID());
        if (replacement == null || replacement == previous) throw new IllegalStateException("No native respawn clone");
        acknowledgeTeleport(replacement, sink(replacement));
        return replacement;
    }

    @GameTest(template = "empty", timeoutTicks = 900)
    public static void planetRespawn(GameTestHelper h) {
        var stage = System.getProperty("racmc.novalisTravelStage");
        if (!"planetWrite".equals(stage) && !"planetRead".equals(stage)) {
            h.succeed();
            return;
        }
        ServerLevel overworld = h.getLevel();
        ServerLevel novalis = overworld.getServer().getLevel(NovalisLevel.LEVEL);
        var player = login(overworld, PLANET_VISITOR);
        BlockPos support = BlockPos.containing(PLANET_BERTH).below();
        if ("planetRead".equals(stage)) {
            h.assertTrue(player.serverLevel() == overworld && context(player).getBoolean("recovering")
                            && berth(player).equals(PLANET_BERTH) && player.getRespawnPosition().equals(PLAYER_SPAWN),
                    "The saved recovery or vanilla spawn did not survive a fresh server");
            h.assertTrue(overworld.getBlockState(support).isAir(), "Fixture obstruction did not survive restart");
            recoveryCommand(player);
            h.assertTrue(context(player).getBoolean("recovering"), "Blocked recovery consumed the saved berth");
            overworld.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
            recoveryCommand(player);
            h.assertTrue(player.position().equals(PLANET_BERTH) && player.getYRot() == 37.5F
                            && player.getXRot() == -13.25F && !player.getPersistentData().contains(ANCHOR),
                    "Recovery changed saved feet/angles or did not commit: " + player.position() + " "
                            + player.getYRot() + " " + player.getXRot());
            logout(player);
            h.succeed();
            return;
        }

        overworld.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(player.getGameProfile(), 2, false));
        player.moveTo(PLANET_BERTH.x, PLANET_BERTH.y, PLANET_BERTH.z, 37.5F, -13.25F);
        player.setOnGround(true);
        player.setRespawnPosition(net.minecraft.world.level.Level.OVERWORLD, PLAYER_SPAWN, 55, true, false);
        player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(2),
                "racmc_novalis enter");
        h.assertTrue(player.serverLevel() == novalis && berth(player).equals(PLANET_BERTH)
                        && !context(player).contains("checkpoint"), "Expected a new v4 visit with no checkpoint");
        acknowledgeTeleport(player, sink(player));
        var chunks = travelHalo(player, CRATER_CHECKPOINT);
        var landingHalo = travelHalo(player, NovalisLevel.WORLD_ORIGIN);
        for (var chunk : chunks) novalis.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 2, chunk);
        h.startSequence().thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(chunks.stream().allMatch(pos -> novalis.areEntitiesLoaded(pos.toLong()))
                            && landingHalo.stream().allMatch(pos -> novalis.areEntitiesLoaded(pos.toLong())),
                    "Crater checkpoint or landing halo still loading");
        }).thenExecute(() -> {
            var before = context(player).getCompound("overworld").copy();
            var checkpointBody = player.getDimensions(Pose.STANDING).makeBoundingBox(CRATER_CHECKPOINT);
            h.assertTrue(NovalisTerrainSupport.hasSafeSupport(novalis, player, checkpointBody),
                    "Authored crater checkpoint currently lacks native/original support");
            var approach = CRATER_CHECKPOINT.add(2, 0, 0);
            place(player, approach, 0);
            for (int step = 0; step < 10; step++) {
                player.move(MoverType.SELF, new Vec3(-.2, -.05, 0));
                player.doTick();
            }
            h.assertTrue("novalis/crater".equals(context(player).getString("checkpoint")),
                    "On-foot crater trigger did not enroll: " + player.position() + " " + context(player));
            player.kill();
            var checkpoint = clientRespawn(player);
            assertPlanetPose(h, checkpoint, novalis, CRATER_CHECKPOINT, before);
            h.assertTrue(checkpoint.getYRot() == NovalisLevel.sourceToWorldYaw(-.25802854), "Checkpoint yaw differs");

            var blocked = BlockPos.containing(CRATER_CHECKPOINT);
            var previous = novalis.getBlockState(blocked);
            novalis.setBlockAndUpdate(blocked, Blocks.OBSIDIAN.defaultBlockState());
            checkpoint.kill();
            var landing = clientRespawn(checkpoint);
            assertPlanetPose(h, landing, novalis, NovalisLevel.WORLD_ORIGIN, before);
            h.assertTrue("novalis/crater".equals(context(landing).getString("checkpoint")),
                    "A blocked checkpoint erased its saved reach");
            novalis.setBlockAndUpdate(blocked, previous);
            for (var chunk : chunks) novalis.getChunkSource().removeRegionTicket(FIXTURE_TICKET, chunk, 2, chunk);
            place(landing, new Vec3(258.5, 135, 258.5), 0);
            novalis.getChunkSource().move(landing);
            h.startSequence().thenWaitUntil(() -> {
                allowBackgroundChunkTime();
                h.assertTrue(chunks.stream().anyMatch(pos -> novalis.getChunkSource().getChunkNow(pos.x, pos.z) == null),
                        "Crater checkpoint halo did not unload");
            }).thenExecute(() -> {
                landing.kill();
                var cold = clientRespawn(landing);
                assertPlanetPose(h, cold, novalis, NovalisLevel.WORLD_ORIGIN, before);
                h.assertTrue("novalis/crater".equals(context(cold).getString("checkpoint")),
                        "An unloaded checkpoint erased its saved reach");
                verifyPlanetRecovery(h, cold, before, support);
            });
        });
    }

    private static void verifyPlanetRecovery(GameTestHelper h, ServerPlayer player, CompoundTag before, BlockPos support) {
        var novalis = player.serverLevel();
        var overworld = h.getLevel();
        var landingBlock = BlockPos.containing(NovalisLevel.WORLD_ORIGIN);
        var previous = novalis.getBlockState(landingBlock);
        if (LevelTriangleMeshes.get(novalis).isPresent()) {
            // Fixture-only loss of the admitted mesh binding, while the level and its save still exist.
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(novalis));
            h.assertTrue(!NovalisCollisionWorld.matchesActiveGeometry(novalis), "Fixture left original geometry active");
        } else {
            novalis.setBlockAndUpdate(landingBlock, Blocks.OBSIDIAN.defaultBlockState());
        }
        overworld.setBlockAndUpdate(support, Blocks.AIR.defaultBlockState());
        player.kill();
        var pending = clientRespawn(player);
        h.assertTrue(pending.serverLevel() == overworld && context(pending).getBoolean("recovering")
                        && before.equals(context(pending).getCompound("overworld")),
                "Unsafe local target did not retain the exact recovery berth");
        recoveryCommand(pending);
        h.assertTrue(context(pending).getBoolean("recovering"), "Blocked recovery cleared a visit");
        pending.kill();
        var ordinaryDeath = clientRespawn(pending);
        h.assertTrue(context(ordinaryDeath).getBoolean("recovering") && ordinaryDeath.getRespawnPosition().equals(PLAYER_SPAWN),
                "An ordinary death lost pending recovery or the vanilla spawn");
        novalis.setBlockAndUpdate(landingBlock, previous);
        logout(ordinaryDeath);
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 900)
    public static void novalisCheckpointSites(GameTestHelper h) {
        var stage = System.getProperty("racmc.novalisTravelStage", "check");
        if (!stage.startsWith("novalisSites")) {
            h.succeed();
            return;
        }
        var overworld = h.getLevel();
        var novalis = overworld.getServer().getLevel(NovalisLevel.LEVEL);
        boolean original = stage.equals("novalisSitesOriginal");
        h.assertTrue(NovalisCollisionWorld.identity(overworld.getServer(), NovalisLevel.LEVEL).original() == original
                        && LevelTriangleMeshes.get(novalis).isPresent() == original
                        && NovalisCollisionWorld.matchesActiveGeometry(novalis),
                "Checkpoint probe booted the wrong collision mode");

        var player = login(overworld, PLANET_VISITOR);
        overworld.setBlockAndUpdate(BlockPos.containing(PLANET_BERTH).below(), Blocks.STONE.defaultBlockState());
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(player.getGameProfile(), 2, false));
        player.moveTo(PLANET_BERTH.x, PLANET_BERTH.y, PLANET_BERTH.z, 37.5F, -13.25F);
        player.setOnGround(true);
        player.setRespawnPosition(net.minecraft.world.level.Level.OVERWORLD, PLAYER_SPAWN, 55, true, false);
        player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(2),
                "racmc_novalis enter");
        h.assertTrue(player.serverLevel() == novalis && context(player).getInt("version") == 4
                        && berth(player).equals(PLANET_BERTH) && !context(player).contains("checkpoint"),
                "Expected a new v4 visit with its exact berth and no checkpoint");
        acknowledgeTeleport(player, sink(player));

        // The landing and Chairman use the same feet but distinct source yaw and enrollment.
        var landing = NovalisLevel.sourceToWorld(162.5, 136.39999390, 60);
        var waterworks = NovalisLevel.sourceToWorld(254.51292419, 183.20472717, 95.578125);
        var chairmanAnchor = NovalisNpcSite.CHAIRMAN.anchor();
        var chunks = new HashSet<>(travelHalo(player, landing));
        chunks.addAll(travelHalo(player, NovalisLevel.WORLD_ORIGIN));
        chunks.addAll(travelHalo(player, waterworks));
        chunks.addAll(travelHalo(player, chairmanAnchor));
        for (var chunk : chunks) novalis.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 2, chunk);
        var savedBerth = context(player).getCompound("overworld").copy();
        var visitor = new ServerPlayer[]{player};
        h.startSequence().thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(chunks.stream().allMatch(pos -> novalis.areEntitiesLoaded(pos.toLong())),
                    "Site and landing halos still loading");
        }).thenExecute(() -> {
            player.move(MoverType.SELF, new Vec3(.1, -.05, 0));
            player.doTick();
            visitor[0] = respawnAtNovalisSite(h, player, "novalis/landing", landing, 1.57079637, savedBerth);
            place(visitor[0], chairmanAnchor.add(-4, 1, 0), 0);
            novalis.getChunkSource().move(visitor[0]);
        }).thenWaitUntil(() -> {
            allowBackgroundChunkTime();
            h.assertTrue(!novalis.getEntitiesOfClass(NovalisNpc.class, new AABB(chairmanAnchor, chairmanAnchor).inflate(3),
                    actor -> actor.site() == NovalisNpcSite.CHAIRMAN && actor.isAlive()).isEmpty(),
                    "The authored Chairman has not enrolled at " + chairmanAnchor);
        }).thenExecute(() -> {
            var before = visitor[0];
            var chairman = novalis.getEntitiesOfClass(NovalisNpc.class, new AABB(chairmanAnchor, chairmanAnchor).inflate(3),
                    actor -> actor.site() == NovalisNpcSite.CHAIRMAN && actor.isAlive()).getFirst();
            approachChairman(h, before, chairman);
            var story = StoryServer.get(before.server);
            var lobby = story.open(before, NovalisNpcProgress.CHAIRMAN).orElseThrow();
            useChairman(before, chairman);
            h.assertTrue(story.receipts(before).isEmpty()
                            && "novalis/landing".equals(context(before).getString("checkpoint")),
                    "Chairman bypassed the existing story activity gate");
            h.assertTrue(story.leave(before, lobby), "Fixture could not close its held story lobby");
            useChairman(before, chairman);
            var receipt = story.receipts(before).get(NovalisNpcProgress.CHAIRMAN.id());
            h.assertTrue(receipt != null && receipt.unlocks().equals(NovalisNpcProgress.CHAIRMAN.unlocks())
                            && receipt.rewards().equals(NovalisNpcProgress.CHAIRMAN.rewards()),
                    "Genuine Chairman use did not issue the expected story receipt");
            useChairman(before, chairman);
            h.assertTrue(receipt.equals(story.receipts(before).get(NovalisNpcProgress.CHAIRMAN.id())),
                    "Repeated Chairman use changed the receipt");
            var after = respawnAtNovalisSite(h, before, "novalis/chairman_checkpoint", landing, 1.68162799, savedBerth);
            after.doTick();
            h.assertTrue("novalis/chairman_checkpoint".equals(context(after).getString("checkpoint")),
                    "The overlapping landing trigger overwrote a restored Chairman checkpoint without reentry");

            var start = waterworks.add(0, 1.25, 0);
            place(after, start, 0);
            after.setOnGround(false);
            after.doTick();
            h.assertTrue("novalis/chairman_checkpoint".equals(context(after).getString("checkpoint")),
                    "The above-trigger staging point unexpectedly enrolled Waterworks");
            for (int step = 0; step < 10; step++) {
                after.move(MoverType.SELF, new Vec3(0, -.2, 0));
                after.doTick();
            }
            if (!original) {
                h.assertTrue(!NovalisTerrainSupport.hasSafeSupport(novalis, after,
                                after.getDimensions(Pose.STANDING).makeBoundingBox(waterworks)),
                        "Native Waterworks now has a safe authored stand; exercise its enrollment");
                h.assertTrue("novalis/chairman_checkpoint".equals(context(after).getString("checkpoint")),
                        "Native Waterworks replaced a valid checkpoint with an unsafe authored stand");
                logout(respawnAtNovalisSite(h, after, "novalis/chairman_checkpoint", landing, 1.68162799, savedBerth));
                h.succeed();
                return;
            }
            var checkpoint = respawnAtNovalisSite(h, after, "novalis/waterworks", waterworks, 2.52748823, savedBerth);
            var obstructed = BlockPos.containing(waterworks.add(0, .5, 0));
            var prior = novalis.getBlockState(obstructed);
            ServerPlayer fallback;
            try {
                novalis.setBlockAndUpdate(obstructed, Blocks.OBSIDIAN.defaultBlockState());
                checkpoint.kill();
                fallback = clientRespawn(checkpoint);
                assertPlanetPose(h, fallback, novalis, NovalisLevel.WORLD_ORIGIN, savedBerth);
                h.assertTrue("novalis/waterworks".equals(context(fallback).getString("checkpoint")),
                        "Blocked Waterworks stand erased the stored checkpoint");
            } finally {
                novalis.setBlockAndUpdate(obstructed, prior);
            }
            logout(respawnAtNovalisSite(h, fallback, "novalis/waterworks", waterworks, 2.52748823, savedBerth));
            h.succeed();
        });
    }

    private static void approachChairman(GameTestHelper h, ServerPlayer player, NovalisNpc chairman) {
        for (var offset : List.of(new Vec3(-2, 0, 0), new Vec3(0, 0, -2), new Vec3(0, 0, 2), new Vec3(2, 0, 0))) {
            place(player, chairman.position().add(offset).add(0, .75, 0), 0);
            player.setOnGround(false);
            player.move(MoverType.SELF, new Vec3(0, -1.5, 0));
            if (chairman.available(player) && NovalisTerrainSupport.hasSafeSupport(player.serverLevel(), player,
                    player.getDimensions(Pose.STANDING).makeBoundingBox(player.position()))) return;
        }
        h.fail("No supported checked interaction stance beside the Chairman at " + chairman.position());
    }

    private static void useChairman(ServerPlayer player, NovalisNpc chairman) {
        player.connection.handleInteract(ServerboundInteractPacket.createInteractionPacket(chairman, false,
                InteractionHand.MAIN_HAND));
    }

    private static ServerPlayer respawnAtNovalisSite(GameTestHelper h, ServerPlayer player, String id, Vec3 feet,
                                                    double sourceYaw, CompoundTag savedBerth) {
        var novalis = player.serverLevel();
        h.assertTrue(NovalisTerrainSupport.hasSafeSupport(novalis, player,
                        player.getDimensions(Pose.STANDING).makeBoundingBox(feet)),
                id + " authored stand is unsafe at " + feet);
        h.assertTrue(id.equals(context(player).getString("checkpoint")),
                "Expected " + id + " after existing trigger at " + player.position() + ", saved " + context(player));
        player.kill();
        var replacement = clientRespawn(player);
        assertPlanetPose(h, replacement, novalis, feet, savedBerth);
        h.assertTrue(id.equals(context(replacement).getString("checkpoint"))
                        && replacement.getYRot() == NovalisLevel.sourceToWorldYaw(sourceYaw),
                id + " did not retain its saved ID and authored yaw");
        return replacement;
    }

    private static void walkIntoAridiaCheckpoint(GameTestHelper h, ServerPlayer pilot, ServerLevel aridia) {
        var start = new Vec3(-23.5, 65.5, 38.5);
        var body = pilot.getDimensions(Pose.STANDING).makeBoundingBox(start);
        var support = LevelTriangleMeshes.get(aridia).orElseThrow().sweep(body, new Vec3(0, -2, 0)).contact();
        h.assertTrue(support.isPresent(), "Missing dry canyon approach support");
        place(pilot, start.add(0, -2 * support.orElseThrow().fraction() + .00001, 0), 0);
        pilot.doTick();
        h.assertTrue(!context(pilot).contains("checkpoint"), "Approach was already inside the canyon trigger");
        for (int step = 0; step < 15; step++) {
            pilot.move(MoverType.SELF, new Vec3(.18, -.07, 0));
            pilot.doTick();
        }
        h.assertTrue("aridia/canyon".equals(context(pilot).getString("checkpoint")),
                "Grounded canyon approach did not earn a checkpoint: " + pilot.position());
    }

    private static void recoveryCommand(ServerPlayer player) {
        player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(0),
                "racmc_novalis recover");
    }

    private static void assertPlanetPose(GameTestHelper h, ServerPlayer player, ServerLevel level, Vec3 feet,
                                         CompoundTag savedBerth) {
        h.assertTrue(player.serverLevel() == level && player.position().distanceToSqr(feet) < 1E-12
                        && savedBerth.equals(context(player).getCompound("overworld"))
                        && player.getRespawnPosition().equals(PLAYER_SPAWN),
                "Expected managed respawn at " + feet + " but got " + player.serverLevel().dimension()
                        + " " + player.position() + " visit=" + context(player));
    }

    private static void denyBrowseRoute(GameTestHelper h, ServerPlayer pilot, Rac1TravelShip ship) {
        h.assertTrue(pilot.connection.isAcceptingMessages() && pilot.connection.hasChannel(Status.TYPE)
                        && pilot.server.getPlayerList().getPlayer(pilot.getUUID()) == pilot,
                "Fixture connection is not the current negotiated player");
        ShipTravelServer.handle(pilot, connection(pilot),
                new Probe(seat(ship), ResourceLocation.fromNamespaceAndPath("racmc", "eudora"), UUID.randomUUID()));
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
        if (ship.hasRefitCockpit()) {
            acknowledgeTeleport(pilot, (PacketSink) connection(pilot));
            place(pilot, center.add(5.70, 0, 2.12), 0);
            pilot.setYRot(90);
            level.getChunkSource().move(pilot);
        } else {
            place(pilot, center.add(-2, 0, 0), 0);
        }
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
        private Offer goldOffer;
        private NovalisGoldCaseNetwork.Result goldResult;
        private String feedback = "";
        private String feedbackKey = "";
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
            if (packet instanceof ClientboundCustomPayloadPacket payload) {
                if (payload.payload() instanceof Offer offer) goldOffer = offer;
                if (payload.payload() instanceof NovalisGoldCaseNetwork.Result result) goldResult = result;
            }
            if (packet instanceof ClientboundPlayerPositionPacket position) teleportId = position.getId();
            if (packet instanceof ClientboundSystemChatPacket chat) {
                if (chat.overlay()) feedback = chat.content().getString();
                if (chat.content().getContents() instanceof TranslatableContents text) {
                    feedbackKey = text.getKey();
                }
            }
            super.send(packet, listener, flush);
        }
    }

    private static void depart(GameTestHelper h, ServerPlayer player) {
        use(h, player, DEPARTURE_FLOOR);
    }
}
