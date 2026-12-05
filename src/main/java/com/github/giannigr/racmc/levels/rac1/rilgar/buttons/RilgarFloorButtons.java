package com.github.giannigr.racmc.levels.rac1.rilgar.buttons;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarButtonGeometry;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarButtonGeometry.Pair;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarButtonGeometry.Surface;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarFloorButtonMedia;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.YawClearance;
import com.github.giannigr.racmc.gameplay.collision.YawClearance.Arc;
import com.github.giannigr.racmc.gameplay.collision.YawClearance.Hull;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomVisit;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import com.github.giannigr.racmc.gameplay.trigger.AuthoredGroundedInput;
import com.github.giannigr.racmc.gameplay.trigger.AuthoredPlateContact;
import com.github.giannigr.racmc.gameplay.trigger.AuthoredTrigger;
import com.github.giannigr.racmc.gameplay.trigger.AuthoredTrigger.Site;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

/** Level-owned adapter using the shared trigger, exact rigid sweeps and one paired pose per publication. */
public final class RilgarFloorButtons implements AutoCloseable {
    private static final int MAX_NEARBY_FACES = 1024;
    private static final int MAX_OTHER_HULLS = 64;

    public enum Command { LIVE, RESTORED }

    public record FrameStamp(int plateRow, int acceptedStep, boolean installed, boolean available) {}

    public record Part(int row, Surface surface) {}

    public record Binding(Pair pair, Surface plate, RilgarFlapActuation.Pose leaves,
                          int acceptedStep, boolean installed, boolean available) {
        public FrameStamp stamp() { return new FrameStamp(pair.plate().row(), acceptedStep, installed, available); }

        /** The row, collision and draw pose are taken from the same accepted frame. */
        public List<Part> parts() {
            return List.of(new Part(pair.plate().row(), plate),
                    new Part(pair.mirrored().row(), leaves.mirrored()), new Part(pair.plain().row(), leaves.plain()));
        }
    }

    public interface Host {
        /** The exact row surface must currently participate in normal collision, including client prediction. */
        boolean ownsPlate(int row, Surface plate, ServerPlayer actor);

        /** The owning collision view and tracked pose transport are ready to carry this pair. */
        boolean canPublish(Pair pair);

        /** The preceding paired revision has reached the clients that can interact with it. */
        boolean canAdvance(Pair pair);

        /**
         * Snapshot all other authored moving collision and virtual hazards, excluding only the
         * supplied pair's managed frame. Empty optional means unavailable; never load terrain.
         */
        Optional<List<Hull>> otherObstacles(Pair pair, AABB area);

        /**
         * Publish one frame to collision and art. Loss of readiness preserves an already installed
         * pose; a never-installed frame must not create collision or art.
         */
        void accepted(Binding binding, Optional<Command> command);
    }

    private final ServerLevel level;
    private final TriangleMesh baked;
    private final Host host;
    private final List<Switch> switches;
    private boolean closed;

    public RilgarFloorButtons(ServerLevel level, ResourceLocation profile, RilgarButtonGeometry.Prepared data, Host host) {
        this.level = level;
        this.baked = data.baked();
        this.host = Objects.requireNonNull(host);
        if (!bound() || !level.dimension().equals(RilgarRaceCourse.LEVEL) || data.pairs().size() != 2) {
            throw new IllegalArgumentException("Unbound Original Rilgar button geometry");
        }
        switches = data.pairs().stream().map(pair -> new Switch(profile, pair)).toList();
    }

    public void tick() {
        if (closed || !level.getServer().isSameThread()) return;
        if (!bound()) {
            close();
            return;
        }
        if (!level.tickRateManager().runsNormally()) return;
        for (var entry : switches) entry.tick();
    }

    /** Owning-thread read for collision/pose installation before the first normal tick. */
    public List<Binding> bindings() {
        return bound() ? switches.stream().map(Switch::binding).toList() : List.of();
    }

    /** Reconstruct both collision and art from the client's matching lease, without accepting packet geometry. */
    public static Optional<Binding> reconstruct(RilgarButtonGeometry.Prepared local, FrameStamp stamp) {
        if (!RilgarFloorButtonMedia.isBoundPart(stamp.plateRow(), 830)
                || !RilgarFlapActuation.validStep(stamp.acceptedStep()) || stamp.available() && !stamp.installed()) {
            return Optional.empty();
        }
        return local.pairs().stream().filter(pair -> pair.plate().row() == stamp.plateRow()).findFirst().map(pair -> {
            var motion = new RilgarFlapActuation(pair);
            motion.resume(stamp.acceptedStep());
            return new Binding(pair, pair.plate().at(0), motion.accepted(), stamp.acceptedStep(),
                    stamp.installed(), stamp.available());
        });
    }

    @Override public void close() {
        if (closed) return;
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Rilgar button close off the level thread");
        for (var entry : switches) entry.uninstall();
        closed = true;
    }

    private boolean bound() {
        return !closed && level.getServer().isSameThread() && LevelTriangleMeshes.get(level).orElse(null) == baked;
    }

    private boolean eligible(ServerPlayer actor) {
        return actor.connection != null && level.getServer().getPlayerList().getPlayer(actor.getUUID()) == actor
                && NovalisRoomVisit.isRilgarShipVisitor(actor) && !SwingshotServer.ownsTravel(actor)
                && !Rac1ClankRuntime.ownsTravel(actor) && !CrankServer.ownsTravel(actor);
    }

    private boolean supported(int row, Surface plate, ServerPlayer player) {
        var body = player.getBoundingBox();
        return body.expandTowards(AuthoredPlateContact.CONTACT).inflate(AuthoredPlateContact.TIE).intersects(plate.bounds())
                && eligible(player) && AuthoredPlateContact.supported(level, player, plate.mesh(), baked)
                && host.ownsPlate(row, plate, player);
    }

    private boolean clear(Pair pair, RilgarFlapActuation.Arc transition) {
        var from = transition.from();
        double delta = (double) transition.to().angle() - from.angle();
        var left = new Arc(from.mirrored().hull(), pair.mirrored().worldPivot(), -delta);
        var right = new Arc(from.plain().hull(), pair.plain().worldPivot(), delta);
        var area = left.bounds().minmax(right.bounds());
        var blocks = AuthoredPlateContact.loaded(level, area);
        if (blocks == null || !YawClearance.disjoint(left, right)) return false;
        var other = host.otherObstacles(pair, area);
        if (other.isEmpty() || other.get().size() > MAX_OTHER_HULLS) return false;
        var bakedFaces = baked.triangles(area);
        if (bakedFaces.size() > MAX_NEARBY_FACES) return false;
        var obstacles = new ArrayList<>(other.get());
        blocks.getBlockCollisions(null, area).forEach(shape -> shape.toAabbs().forEach(box ->
                obstacles.add(Hull.ofBox(box))));
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
            if (!blocks.getFluidState(pos).isEmpty() || EntityType.PLAYER.isBlockDangerous(blocks.getBlockState(pos))) {
                obstacles.add(Hull.ofBox(new AABB(pos)));
            }
        }
        level.getEntities((Entity) null, area, RilgarFloorButtons::occupies)
                .forEach(entity -> obstacles.add(Hull.ofBox(entity.getBoundingBox())));
        if (obstacles.size() > MAX_NEARBY_FACES) return false;
        for (var face : bakedFaces) {
            if (!clearOf(left, right, Hull.ofTriangles(List.of(face)))) return false;
        }
        return obstacles.stream().allMatch(obstacle -> clearOf(left, right, obstacle));
    }

    private static boolean clearOf(Arc left, Arc right, Hull obstacle) {
        var fixed = Arc.fixed(obstacle);
        return YawClearance.disjoint(left, fixed) && YawClearance.disjoint(right, fixed);
    }

    private static boolean occupies(Entity entity) {
        return !entity.isRemoved() && !entity.isSpectator() && !entity.noPhysics
                && (entity instanceof LivingEntity living && living.isAlive()
                || entity instanceof ItemEntity || entity.canBeCollidedWith());
    }

    private static Site site(ResourceLocation profile, int row) {
        return new Site(RilgarRaceCourse.LEVEL, profile,
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "rilgar/moby/" + row));
    }

    private final class Switch {
        private final Pair pair;
        private final Surface plate;
        private final RilgarFlapActuation motion;
        private final AuthoredTrigger<Command> trigger;
        private boolean installed;
        private boolean available;
        private boolean announceRestore;
        private RilgarFlapActuation.Plan offered;

        private Switch(ResourceLocation profile, Pair pair) {
            this.pair = pair;
            plate = pair.plate().at(0);
            motion = new RilgarFlapActuation(pair);
            int row = pair.plate().row();
            trigger = new AuthoredTrigger<>(site(profile, row),
                    new AuthoredGroundedInput(player -> supported(row, plate, player), player -> available),
                    ignored -> sourceReady(), List.of(site(profile, pair.mirrored().row()), site(profile, pair.plain().row())),
                    Command.LIVE, (ignored, actor, targets, command) -> offered != null && clearPlan(offered),
                    AuthoredTrigger.Reset.PERSISTENT_PHASE);
            int phase = trigger.acceptedPhase(level);
            if (phase > 0 && RilgarFlapActuation.validStep(phase)) {
                motion.resume(phase);
                announceRestore = true;
            }
        }

        private Binding binding() {
            return new Binding(pair, plate, motion.accepted(), motion.acceptedStep(), installed, available);
        }

        private boolean sourceReady() {
            var bounds = plate.bounds().inflate(AuthoredPlateContact.TIE);
            var blocks = AuthoredPlateContact.loaded(level, bounds);
            return blocks != null && blocks.noBlockCollision(null, bounds);
        }

        private void tick() {
            int phase = trigger.acceptedPhase(level);
            var pose = motion.accepted();
            int expected = phase == AuthoredTrigger.UNTRIGGERED ? 0 : phase;
            if (expected != motion.acceptedStep()
                    || !sourceReady() || !host.canPublish(pair)
                    || AuthoredPlateContact.loaded(level, pose.mirrored().bounds().minmax(pose.plain().bounds())) == null) {
                setUnavailable();
                return;
            }
            if (!available) {
                if (!clear(pair, new RilgarFlapActuation.Arc(pose, pose))) return;
                installed = true;
                available = true;
                host.accepted(binding(), announceRestore ? Optional.of(Command.RESTORED) : Optional.empty());
                announceRestore = false;
            }
            if (!host.canAdvance(pair)) return;
            var plan = motion.propose();
            if (plan.arcs().isEmpty()) return;
            boolean live = phase == AuthoredTrigger.UNTRIGGERED;
            boolean accepted = live ? offer(plan)
                    : trigger.advancePhase(level, phase, plan.targetStep(), () -> clearPlan(plan));
            if (accepted) {
                motion.accept(plan);
                host.accepted(binding(), live ? Optional.of(Command.LIVE) : Optional.empty());
            }
        }

        private boolean offer(RilgarFlapActuation.Plan plan) {
            offered = plan;
            try {
                return trigger.offerPhase(level, level.players(), plan.targetStep());
            } finally {
                offered = null;
            }
        }

        private boolean clearPlan(RilgarFlapActuation.Plan plan) {
            return plan.arcs().stream().allMatch(arc -> clear(pair, arc));
        }

        private void setUnavailable() {
            if (!available) return;
            available = false;
            host.accepted(binding(), Optional.empty());
        }

        private void uninstall() {
            if (!installed) return;
            installed = false;
            available = false;
            host.accepted(binding(), Optional.empty());
        }
    }
}
