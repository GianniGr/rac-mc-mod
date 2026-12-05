package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.crank.CrankMechanism;
import com.github.giannigr.racmc.gameplay.crank.CrankPlacement;
import com.github.giannigr.racmc.gameplay.crank.CrankRegistry;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismTrack;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCrankWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainGenerator;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.ToDoubleBiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Level-thread adapter: every receiver samples the crank owner's one accepted progress value. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisMechanismCollision {
    private record Target(NovalisMechanismTracks.Receiver receiver, AABB bounds) {}

    private static final List<Target> TARGETS = NovalisMechanismTracks.RECEIVERS.stream().map(receiver ->
            new Target(receiver, receiver.track().sweep(0, 1).stream().map(MechanismTrack.SweptPiece::bounds)
                    .reduce(AABB::minmax).orElseThrow())).toList();
    private static final List<Integer> CRANK_PLACEMENTS = TARGETS.stream()
            .map(target -> target.receiver.crankPlacement()).distinct().toList();
    private static volatile ToDoubleBiFunction<Level, Integer> clientProgress = (level, placement) -> Double.NaN;

    private NovalisMechanismCollision() {}

    /** Client initialization only. NaN means the level has no accepted frame for this installation. */
    public static void installClientProgress(ToDoubleBiFunction<Level, Integer> progress) {
        clientProgress = Objects.requireNonNull(progress);
    }

    @SubscribeEvent
    public static void register(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> CrankRegistry.register(NovalisLevel.LEVEL.location(), NovalisCranks.PLACEMENTS,
                NovalisMechanismCollision::tryApply));
    }

    @SubscribeEvent
    public static void enableTerrain(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension().equals(NovalisLevel.LEVEL)
                && NovalisCrankWorld.active(level.getServer())
                && level.getChunkSource().getGenerator() instanceof NovalisTerrainGenerator terrain) {
            terrain.enableNativeCrankSills();
        }
    }

    public static boolean active(Level level) {
        if (!NovalisLevel.LEVEL.equals(level.dimension())) return false;
        if (level instanceof ServerLevel serverLevel) {
            return serverLevel.getServer().isSameThread() && NovalisCrankWorld.active(serverLevel.getServer());
        }
        return level.isClientSide() && CRANK_PLACEMENTS.stream()
                .anyMatch(placement -> MechanismTrack.validProgress(clientProgress.applyAsDouble(level, placement)));
    }

    public static List<MechanismBox> pieces(Level level, AABB query) {
        var server = level instanceof ServerLevel serverLevel ? serverLevel : null;
        if (server != null ? !active(server) : !level.isClientSide() || !NovalisLevel.LEVEL.equals(level.dimension())) {
            return WaterworksStones.pieces(level, query);
        }
        var result = new ArrayList<>(WaterworksStones.pieces(level, query));
        for (Target target : TARGETS) {
            if (target.bounds.intersects(query)) {
                var receiver = target.receiver;
                double progress = server == null ? clientProgress.applyAsDouble(level, receiver.crankPlacement())
                        : CrankServer.progress(server, NovalisCranks.id(receiver.crankPlacement()));
                if (!MechanismTrack.validProgress(progress)) continue;
                receiver.track().pieces(progress).stream().filter(piece -> piece.bounds().intersects(query))
                        .forEach(result::add);
            }
        }
        return result;
    }

    public static boolean blocksRay(Level level, Vec3 from, Vec3 to) {
        return pieces(level, new AABB(from, to).inflate(1e-6)).stream()
                .anyMatch(piece -> Double.isFinite(piece.clip(from, to)));
    }

    static Optional<Vec3> tryApply(ServerLevel level, CrankPlacement placement, double previous, double proposed,
                                   ServerPlayer operator, CrankMechanism.Motion motion) {
        if (!active(level) || !NovalisCranks.PLACEMENTS.contains(placement) || (operator == null) != (motion == null)
                || !MechanismTrack.validProgress(previous) || !MechanismTrack.validProgress(proposed)
                || !(level.getChunkSource().getGenerator() instanceof NovalisTerrainGenerator terrain)
                || terrain.usesOriginalCollision() != LevelTriangleMeshes.get(level).isPresent()) {
            return Optional.empty();
        }
        var targets = TARGETS.stream().filter(target -> placement.id().equals(
                NovalisCranks.id(target.receiver.crankPlacement()))).toList();
        if (targets.isEmpty() || !targets.stream().map(target -> NovalisCranks.id(target.receiver.placement()))
                .toList().equals(placement.targets())) {
            return Optional.empty();
        }
        MechanismOperatorPath.Standing standing = null;
        if (operator != null) {
            standing = MechanismOperatorPath.resolve(level, placement, operator, motion).orElse(null);
            if (standing == null) {
                return Optional.empty();
            }
        }
        if (previous != proposed) {
            AABB actorPath = standing == null ? null : standing.sweptBody();
            for (Target target : targets) {
                if (!clear(level, terrain, target.receiver.track().sweep(previous, proposed), operator, actorPath)) {
                    return Optional.empty();
                }
            }
        }
        return Optional.of(standing == null ? Vec3.ZERO : standing.feet());
    }

    private static boolean clear(ServerLevel level, NovalisTerrainGenerator terrain,
                                 List<MechanismTrack.SweptPiece> sweep, ServerPlayer operator, AABB actorPath) {
        AABB bounds = sweep.stream().map(MechanismTrack.SweptPiece::bounds).reduce(AABB::minmax).orElseThrow();
        CollisionGetter blocks = NovalisTerrainSupport.loadedBlocks(level, bounds);
        if (blocks == null || actorPath != null && hits(sweep, actorPath)) {
            return false;
        }
        for (Entity entity : level.getEntities(operator, bounds.inflate(1e-6),
                entity -> !entity.isSpectator() && !entity.noPhysics && entity.isAlive())) {
            if (hits(sweep, entity.getBoundingBox())) {
                return false;
            }
        }
        // The baked mesh is authored scenery; the receiver can intentionally recess into it.
        // Ignore only identical authored voxel states at their original coordinates.
        int bottom = Mth.floor(bounds.minY) - 1;
        int top = Mth.floor(bounds.maxY) + 2;
        for (int x = Mth.floor(bounds.minX) - 1; x <= Mth.floor(bounds.maxX) + 1; x++) {
            for (int z = Mth.floor(bounds.minZ) - 1; z <= Mth.floor(bounds.maxZ) + 1; z++) {
                BlockState[] authored = null;
                for (int y = bottom; y < top; y++) {
                    var pos = new BlockPos(x, y, z);
                    var actual = blocks.getBlockState(pos);
                    if (actual.isAir()) {
                        continue;
                    }
                    for (AABB part : actual.getCollisionShape(blocks, pos).toAabbs()) {
                        if (hits(sweep, part.move(pos.getX(), pos.getY(), pos.getZ()))) {
                            if (authored == null) {
                                authored = terrain.authoredColumn(x, z, bottom, top);
                            }
                            if (actual != authored[y - bottom]) {
                                return false;
                            }
                            break;
                        }
                    }
                }
            }
        }
        return true;
    }

    private static boolean hits(List<MechanismTrack.SweptPiece> sweep, AABB obstruction) {
        return sweep.stream().anyMatch(piece -> piece.intersects(obstruction));
    }
}
