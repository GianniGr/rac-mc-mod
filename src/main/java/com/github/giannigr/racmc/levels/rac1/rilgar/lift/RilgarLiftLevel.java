package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarLiftMedia.Definition;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLift.Actor;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLift.Frame;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLift.Live;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLift.Result;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Lift;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Phase;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Opt-in district adapter; binding and transport are supplied by the district owner. */
public final class RilgarLiftLevel implements AutoCloseable {
    private static final double CALL_RADIUS = 24;
    private static final double FLOOR_CHECK = 1e-4;
    private static final int SOURCE_TICKS_PER_SERVER_TICK = 3;

    public interface Host {
        /** Loaded-only complete authored hazard coverage; empty means the region is unavailable. */
        Optional<List<AABB>> authoredHazards(AABB region);

        /** Verify that the player can receive a coordinated accepted pose/carry pair. Read-only. */
        boolean canCarry(ServerPlayer player, Lift lift, Frame predecessor);

        /** Called after all checked body placements and the accepted pose have been committed. */
        void committed(Lift lift, Frame frame, Map<ServerPlayer, Vec3> playerCarry);
    }

    private final ServerLevel level;
    private final TriangleMesh baked;
    private final long generation;
    private final Host host;
    private final EnumMap<Lift, RilgarLift> lifts = new EnumMap<>(Lift.class);
    private final Supplier<List<MovingTriangleViews.Surface>> view = this::surfaces;
    private boolean closed;

    public RilgarLiftLevel(ServerLevel level, long generation, List<Definition> definitions, CompoundTag saved, Host host) {
        this.level = level;
        this.generation = generation;
        this.host = java.util.Objects.requireNonNull(host);
        baked = LevelTriangleMeshes.get(level).orElseThrow();
        if (!level.getServer().isSameThread() || !level.dimension().equals(RilgarRaceCourse.LEVEL)
                || definitions.size() != Lift.values().length
                || !saved.isEmpty() && saved.getInt("Version") != 1) {
            throw new IllegalArgumentException("Invalid Rilgar lift level binding");
        }
        for (Definition definition : definitions) {
            Lift id = definition.route().lift();
            if (definition.baked() != baked || lifts.containsKey(id)) {
                throw new IllegalArgumentException("Rilgar lift geometry is not bound to this admission");
            }
            State state = saved.isEmpty() ? definition.initial() : readState(saved.getCompound(Integer.toString(id.row)));
            lifts.put(id, new RilgarLift(definition.route(), definition.triangles(), state, baked));
        }
        MovingTriangleViews.attach(level, view);
    }

    /** One server tick in the 60 Hz reference, preserving independent validation of all three source steps. */
    public void tick() {
        if (closed || !level.getServer().isSameThread() || LevelTriangleMeshes.get(level).orElse(null) != baked) return;
        for (var entry : lifts.entrySet()) {
            for (int step = 0; step < SOURCE_TICKS_PER_SERVER_TICK; step++) {
                if (step(entry.getKey(), entry.getValue()) != Result.ACCEPTED) break;
            }
        }
    }

    public Frame accepted(Lift id) {
        return lifts.get(id).accepted();
    }

    public CompoundTag save() {
        var result = new CompoundTag();
        result.putInt("Version", 1);
        lifts.forEach((id, lift) -> {
            result.put(Integer.toString(id.row), saveState(lift.accepted().task()));
        });
        return result;
    }

    @Override
    public void close() {
        closed = true;
        MovingTriangleViews.detach(level, view);
    }

    private List<MovingTriangleViews.Surface> surfaces() {
        boolean admitted = !closed && LevelTriangleMeshes.get(level).orElse(null) == baked;
        return lifts.entrySet().stream().map(entry -> {
            var lift = entry.getValue();
            Frame frame = lift.accepted();
            return new MovingTriangleViews.Surface(identity(entry.getKey(), frame), lift.acceptedBounds(),
                    admitted ? frame.deck() : null);
        }).toList();
    }

    private MovingTriangleViews.Identity identity(Lift id, Frame frame) {
        return new MovingTriangleViews.Identity(id.row, generation, frame.revision());
    }

    private Result step(Lift id, RilgarLift lift) {
        Frame frame = lift.accepted();
        AABB deckArea = lift.acceptedBounds().inflate(.01);
        if (loaded(deckArea) == null) return Result.UNAVAILABLE;
        var actorMap = new LinkedHashMap<UUID, Actor>();
        var entities = new LinkedHashMap<UUID, Entity>();
        for (Entity entity : level.getEntities((Entity)null, deckArea, RilgarLiftLevel::occupied)) {
            CollisionGetter blocks = loaded(entity.getBoundingBox().inflate(FLOOR_CHECK));
            if (blocks == null) return Result.UNAVAILABLE;
            actorMap.put(entity.getUUID(), actor(entity, frame, blocks));
            entities.put(entity.getUUID(), entity);
        }
        var callers = new ArrayList<UUID>();
        for (ServerPlayer player : level.players()) {
            if (!eligible(player) || player.position().subtract(frame.pose().pivot()).horizontalDistance() >= CALL_RADIUS) continue;
            CollisionGetter blocks = loaded(player.getBoundingBox().inflate(FLOOR_CHECK));
            if (blocks == null) continue;
            actorMap.computeIfAbsent(player.getUUID(), key -> actor(player, frame, blocks));
            callers.add(player.getUUID());
        }
        var proposal = lift.propose(frame, List.copyOf(actorMap.values()), callers,
                area -> snapshot(id, frame, area));
        if (proposal.result() != Result.ACCEPTED) return proposal.result();
        var playerCarry = new LinkedHashMap<ServerPlayer, Vec3>();
        for (var carry : proposal.carries()) {
            Entity entity = entities.get(carry.actor().id());
            if (entity == null || !eligible(entity) || !entity.getBoundingBox().equals(carry.actor().body())
                    || !entity.position().equals(carry.actor().feet())) return Result.STALE;
            if (entity instanceof ServerPlayer player && !carry.displacement().equals(Vec3.ZERO)) {
                if (!host.canCarry(player, id, frame)) return Result.UNAVAILABLE;
                playerCarry.put(player, carry.displacement());
            }
        }
        if (!lift.commit(proposal)) return Result.STALE;
        for (var carry : proposal.carries()) {
            if (carry.displacement().equals(Vec3.ZERO)) continue;
            Entity entity = entities.get(carry.actor().id());
            // Commit the already-validated arc, preserving the upright body and relative input.
            entity.setPos(entity.position().add(carry.displacement()));
            entity.setOnGround(true);
            entity.resetFallDistance();
        }
        if (!frame.task().equals(proposal.after().task())) host.committed(id, proposal.after(), Map.copyOf(playerCarry));
        return Result.ACCEPTED;
    }

    private Optional<Live> snapshot(Lift id, Frame frame, AABB area) {
        CollisionGetter blocks = loaded(area);
        if (blocks == null) return Optional.empty();
        var virtual = host.authoredHazards(area);
        if (virtual.isEmpty() || MovingTriangleViews.candidates(level, area).stream()
                .anyMatch(surface -> !surface.identity().equals(identity(id, frame)))) return Optional.empty();
        var solids = new ArrayList<AABB>();
        var hazards = new ArrayList<>(virtual.get());
        blocks.getBlockCollisions(null, area).forEach(shape -> solids.addAll(shape.toAabbs()));
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
            if (EntityType.PLAYER.isBlockDangerous(blocks.getBlockState(pos)) || !blocks.getFluidState(pos).isEmpty()) {
                hazards.add(new AABB(pos));
            }
        }
        var occupants = level.getEntities((Entity)null, area, RilgarLiftLevel::occupied).stream()
                .map(e -> new Actor(e.getUUID(), e.position(), e.getBoundingBox(), false, false, false)).toList();
        return Optional.of(new Live(solids, hazards, occupants));
    }

    private CollisionGetter loaded(AABB area) {
        var chunks = NovalisTerrainSupport.requiredChunks(area.inflate(2, 0, 2));
        if (chunks.isEmpty() || chunks.stream().anyMatch(pos -> !level.areEntitiesLoaded(pos.toLong()))) return null;
        return NovalisTerrainSupport.loadedBlocks(level, area);
    }

    private Actor actor(Entity entity, Frame frame, CollisionGetter blocks) {
        AABB body = entity.getBoundingBox();
        AABB sole = new AABB(body.minX, body.minY - FLOOR_CHECK, body.minZ, body.maxX, body.minY, body.maxZ);
        boolean staticFooting = blocks.getBlockCollisions(entity, sole).iterator().hasNext()
                || TriangleMovement.supported(baked, body);
        boolean grounded = entity.onGround() && (staticFooting || TriangleMovement.supported(frame.deck(), body));
        return new Actor(entity.getUUID(), entity.position(), body, grounded, eligible(entity), staticFooting);
    }

    private static boolean occupied(Entity entity) {
        return !entity.isRemoved() && !entity.isSpectator()
                && (entity instanceof LivingEntity living && living.isAlive()
                        || entity instanceof ItemEntity || entity.canBeCollidedWith());
    }

    private static boolean eligible(Entity entity) {
        if (!occupied(entity) || entity.noPhysics || entity.isPassenger() || entity.isVehicle()
                || entity instanceof LivingEntity living && living.isSleeping()) return false;
        return !(entity instanceof ServerPlayer player) || !player.getAbilities().flying
                && !SwingshotServer.ownsTravel(player) && !Rac1ClankRuntime.ownsTravel(player) && !CrankServer.ownsTravel(player);
    }

    static CompoundTag saveState(State state) {
        var row = new CompoundTag();
        row.putString("Phase", state.phase().name());
        row.putBoolean("Up", state.up());
        row.putBoolean("Cutaway", state.cutaway());
        row.putFloat("Progress", state.progress());
        row.putFloat("Velocity", state.velocity());
        row.putFloat("Fade", state.fade());
        row.putInt("Timer", state.timer());
        return row;
    }

    static State readState(CompoundTag row) {
        if (!row.contains("Phase", Tag.TAG_STRING) || !row.contains("Up", Tag.TAG_BYTE)
                || !row.contains("Cutaway", Tag.TAG_BYTE) || !row.contains("Progress", Tag.TAG_FLOAT)
                || !row.contains("Velocity", Tag.TAG_FLOAT) || !row.contains("Fade", Tag.TAG_FLOAT)
                || !row.contains("Timer", Tag.TAG_INT)) {
            throw new IllegalArgumentException("Incomplete saved Rilgar lift state");
        }
        return new State(Phase.valueOf(row.getString("Phase")), row.getBoolean("Up"), row.getBoolean("Cutaway"),
                row.getFloat("Progress"), row.getFloat("Velocity"), row.getFloat("Fade"), row.getInt("Timer"));
    }
}
