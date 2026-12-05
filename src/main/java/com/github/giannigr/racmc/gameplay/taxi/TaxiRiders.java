package com.github.giannigr.racmc.gameplay.taxi;

import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisMeshContacts;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Status;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Deck;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class TaxiRiders {
    private static final double EPSILON = 1E-7;
    private static final double CONTACT = .001;

    private TaxiRiders() {}

    record Rider(ServerPlayer player, Vec3 feet, AABB body) {
        Vec3 at(Motion motion) { return motion.from().carryTo(motion.to(), feet); }
    }

    static List<Rider> onDeck(ServerLevel level, Deck deck, Pose pose, StandingTaxi.World world) {
        return level.players().stream().filter(player -> world.eligible(player) && contacts(player, deck, pose))
                .map(player -> new Rider(player, player.position(),
                        player.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(player.position())))
                .toList();
    }

    /** Support for normal walking and the vanilla floating check, scoped to the current accepted deck. */
    public static boolean hasFooting(ServerPlayer player, Deck deck, Pose pose) {
        return contacts(player, deck, pose)
                && readiness(player.serverLevel(), player.getBoundingBox().minmax(deck.bounds(pose))) == Status.READY;
    }

    public static boolean hasLiveFooting(ServerPlayer player) {
        var area = player.getBoundingBox().inflate(0, CONTACT, 0);
        return !player.serverLevel().getEntities(player, area, entity -> entity instanceof StandingTaxi.View taxi
                && taxi.hasTaxiFooting(player)).isEmpty();
    }

    private static boolean contacts(ServerPlayer player, Deck deck, Pose pose) {
        if (!player.isAlive() || player.isRemoved() || player.isSpectator() || player.isPassenger()
                || player.isVehicle() || player.isSleeping() || player.isFallFlying() || player.isSwimming()
                || player.getAbilities().flying || player.noPhysics || player.getDeltaMovement().y > CONTACT
                || player.connection == null || !player.connection.isAcceptingMessages()) return false;
        var body = player.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(player.position());
        AABB deckBounds = deck.bounds(pose);
        return body.inflate(0, CONTACT, 0).intersects(deckBounds) && deck.supports(pose, body);
    }

    /** Validate collision query cells and the neighbor halo before looking up world shapes or occupants. */
    public static Status readiness(ServerLevel level, AABB bounds) {
        var border = level.getWorldBorder();
        if (bounds.minY < level.getMinBuildHeight() || bounds.maxY > level.getMaxBuildHeight()
                || bounds.minX < border.getMinX() || bounds.maxX > border.getMaxX()
                || bounds.minZ < border.getMinZ() || bounds.maxZ > border.getMaxZ()) return Status.BLOCKED;
        var chunks = NovalisTerrainSupport.requiredChunks(bounds.inflate(2, 0, 2));
        if (chunks.isEmpty()) return Status.UNAVAILABLE;
        for (var pos : chunks) {
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                    || !level.areEntitiesLoaded(pos.toLong())) return Status.UNAVAILABLE;
        }
        return Status.READY;
    }

    static Status check(ServerLevel level, Entity taxi, Deck deck, Motion motion, Rider rider,
                        List<ServerPlayer> carried) {
        for (var interval : motion.segments()) {
            var start = motion.from().carryTo(interval.from(), rider.feet());
            AABB body = rider.body().move(start.subtract(rider.feet()));
            Vec3 step = interval.from().carryTo(interval.to(), start).subtract(start);
            double margin = interval.arcMargin(start.subtract(interval.from().pivot()));
            AABB expanded = body.inflate(margin, 0, margin);
            AABB area = expanded.expandTowards(step);
            var ready = readiness(level, area);
            if (ready != Status.READY) return ready;
            AABB arrived = body.move(step);
            if (!deck.supports(interval.to(), arrived)
                    || !NovalisMeshContacts.clearSweep(level, expanded, step)
                    || !NovalisMeshContacts.clear(level, expanded.move(step))
                    || !level.getEntities(rider.player(), area, entity -> entity != taxi && occupant(entity)
                        && !carried.contains(entity) && hits(expanded, step, entity.getBoundingBox())).isEmpty()
                    || level.players().stream().anyMatch(other -> !carried.contains(other) && occupant(other)
                        && hits(expanded, step, other.getBoundingBox()))) return Status.BLOCKED;
            for (var shape : level.getBlockCollisions(rider.player(), area)) {
                for (var box : shape.toAabbs()) {
                    if (hits(expanded, step, box)) return Status.BLOCKED;
                }
            }
            if (BlockPos.betweenClosedStream(area.deflate(EPSILON)).anyMatch(pos ->
                    EntityType.PLAYER.isBlockDangerous(level.getBlockState(pos))
                    || !level.getFluidState(pos).isEmpty())) return Status.BLOCKED;
        }
        return Status.READY;
    }

    static boolean separated(Motion motion, List<Rider> riders) {
        for (int i = 0; i < riders.size(); i++) {
            Rider one = riders.get(i);
            for (int j = i + 1; j < riders.size(); j++) {
                Rider other = riders.get(j);
                for (var interval : motion.segments()) {
                    Vec3 first = motion.from().carryTo(interval.from(), one.feet());
                    Vec3 second = motion.from().carryTo(interval.from(), other.feet());
                    Vec3 separation = first.subtract(second);
                    Vec3 step = interval.from().carryTo(interval.to(), first).subtract(interval.from().carryTo(interval.to(), second))
                            .subtract(separation);
                    double margin = interval.arcMargin(separation);
                    if (hits(one.body().move(first.subtract(one.feet())).inflate(margin, 0, margin),
                            step, other.body().move(second.subtract(other.feet())))) return false;
                }
            }
        }
        return true;
    }

    public static boolean occupant(Entity entity) {
        return !entity.isSpectator() && !entity.isRemoved()
                && (entity instanceof LivingEntity living && living.isAlive() || entity.canBeCollidedWith());
    }

    private static boolean hits(AABB body, Vec3 step, AABB obstacle) {
        Vec3 from = body.getCenter();
        Vec3 to = from.add(step);
        AABB expanded = obstacle.inflate(body.getXsize() * .5 - EPSILON,
                body.getYsize() * .5 - EPSILON, body.getZsize() * .5 - EPSILON);
        return expanded.contains(from) || expanded.contains(to) || expanded.clip(from, to).isPresent();
    }
}
