package com.github.giannigr.racmc.gameplay.race;

import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.gameplay.travel.ArrivalOccupancy;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("p119race")
@PrefixGameTestTemplate(false)
public final class RaceServerGameTests {
    @GameTest(template = "empty", timeoutTicks = 300)
    public static void privateCountdownFullLapsRivalsAndRetry(GameTestHelper test) {
        var fixture = new Fixture(test);
        fixture.check(fixture.race.start(fixture.owner) == RaceServer.Start.STARTED, "start");
        fixture.check(fixture.race.start(fixture.other) == RaceServer.Start.BUSY, "course admission is exclusive");
        fixture.check(fixture.frame().countdown() == 3 && fixture.frame().field() == 5, "countdown grid");
        fixture.tick(1, () -> {
            fixture.board.emit(fixture.course.points.get(2), false);
            fixture.check(!fixture.board.released, "countdown accepted board movement");
        });
        fixture.tick(61, () -> {
            fixture.check(fixture.board.released && fixture.frame().phase() == RaceView.Phase.RACING
                    && fixture.frame().milliseconds() == 0, "server did not release on GO");
            fixture.board.emit(fixture.course.points.getFirst().add(0, 0, .3), true);
        });

        int next = 62;
        var circuit = fixture.course.points;
        for (int lap = 1; lap <= 3; lap++) {
            for (int i = 1; i < circuit.size(); i++) {
                Vec3 from = circuit.get(i - 1), to = circuit.get(i);
                for (int step = 1; step <= 3; step++) {
                    Vec3 end = from.lerp(to, step / 3.0);
                    fixture.tick(next++, () -> fixture.board.emit(end, true));
                }
            }
            fixture.tick(next++, () -> fixture.board.emit(circuit.getFirst(), true));
            fixture.tick(next++, () -> fixture.board.emit(circuit.get(1).lerp(circuit.get(0), .5), true));
            int currentLap = lap;
            fixture.tick(next++, () -> {
                if (currentLap == 3) return;
                fixture.check(fixture.frame().phase() == RaceView.Phase.RACING
                        && fixture.frame().lap() == currentLap + 1,
                        "wrong lap after wrap " + currentLap + ": " + fixture.frame());
            });
        }
        fixture.tick(next, () -> {
            fixture.check(fixture.frame().phase() == RaceView.Phase.RESULT, "no result after exactly three laps");
            fixture.check(fixture.frame().lap() == 3 && fixture.frame().field() == 5 && fixture.frame().place() == 1
                    && fixture.frame().milliseconds() > 0, "unexpected final result " + fixture.frame());
            var result = fixture.frame();
            var wallet = Rac1BoltLedger.get(fixture.level);
            fixture.check(result.prize() == RaceView.Prize.PAID && result.bolts() == 2000
                    && wallet.balance(fixture.owner.getUUID()) == 2000 && wallet.revision(fixture.owner.getUUID()) == 1,
                    "first place result did not pay once");
            fixture.check(Rac1BoltLedger.confirmRaceFinish(fixture.owner, result.raceId(), 1)
                    == Rac1BoltLedger.RaceCredit.ALREADY_PAID, "duplicate result paid again");
            fixture.check(fixture.board.retired && !fixture.owner.isPassenger(), "final board not retired");
            fixture.check(fixture.boosts > 0, "boost pickup did not reach the native-board seam");
            fixture.check(fixture.contacts > 0, "rival contact did not reach the native-board seam");
            fixture.owner.setOnGround(true);
            fixture.check(fixture.race.start(fixture.owner) == RaceServer.Start.STARTED, "retry after result");
            fixture.check(fixture.frame().lap() == 1 && fixture.frame().milliseconds() == 0
                    && !fixture.frame().raceId().equals(result.raceId()), "retry inherited race state");
            fixture.race.departed(fixture.owner);
            fixture.check(fixture.board.retired && !fixture.race.active(fixture.owner), "disconnect left a mount or course lease");
            fixture.other.setOnGround(true);
            fixture.check(fixture.race.start(fixture.other) == RaceServer.Start.STARTED, "waiting rider could not start");
            fixture.race.close();
            test.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void invalidPoseFallNoCreditAndRetire(GameTestHelper test) {
        var fixture = new Fixture(test);
        fixture.course.ready = false;
        fixture.check(fixture.race.start(fixture.owner) == RaceServer.Start.UNSAFE, "unsafe start allocated a board");
        fixture.course.ready = true;
        fixture.rejectMount = true;
        fixture.check(fixture.race.start(fixture.owner) == RaceServer.Start.MOUNT_DENIED, "fixture mount veto ignored");
        fixture.rejectMount = false;
        fixture.check(fixture.race.start(fixture.owner) == RaceServer.Start.STARTED, "mount veto left course busy");

        fixture.tick(61, () -> fixture.board.emit(fixture.course.points.get(1).lerp(fixture.course.points.getFirst(), .6), true));
        fixture.tick(62, () -> fixture.board.emit(fixture.course.points.get(1).add(0, -4, 0), true));
        fixture.tick(63, () -> {
            fixture.check(fixture.board.recoveries == 1 && fixture.frame().lap() == 1, "fall credited a gate or did not recover");
            fixture.check(fixture.board.feet().equals(fixture.course.recovery(0, fixture.board.feet()).getFirst().feet()),
                    "wrong recovery pose");
            var actual = fixture.board.feet();
            var fake = actual.add(0, 0, 12);
            fixture.board.listener.moved(fixture.board, fixture.owner, new RaceBoard.Sample(
                    fixture.level.getGameTime(), fixture.board.mountSession(), 0, fake,
                    List.of(new RaceMotion(actual.add(9, 0, 0), fake, 0, 1)), false, false));
        });
        fixture.tick(64, () -> {
            fixture.check(fixture.frame().phase() == RaceView.Phase.CLOSED && fixture.board.retired
                    && !fixture.race.active(fixture.owner), "discontinuous sweep did not fail closed");
            fixture.owner.setOnGround(true);
            fixture.check(fixture.race.start(fixture.owner) == RaceServer.Start.STARTED, "bad attempt prevented retry");
            fixture.owner.stopRiding();
            fixture.race.tick();
            fixture.check(fixture.board.retired && !fixture.race.active(fixture.owner), "native dismount left race active");
            test.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 180)
    public static void atomicStagingAndSameTickSharedFinish(GameTestHelper test) {
        var fixture = new Fixture(test);
        var id = UUID.randomUUID();
        var host = new RilgarRaceLobby.Host() {
            @Override public UUID id() { return id; }
            @Override public boolean canInteract(ServerPlayer player) { return true; }
            @Override public Optional<RilgarRaceLobby.ReturnSpot> returnSpot(ServerPlayer player) {
                var pose = player == fixture.owner ? fixture.course.entry() : fixture.course.exit();
                return Optional.of(new RilgarRaceLobby.ReturnSpot(pose.feet(), pose.yaw()));
            }
        };
        var roster = List.of(fixture.owner, fixture.other);
        fixture.rejectOtherMount = true;
        fixture.check(fixture.race.admit(fixture.course, id, roster, host) == RaceServer.Start.MOUNT_DENIED
                && fixture.board.retired && !fixture.owner.isPassenger() && !fixture.other.isPassenger()
                && fixture.owner.position().equals(fixture.course.entry().feet())
                && fixture.other.position().equals(fixture.course.exit().feet()) && fixture.ownerFrames.isEmpty(),
                "second mount rejection did not roll back and preserve the original ready poses");
        fixture.rejectOtherMount = false;
        fixture.owner.setOnGround(true);
        fixture.other.setOnGround(true);
        fixture.check(fixture.race.admit(fixture.course, id, roster, host) == RaceServer.Start.STARTED,
                "mount rejection left a stale reservation");
        var route = fixture.course.points;
        fixture.tick(61, () -> fixture.emitBoth(route.getFirst().add(0, 0, .3)));
        int next = 62;
        for (int lap = 0; lap < 3; lap++) {
            for (int i = 1; i < route.size(); i++) {
                var target = route.get(i);
                fixture.tick(next++, () -> fixture.emitBoth(target));
            }
            fixture.tick(next++, () -> fixture.emitBoth(route.getFirst()));
            fixture.tick(next++, () -> fixture.emitBoth(route.get(1).lerp(route.getFirst(), .5)));
        }
        fixture.tick(next, () -> {
            var first = fixture.frame();
            var second = fixture.otherFrames.getLast();
            var wallet = Rac1BoltLedger.get(fixture.level);
            fixture.check(first.phase() == RaceView.Phase.RESULT && second.phase() == RaceView.Phase.RESULT
                    && first.raceId().equals(second.raceId()) && first.milliseconds() == second.milliseconds()
                    && first.place() == 1 && second.place() == 1, "same fraction did not produce the old tied place");
            fixture.check(wallet.balance(fixture.owner.getUUID()) == 2000
                    && wallet.balance(fixture.other.getUUID()) == 2000
                    && wallet.revision(fixture.owner.getUUID()) == 1 && wallet.revision(fixture.other.getUUID()) == 1,
                    "same result ID did not credit both eligible human wallets independently");
            fixture.check(fixture.owner.position().equals(fixture.course.entry().feet())
                    && fixture.other.position().equals(fixture.course.exit().feet()),
                    "host-origin finished riders missed checked return spots");
            test.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void threeSameTickPodiumsReserveDistinctReturns(GameTestHelper test) {
        var fixture = new Fixture(test);
        var podium = fixture.podium();
        var host = fixture.course.p(6.5, 5.5);
        var exit = fixture.course.exit().feet();
        var checkpoint = fixture.course.recovery(0, exit).getFirst().feet();
        var id = fixture.admitPodium(podium, player -> host);
        var mounts = podium.stream().map(fixture::mount).toList();
        int finish = fixture.driveToFinishLine(mounts);
        fixture.tick(finish, () -> {
            fixture.onPosition = player -> {
                var target = player == fixture.owner ? host : exit;
                if (player == podium.getLast()) target = checkpoint;
                var body = player.getDimensions(Pose.STANDING).makeBoundingBox(target);
                fixture.check(!ArrivalOccupancy.clear(fixture.level, podium.getLast() == player ? fixture.owner : podium.getLast(),
                        body), "inline position packet could reuse the reserved destination");
                fixture.race.tick();
                fixture.check(!fixture.race.cancel(player), "inline position callback reopened a settled result");
            };
            for (int i = 0; i < mounts.size(); i++) fixture.crossFinish(mounts.get(i), i);
        });
        fixture.tick(finish + 1, () -> {
            fixture.check(fixture.owner.position().equals(host) && fixture.other.position().equals(exit)
                    && podium.getLast().position().equals(checkpoint), "three same-tick finishers did not use distinct supported returns");
            fixture.check(ArrivalOccupancy.clear(fixture.level, podium.getLast(),
                    fixture.owner.getBoundingBox()), "finish batch leaked its reservation");
            fixture.verifyPodium(id, podium);
            System.out.println("P127 FINISH BATCH PASS: host, legacy exit, checkpoint; inline reservations and exact podium receipts");
            test.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void sequentialFinishRejectsUnindexedPlayerAndChangedTerrain(GameTestHelper test) {
        var fixture = new Fixture(test);
        var podium = fixture.podium();
        var third = podium.getLast();
        var host = fixture.course.p(6.5, 5.5);
        var missing = host.add(10000, 0, 10000);
        var exit = fixture.course.exit().feet();
        var checkpoint = fixture.course.recovery(0, exit).getFirst().feet();
        var exitHead = BlockPos.containing(exit.add(0, 1, 0));
        var id = fixture.admitPodium(podium, player -> player == third ? missing : host);
        var mounts = podium.stream().map(fixture::mount).toList();
        int finish = fixture.driveToFinishLine(mounts);
        fixture.tick(finish, () -> fixture.crossFinish(mounts.getFirst(), 0));
        fixture.tick(finish + 1, () -> {
            fixture.check(fixture.owner.position().equals(host), "first result did not prefer the host");
            var body = fixture.owner.getBoundingBox();
            // Deliberately keep the live player's body outside its registered entity section.
            fixture.owner.setPos(host.add(32, 0, 0));
            fixture.level.addNewPlayer(fixture.owner);
            fixture.owner.setBoundingBox(body);
            fixture.check(fixture.level.players().contains(fixture.owner)
                    && fixture.level.getEntities(fixture.other, body, entity -> entity == fixture.owner).isEmpty(),
                    "fixture did not reproduce a live player missing from the spatial query");
            mounts.get(1).onRetire = () -> fixture.level.setBlockAndUpdate(exitHead, Blocks.GLASS.defaultBlockState());
            fixture.crossFinish(mounts.get(1), 1);
        });
        fixture.tick(finish + 2, () -> {
            fixture.check(fixture.other.position().equals(checkpoint)
                    && fixture.level.getBlockState(exitHead).is(Blocks.GLASS),
                    "later return ignored a live occupant or the legacy exit changed during dismount");
            fixture.onPosition = player -> {
                if (player == third) test.fail("unsafe result emitted a return teleport");
            };
            fixture.level.setBlockAndUpdate(BlockPos.containing(checkpoint.add(0, 1, 0)), Blocks.GLASS.defaultBlockState());
            var destination = fixture.crossFinish(mounts.getLast(), 2);
            fixture.level.setBlockAndUpdate(BlockPos.containing(destination.add(0, 1, 0)), Blocks.GLASS.defaultBlockState());
        });
        fixture.tick(finish + 3, () -> {
            fixture.check(!third.isPassenger() && fixture.level.getChunkSource().getChunkNow(
                    BlockPos.containing(missing).getX() >> 4, BlockPos.containing(missing).getZ() >> 4) == null,
                    "failed return kept the race board or loaded an absent candidate");
            fixture.verifyPodium(id, podium);
            fixture.level.removePlayerImmediately(fixture.owner, Entity.RemovalReason.DISCARDED);
            System.out.println("P127 FINISH SEQUENTIAL PASS: unindexed live occupant, changed exit, loaded fallback, blocked return without teleport");
            test.succeed();
        });
    }

    private static final class Fixture {
        final GameTestHelper test;
        final ServerLevel level;
        final Course course;
        final ServerPlayer owner;
        final ServerPlayer other;
        final List<RaceView> ownerFrames = new ArrayList<>();
        final List<RaceView> otherFrames = new ArrayList<>();
        final Map<ServerPlayer, RaceView> extraFrames = new HashMap<>();
        final Map<ServerPlayer, Board> extraMounts = new HashMap<>();
        final Map<Long, Runnable> actions = new HashMap<>();
        final RaceServer race;
        Board board;
        Board otherBoard;
        boolean rejectMount;
        boolean rejectOtherMount;
        Consumer<ServerPlayer> onPosition = player -> {};
        int boosts;
        int contacts;

        Fixture(GameTestHelper test) {
            this.test = test;
            level = test.getLevel();
            for (int x = 1; x <= 10; x++) {
                for (int z = 1; z <= 10; z++) level.setBlockAndUpdate(test.absolutePos(new BlockPos(x, 1, z)),
                        Blocks.STONE.defaultBlockState());
            }
            course = new Course(level.dimension(), Vec3.atLowerCornerOf(test.absolutePos(new BlockPos(0, 2, 0))));
            owner = player("RacerP119", course.entry().feet());
            other = player("WaitingP119", course.exit().feet());
            race = new RaceServer(List.of(course), (rider, start, listener) -> {
                if (rejectMount || (rider == other && rejectOtherMount)) return null;
                var mount = new Board(rider, start, listener);
                if (rider == owner) board = mount;
                else if (rider == other) otherBoard = mount;
                else extraMounts.put(rider, mount);
                return mount;
            }, (target, frame) -> {
                if (target == owner) ownerFrames.add(frame);
                else if (target == other) otherFrames.add(frame);
                else extraFrames.put(target, frame);
            }, new RaceAudience((target, scene) -> {}));
            long firstTick = level.getGameTime();
            test.onEachTick(() -> {
                var action = actions.remove(level.getGameTime() - firstTick);
                if (action != null) action.run();
                race.tick();
            });
        }

        void tick(long offset, Runnable action) {
            actions.put(offset, action);
        }

        RaceView frame() { return ownerFrames.getLast(); }
        void emitBoth(Vec3 end) {
            board.emit(end, true);
            otherBoard.emit(end, true);
        }
        void check(boolean value, String message) { test.assertTrue(value, message); }

        List<ServerPlayer> podium() {
            return List.of(owner, other, player("ThirdP127", course.p(6.5, 2.7)));
        }

        UUID admitPodium(List<ServerPlayer> podium, Function<ServerPlayer, Vec3> host) {
            var id = UUID.randomUUID();
            var interaction = new RilgarRaceLobby.Host() {
                @Override public UUID id() { return id; }
                @Override public boolean canInteract(ServerPlayer player) { return true; }
                @Override public Optional<RilgarRaceLobby.ReturnSpot> returnSpot(ServerPlayer player) {
                    return Optional.of(new RilgarRaceLobby.ReturnSpot(host.apply(player), 0));
                }
            };
            check(race.admit(course, id, podium, interaction) == RaceServer.Start.STARTED, "three riders did not mount");
            return id;
        }

        Board mount(ServerPlayer player) {
            if (player == owner) return board;
            return player == other ? otherBoard : extraMounts.get(player);
        }

        int driveToFinishLine(List<Board> mounts) {
            var route = course.points;
            tick(61, () -> mounts.forEach(mount -> mount.emit(route.getFirst().add(0, 0, .3), true)));
            int next = 62;
            for (int lap = 0; lap < 3; lap++) {
                for (int i = 1; i < route.size(); i++) {
                    var target = route.get(i);
                    tick(next++, () -> mounts.forEach(mount -> mount.emit(target, true)));
                }
                if (lap != 2) {
                    tick(next++, () -> mounts.forEach(mount -> mount.emit(route.getFirst(), true)));
                    var end = route.get(1).lerp(route.getFirst(), .5);
                    tick(next++, () -> mounts.forEach(mount -> mount.emit(end, true)));
                }
            }
            return next;
        }

        Vec3 crossFinish(Board mount, int later) {
            var target = course.points.getFirst().add(0, 0, 1.7 - later * .2);
            mount.emit(target, true);
            return target;
        }

        void verifyPodium(UUID id, List<ServerPlayer> podium) {
            var wallet = Rac1BoltLedger.get(level);
            var frames = List.of(frame(), otherFrames.getLast(), extraFrames.get(podium.getLast()));
            for (int i = 0; i < podium.size(); i++) {
                var player = podium.get(i);
                var result = frames.get(i);
                int place = i + 1;
                int amount = List.of(2000, 1000, 500).get(i);
                check(result.phase() == RaceView.Phase.RESULT && result.raceId().equals(id)
                        && result.place() == place && result.bolts() == amount
                        && result.lap() == 3 && result.milliseconds() > 0, "wrong confirmed result: " + result);
                check(wallet.balance(player.getUUID()) == amount && wallet.revision(player.getUUID()) == 1
                        && Rac1BoltLedger.confirmRaceFinish(player, id, place) == Rac1BoltLedger.RaceCredit.ALREADY_PAID
                        && wallet.revision(player.getUUID()) == 1, "wrong prize or repeated credit for place " + place);
            }
        }

        private ServerPlayer player(String name, Vec3 feet) {
            var profile = new GameProfile(UUID.randomUUID(), name);
            var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
            player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                    player, CommonListenerCookie.createInitial(profile, false)) {
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundPlayerPositionPacket) onPosition.accept(player);
                }
            };
            player.setPos(feet);
            player.setOnGround(true);
            return player;
        }

        private final class Board implements RaceBoard {
            final ServerPlayer rider;
            final Listener listener;
            final ArmorStand mount;
            Vec3 feet;
            boolean released;
            boolean retired;
            int recoveries;
            Runnable onRetire = () -> {};

            Board(ServerPlayer rider, RaceCourse.Pose start, Listener listener) {
                this.rider = rider;
                this.listener = listener;
                feet = start.feet();
                mount = new ArmorStand(level, feet.x, feet.y, feet.z);
                check(rider.startRiding(mount, true), "fixture could not mount native entity");
            }

            void emit(Vec3 to, boolean obeyLock) {
                if (obeyLock && !released) return;
                Vec3 from = feet;
                if (released) feet = to;
                var heading = to.subtract(from);
                float yaw = (float) Math.toDegrees(Math.atan2(-heading.x, heading.z));
                listener.moved(this, rider, new Sample(level.getGameTime(), mountSession(), yaw, to,
                        List.of(new RaceMotion(from, to, 0, 1)), true, false));
            }

            @Override public Vec3 feet() { return feet; }
            @Override public int entityId() { return mount.getId(); }
            @Override public float yaw() { return mount.getYRot(); }
            @Override public int mountSession() { return 1; }
            @Override public boolean mountedBy(ServerPlayer owner) { return !retired && owner.getVehicle() == mount; }
            @Override public boolean release(ServerPlayer owner, boolean value) { released = value; return mountedBy(owner); }
            @Override public boolean recover(ServerPlayer owner, RaceCourse.Pose pose) {
                feet = pose.feet();
                recoveries++;
                return mountedBy(owner);
            }
            @Override public boolean boost(ServerPlayer owner, int ticks) { boosts++; return mountedBy(owner); }
            @Override public void scrub(ServerPlayer owner, double retainedSpeed) { contacts++; }
            @Override public void retire() {
                retired = true;
                rider.stopRiding();
                mount.discard();
                onRetire.run();
            }
        }
    }

    private static final class Course implements RaceCourse {
        final ResourceKey<Level> level;
        final Vec3 origin;
        final List<Vec3> points;
        final RaceRoute route;
        boolean ready = true;

        Course(ResourceKey<Level> level, Vec3 origin) {
            this.level = level;
            this.origin = origin;
            points = List.of(p(2.5, 3.5), p(2.5, 7.5), p(2.5, 8.5), p(7.5, 8.5), p(8.5, 8.5),
                    p(8.5, 4.5), p(8.5, 1.5), p(4.5, 1.5), p(2.5, 1.5));
            var gates = List.of(gate(1, 0, 1), gate(3, 1, 0), gate(5, 0, -1), gate(7, -1, 0), gate(0, 0, 1));
            var legs = new ArrayList<RaceRoute.Leg>();
            for (int i = 0; i < 4; i++) legs.add(RaceRoute.Leg.along(points.subList(Math.max(0, 2 * i - 1), 2 * i + 2)));
            legs.add(RaceRoute.Leg.along(List.of(points.get(7), points.get(8), points.getFirst())));
            route = new RaceRoute(gates, legs, 3, true);
        }

        @Override public ResourceKey<Level> level() { return level; }
        @Override public Pose entry() { return new Pose(p(1.7, 2.7), 0); }
        @Override public Pose start() { return new Pose(p(2.5, 2.5), 0); }
        @Override public List<Pose> grid() {
            return List.of(start(), new Pose(p(3.5, 2.0), 0), new Pose(p(4.5, 2.0), 0),
                    new Pose(p(5.5, 2.0), 0), new Pose(p(6.5, 2.0), 0));
        }
        @Override public Pose exit() { return new Pose(p(3.3, 2.7), 0); }
        @Override public RaceRoute route() { return route; }
        @Override public FinishPolicy finishPolicy() { return RilgarRaceInstallation::awardPodium; }
        @Override public List<Pose> recovery(int nextGate, Vec3 rider) { return List.of(new Pose(p(2.5, 4.5), 0)); }
        @Override public boolean ready(ServerLevel level, Pose pose) { return ready; }
        @Override public boolean outOfBounds(Vec3 feet) { return feet.y < origin.y - 2; }

        @Override public List<RaceRival.Lane> rivals() {
            var lanes = new ArrayList<RaceRival.Lane>();
            var rail = points.stream().map(point -> new RaceRival.Point(point, false)).toList();
            for (int i = 0; i < 4; i++) {
                var launch = List.of(new RaceRival.Point(p(2.2 + i * .2, 2 + i * .15), false), rail.getFirst());
                var pace = new RaceRival.Pace(.46 + i * .02, .65 + i * .02, .45, 10, 15, .12, -.15, .1,
                        .07, .04, .08);
                lanes.add(new RaceRival.Lane(i, 0, launch, rail, pace));
            }
            return lanes;
        }

        @Override public List<RacePickup> pickups() {
            Vec3 half = new Vec3(.8, 1, .7);
            return List.of(new RacePickup(p(2.5, 5.5), 0, half, half, true, 30, 20, 20));
        }

        private Vec3 p(double x, double z) { return origin.add(x, 0, z); }

        private RaceGate gate(int point, int dx, int dz) {
            return new RaceGate(points.get(point), new Vec3(dx, 0, dz), 1.6, origin.y - 1, origin.y + 2);
        }
    }
}
