package com.github.giannigr.racmc.gameplay.story;

import static com.github.giannigr.racmc.gameplay.story.StoryServer.ActionResult.ADVANCED;
import static com.github.giannigr.racmc.gameplay.story.StoryServer.ActionResult.COMPLETED;
import static com.github.giannigr.racmc.gameplay.story.StoryServer.ActionResult.REJECTED;
import static com.github.giannigr.racmc.gameplay.story.StoryServer.Eligibility.COMPLETED_HELPER;
import static com.github.giannigr.racmc.gameplay.story.StoryServer.Eligibility.ELIGIBLE;
import static com.github.giannigr.racmc.gameplay.story.StoryServer.Eligibility.MISSING_PREREQUISITE;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Opt-in headless exercise of real server admission, native world actions and SavedData. */
@GameTestHolder("racmc_story_fixture")
@PrefixGameTestTemplate(false)
public final class StoryGameTests {
    private static final ResourceLocation CALIBRATE = id("calibrate");
    private static final ResourceLocation SAMPLE = id("sample");
    private static final ResourceLocation SEND = id("send");
    private static final StoryMission CALIBRATION = new StoryMission(id("calibration"), Set.of(),
            List.of(new StoryMission.Objective(CALIBRATE, 1)), Set.of(id("lab_pass")), Set.of(id("lab_badge")));
    private static final StoryMission SIGNAL = new StoryMission(id("signal"), Set.of(CALIBRATION.id()),
            List.of(new StoryMission.Objective(SAMPLE, 2), new StoryMission.Objective(SEND, 1)),
            Set.of(id("observatory")), Set.of(id("signal_badge"), id("signal_log")));
    private static final BlockPos COMMON = new BlockPos(1, 1, 1);
    private static final BlockPos PARALLEL = new BlockPos(3, 1, 1);
    private static final BlockPos FIRST_AID = new BlockPos(1, 1, 3);
    private static final BlockPos SECOND_AID = new BlockPos(2, 1, 3);
    private static final BlockPos THIRD_AID = new BlockPos(3, 1, 3);

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void privateStoryRunsAndRestart(GameTestHelper test) throws Exception {
        var stage = System.getProperty("racmc.storyFixtureStage", "");
        var marker = Path.of(System.getProperty("racmc.storyFixtureMarker"));
        try (var fixture = new Fixture(test)) {
            switch (stage) {
                case "write" -> {
                    var evidence = fixture.write();
                    Files.write(marker, evidence.stream().map(UUID::toString).toList(), StandardOpenOption.CREATE_NEW);
                }
                case "read" -> fixture.read(Files.readAllLines(marker).stream().map(UUID::fromString).toList());
                default -> throw new IllegalArgumentException("Expected write or read stage");
            }
        }
        System.out.println("P149 NATIVE STORY " + stage + " PASS");
        test.succeed();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("racmc_story_fixture", path);
    }

    private static final class Fixture implements AutoCloseable {
        private final GameTestHelper test;
        private final ServerLevel level;
        private final StoryServer story;
        private final Map<UUID, ServerPlayer> index;
        private final List<Probe> connections = new ArrayList<>();
        private final ServerPlayer alpha;
        private final ServerPlayer bravo;
        private final ServerPlayer missing;
        private final ServerPlayer departing;
        private final ServerPlayer late;
        private final ServerPlayer idle;
        private final ServerPlayer partner;

        Fixture(GameTestHelper test) throws ReflectiveOperationException {
            this.test = test;
            level = test.getLevel();
            story = StoryServer.get(level.getServer());
            index = playerIndex(level);
            alpha = join(level, "Alpha");
            bravo = join(level, "Bravo");
            missing = join(level, "Missing");
            departing = join(level, "Departing");
            late = join(level, "Late");
            idle = join(level, "Idle");
            partner = join(level, "Partner");
        }

        List<UUID> write() {
            check(story.receipts(alpha).isEmpty(), "writer must start with an empty profile");
            UUID alphaSolo = soloCalibration(alpha);
            check(story.receipts(bravo).isEmpty(), "solo leaked credit to another player");
            UUID bravoSolo = soloCalibration(bravo);
            var originalAlpha = story.receipts(alpha);

            UUID helpers = lobby(alpha, CALIBRATION, departing, late, idle, partner);
            check(story.membership(alpha, helpers).orElseThrow() == COMPLETED_HELPER
                    && story.membership(departing, helpers).orElseThrow() == ELIGIBLE, "incorrect pre-start roles");
            check(story.start(alpha, helpers), "helper-led party failed to start");
            arm(COMMON);
            var crew = Set.of(assist(departing, FIRST_AID), assist(late, SECOND_AID), assist(idle, THIRD_AID),
                    assist(partner, PARALLEL));
            check(strike(alpha, helpers, CALIBRATE, UUID.randomUUID(), COMMON, crew) == COMPLETED,
                    "completed helper could not operate a real action");
            check(story.receipts(alpha).equals(originalAlpha), "helper replay overwrote the first grant");

            UUID main = lobby(alpha, SIGNAL, bravo, missing, departing, idle);
            UUID parallel = lobby(late, SIGNAL, partner, bravo);
            check(story.start(alpha, main), "main party start failed");
            check(!story.start(late, parallel) && story.leave(bravo, parallel) && story.start(late, parallel),
                    "contended admission was not all-or-nothing or blocked disjoint parties");
            check(story.membership(missing, main).orElseThrow() == MISSING_PREREQUISITE
                    && story.membership(bravo, main).orElseThrow() == ELIGIBLE, "locked role is wrong");
            check(!story.invite(alpha, main, late.getUUID()) && !story.optIn(late, main)
                    && story.membership(late, main).isEmpty(), "late invite changed the locked roster");
            check(story.membership(missing, parallel).isEmpty() && story.receipts(missing).isEmpty(),
                    "an observer read another party or inherited its profile");
            rejectedActor(missing, main, SAMPLE);
            rejectedActor(late, main, SAMPLE);

            index.remove(bravo.getUUID());
            rejectedActor(bravo, main, SAMPLE);
            var levels = level.getServer().getAllLevels().iterator();
            ServerLevel other = levels.next();
            if (other == level && levels.hasNext()) other = levels.next();
            check(other != level, "need a second live native level");
            var crossWorldBravo = join(other, "Bravo");
            rejectedActor(crossWorldBravo, main, SAMPLE);
            var returnedBravo = join(level, "Bravo");
            check(story.membership(returnedBravo, main).orElseThrow() == ELIGIBLE, "original member could not reconnect");
            rejectedActor(bravo, main, SAMPLE);

            arm(COMMON);
            arm(PARALLEL);
            UUID firstSample = UUID.randomUUID();
            check(story.accept(alpha, main, SAMPLE, firstSample, Set.of(), () -> false) == REJECTED
                    && level.getBlockState(test.absolutePos(COMMON)).is(Blocks.STONE), "veto advanced world or story");
            check(strike(alpha, main, SAMPLE, firstSample, COMMON, Set.of()) == ADVANCED, "first real sample rejected");
            check(story.accept(returnedBravo, main, SAMPLE, firstSample, Set.of(), Fixture::unexpected) == REJECTED,
                    "same-tick exact duplicate ran again");
            check(strike(returnedBravo, main, SAMPLE, UUID.randomUUID(), COMMON, Set.of()) == REJECTED,
                    "same-tick contender advanced from a consumed native target");
            check(strike(late, parallel, SAMPLE, UUID.randomUUID(), COMMON, Set.of()) == REJECTED,
                    "another party reused the same consumed native target");
            check(strike(late, parallel, SAMPLE, UUID.randomUUID(), PARALLEL, Set.of()) == ADVANCED,
                    "disjoint party could not use its own target");
            check(story.accept(alpha, main, SEND, UUID.randomUUID(), Set.of(), Fixture::unexpected) == REJECTED,
                    "one sample completed a two-action objective");

            arm(COMMON);
            var lostActor = connection(returnedBravo);
            UUID interruptedEvent = UUID.randomUUID();
            check(story.accept(returnedBravo, main, SAMPLE, interruptedEvent, Set.of(alpha), () -> {
                boolean accepted = flip(returnedBravo, COMMON);
                lostActor.open = false;
                return accepted;
            }) == REJECTED, "actor lost at acceptance credited the action");
            lostActor.open = true;
            check(story.accept(returnedBravo, main, SAMPLE, interruptedEvent, Set.of(), Fixture::unexpected) == REJECTED,
                    "replayed an interrupted but physically consumed action");
            check(story.accept(alpha, main, SEND, UUID.randomUUID(), Set.of(), Fixture::unexpected) == REJECTED,
                    "interrupted native action advanced the objective");
            arm(COMMON);
            check(strike(returnedBravo, main, SAMPLE, UUID.randomUUID(), COMMON, Set.of()) == ADVANCED,
                    "second distinct sample rejected");
            check(story.accept(alpha, main, SEND, firstSample, Set.of(), Fixture::unexpected) == REJECTED,
                    "an accepted event was reused on another objective");

            arm(COMMON);
            var bravoAid = assist(returnedBravo, FIRST_AID);
            var departedAid = assist(departing, SECOND_AID);
            UUID completion = UUID.randomUUID();
            check(story.accept(alpha, main, SEND, completion, Set.of(bravoAid, departedAid, late, missing), () -> {
                check(story.accept(returnedBravo, main, SEND, completion, Set.of(), Fixture::unexpected) == REJECTED,
                        "nested completion entered the native mutation");
                boolean accepted = flip(alpha, COMMON);
                connection(departing).open = false;
                return accepted;
            }) == COMPLETED, "one accepted shared transition did not complete");
            connection(departing).open = true;
            check(story.accept(returnedBravo, main, SEND, completion, Set.of(), Fixture::unexpected) == REJECTED,
                    "completed run accepted a repeated or simultaneous finish");
            check(story.receipts(alpha).get(SIGNAL.id()).equals(story.receipts(returnedBravo).get(SIGNAL.id()))
                    && story.receipts(alpha).get(SIGNAL.id()).run().equals(main), "does not share one completion receipt");
            for (var player : List.of(departing, idle, late, missing)) {
                check(!story.receipts(player).containsKey(SIGNAL.id()),
                        "late/disconnected/idle/ineligible profile earned a party reward");
            }

            check(story.accept(late, parallel, SEND, completion, Set.of(), Fixture::unexpected) == REJECTED,
                    "main party advanced the parallel run's sample counter");
            arm(PARALLEL);
            check(strike(partner, parallel, SAMPLE, UUID.randomUUID(), PARALLEL, Set.of()) == ADVANCED,
                    "parallel second sample failed");
            arm(PARALLEL);
            check(strike(late, parallel, SEND, UUID.randomUUID(), PARALLEL, Set.of(assist(partner, THIRD_AID))) == COMPLETED,
                    "late invite could not earn in a separate run");

            UUID interrupted = lobby(idle, SIGNAL);
            check(story.start(idle, interrupted), "could not start interrupted run");
            arm(COMMON);
            check(strike(idle, interrupted, SAMPLE, UUID.randomUUID(), COMMON, Set.of()) == ADVANCED,
                    "interrupted run did not reach a partial objective");
            check(story.receipts(idle).size() == 1, "partial objective granted persistent credit");
            return List.of(alphaSolo, bravoSolo, helpers, main, parallel, interrupted, completion);
        }

        void read(List<UUID> evidence) {
            check(evidence.size() == 7, "writer evidence missing run identities");
            UUID helpers = evidence.get(2);
            UUID main = evidence.get(3);
            UUID parallel = evidence.get(4);
            expect(alpha, Map.of(CALIBRATION.id(), receipt(CALIBRATION, evidence.get(0)), SIGNAL.id(), receipt(SIGNAL, main)));
            expect(bravo, Map.of(CALIBRATION.id(), receipt(CALIBRATION, evidence.get(1)), SIGNAL.id(), receipt(SIGNAL, main)));
            expect(departing, Map.of(CALIBRATION.id(), receipt(CALIBRATION, helpers)));
            expect(idle, Map.of(CALIBRATION.id(), receipt(CALIBRATION, helpers)));
            expect(late, Map.of(CALIBRATION.id(), receipt(CALIBRATION, helpers), SIGNAL.id(), receipt(SIGNAL, parallel)));
            expect(partner, story.receipts(late));
            expect(missing, Map.of());
            check(story.membership(idle, evidence.get(5)).isEmpty(), "partial run returned after restart");
            check(story.accept(alpha, main, SEND, evidence.get(6), Set.of(), Fixture::unexpected) == REJECTED,
                    "stale writer completion entered the reader");

            var previous = story.receipts(alpha);
            UUID replay = lobby(alpha, SIGNAL);
            check(story.membership(alpha, replay).orElseThrow() == COMPLETED_HELPER && story.start(alpha, replay),
                    "restart lost helper classification");
            arm(COMMON);
            check(strike(alpha, replay, SAMPLE, UUID.randomUUID(), COMMON, Set.of()) == ADVANCED, "helper sample one");
            arm(COMMON);
            check(strike(alpha, replay, SAMPLE, UUID.randomUUID(), COMMON, Set.of()) == ADVANCED, "helper sample two");
            arm(COMMON);
            check(strike(alpha, replay, SEND, UUID.randomUUID(), COMMON, Set.of()) == COMPLETED, "helper finish failed");
            expect(alpha, previous);

            UUID retry = lobby(idle, SIGNAL);
            check(story.start(idle, retry), "interrupted profile could not start a fresh run");
            check(story.accept(idle, retry, SEND, UUID.randomUUID(), Set.of(), Fixture::unexpected) == REJECTED
                    && story.leave(idle, retry), "restart resumed partial story or left a run reservation");
            expect(idle, Map.of(CALIBRATION.id(), receipt(CALIBRATION, helpers)));
        }

        private UUID soloCalibration(ServerPlayer actor) {
            UUID run = lobby(actor, CALIBRATION);
            check(!story.optIn(partner, run), "uninvited profile opted into a solo run");
            check(story.start(actor, run), "solo start failed");
            arm(COMMON);
            check(strike(actor, run, CALIBRATE, UUID.randomUUID(), COMMON, Set.of()) == COMPLETED, "solo failed");
            expect(actor, Map.of(CALIBRATION.id(), receipt(CALIBRATION, run)));
            return run;
        }

        private UUID lobby(ServerPlayer owner, StoryMission mission, ServerPlayer... members) {
            UUID id = story.open(owner, mission).orElseThrow();
            for (var member : members) {
                check(story.invite(owner, id, member.getUUID()) && story.membership(member, id).isEmpty()
                        && story.optIn(member, id), "invitation did not require authenticated opt-in");
            }
            return id;
        }

        private void rejectedActor(ServerPlayer actor, UUID run, ResourceLocation objective) {
            check(story.accept(actor, run, objective, UUID.randomUUID(), Set.of(), Fixture::unexpected) == REJECTED,
                    "invalid actor reached acceptance: " + actor.getScoreboardName());
        }

        private StoryServer.ActionResult strike(ServerPlayer actor, UUID run, ResourceLocation objective, UUID event,
                                                 BlockPos target, Set<ServerPlayer> witnesses) {
            return story.accept(actor, run, objective, event, witnesses, () -> flip(actor, target));
        }

        private ServerPlayer assist(ServerPlayer actor, BlockPos target) {
            arm(target);
            check(flip(actor, target), "explicit physical assist failed");
            return actor;
        }

        private boolean flip(ServerPlayer actor, BlockPos target) {
            BlockPos pos = test.absolutePos(target);
            return actor.serverLevel() == level && actor.canInteractWithBlock(pos, 0)
                    && level.getBlockState(pos).is(Blocks.STONE) && level.setBlockAndUpdate(pos, Blocks.GOLD_BLOCK.defaultBlockState());
        }

        private void arm(BlockPos pos) {
            test.setBlock(pos, Blocks.STONE);
        }

        private void expect(ServerPlayer actor, Map<ResourceLocation, StoryServer.Receipt> expected) {
            check(story.receipts(actor).equals(expected), "wrong exact receipts for " + actor.getScoreboardName());
        }

        private void check(boolean passed, String message) {
            test.assertTrue(passed, message);
        }

        private static StoryServer.Receipt receipt(StoryMission mission, UUID run) {
            var objectives = mission == CALIBRATION ? Set.of(CALIBRATE) : Set.of(SAMPLE, SEND);
            return new StoryServer.Receipt(run, objectives, mission.unlocks(), mission.rewards());
        }

        private static boolean unexpected() {
            throw new AssertionError("Rejected action reached physical mutation");
        }

        private ServerPlayer join(ServerLevel world, String name) {
            UUID id = UUID.nameUUIDFromBytes(("P149Story:" + name).getBytes(StandardCharsets.UTF_8));
            var profile = new GameProfile(id, name);
            var player = new ServerPlayer(world.getServer(), world, profile, ClientInformation.createDefault());
            var connection = new Probe(player, profile);
            connections.add(connection);
            player.connection = connection;
            player.setPos(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(2, 1, 2))));
            index.put(id, player);
            return player;
        }

        private static Probe connection(ServerPlayer player) {
            return (Probe) player.connection;
        }

        @Override
        public void close() {
            connections.forEach(connection -> index.remove(connection.player.getUUID(), connection.player));
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ServerPlayer> playerIndex(ServerLevel level) throws ReflectiveOperationException {
        // Fixture-only identity registration, with no network client or owner player data.
        var field = PlayerList.class.getDeclaredField("playersByUUID");
        field.setAccessible(true);
        return (Map<UUID, ServerPlayer>) field.get(level.getServer().getPlayerList());
    }

    private static final class Probe extends ServerGamePacketListenerImpl {
        private boolean open = true;

        Probe(ServerPlayer player, GameProfile profile) {
            super(player.server, new Connection(PacketFlow.SERVERBOUND), player,
                    CommonListenerCookie.createInitial(profile, false));
        }

        @Override public boolean isAcceptingMessages() { return open; }

        @Override public void send(Packet<?> packet) {}
    }
}
