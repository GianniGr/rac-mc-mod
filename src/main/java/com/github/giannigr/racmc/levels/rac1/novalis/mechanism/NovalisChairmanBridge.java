package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia.Endpoint;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia.Frame;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCaveWall;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionNetwork;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import com.github.giannigr.racmc.gameplay.story.ChairmanBridgePhase;
import com.github.giannigr.racmc.gameplay.story.StoryServer;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** Publishes both class-746 halves at the verified lowered endpoint in one transition. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisChairmanBridge {
    private static final Map<Level, Installation> ACTIVE = Collections.synchronizedMap(new IdentityHashMap<>());

    private NovalisChairmanBridge() {}

    static final class Installation {
        private final NovalisCollisionIdentity identity;
        private final Endpoint endpoint;
        private volatile boolean deployed;
        private final Map<TriangleMesh, TriangleMesh> views = new IdentityHashMap<>();

        Installation(NovalisCollisionIdentity identity, Endpoint endpoint) {
            this.identity = identity;
            this.endpoint = endpoint;
        }

        void publish() {
            deployed = true;
        }

        @Nullable Frame frame(@Nullable TriangleMesh terrain) {
            return deployed && endpoint.supports(terrain) ? endpoint.frame() : null;
        }

        synchronized TriangleMesh compose(TriangleMesh base) {
            var frame = frame(base);
            return frame == null ? base : views.computeIfAbsent(base, mesh -> mesh.withAdditionalTriangles(frame.faces()));
        }
    }

    public static void attach(Level level, NovalisCollisionIdentity identity, Endpoint endpoint, boolean clientDeployed) {
        var installation = new Installation(identity, endpoint);
        if (!level.dimension().equals(NovalisLevel.LEVEL) || !NovalisExteriorProfile.hasChairmanBridge(identity)
                || !endpoint.supports(NovalisCaveWall.terrainWithoutBridge(level))
                || ACTIVE.putIfAbsent(level, installation) != null) {
            throw new IllegalArgumentException("Invalid Chairman bridge installation");
        }
        if (level instanceof ServerLevel server) {
            // A saved deployment is already part of this verified terrain. Reinstall before movement,
            // including for players saved on the deck; transition clearance only applies to a new deployment.
            if (StoryServer.get(server.getServer()).chairmanBridgePhase(server).filter(ChairmanBridgePhase::deployed).isPresent()) {
                installation.publish();
            }
        } else if (clientDeployed) {
            installation.publish();
        }
    }

    public static TriangleMesh compose(Level level, TriangleMesh terrain) {
        var bridge = ACTIVE.get(level);
        return bridge == null ? terrain : bridge.compose(terrain);
    }

    public static @Nullable Frame frame(Level level) {
        var bridge = ACTIVE.get(level);
        return bridge == null ? null : bridge.frame(NovalisCaveWall.terrainWithoutBridge(level));
    }

    public static boolean deployed(Level level) {
        return frame(level) != null;
    }

    public static void deployClient(@Nullable Level level, NovalisCollisionIdentity identity) {
        var bridge = level == null || !level.isClientSide ? null : ACTIVE.get(level);
        if (bridge != null && bridge.identity.equals(identity)
                && bridge.endpoint.supports(NovalisCaveWall.terrainWithoutBridge(level))) bridge.publish();
    }

    @SubscribeEvent
    private static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
        var bridge = ACTIVE.get(level);
        if (bridge == null || bridge.deployed
                || !bridge.endpoint.supports(NovalisCaveWall.terrainWithoutBridge(level))) return;
        var story = StoryServer.get(level.getServer());
        var state = story.chairmanBridgePhase(level).orElse(null);
        if (state != null && !state.deployed() && state.action().installation().equals(bridge.identity)
                && endpointClear(level, bridge.endpoint) && story.deployChairmanBridge(level, state)) {
            bridge.publish();
            NovalisCollisionNetwork.bridgeDeployed(level, bridge.identity);
        }
    }

    private static boolean endpointClear(ServerLevel level, Endpoint endpoint) {
        var area = endpoint.area();
        // A conservative envelope protects both halves, the bank support and the measured head band.
        // It is a clearance query, not a collider or a replacement for the verified receiver.
        for (var view : ChairmanBridgeSweep.blockViews(area)) {
            var blocks = NovalisTerrainSupport.loadedBlocks(level, view);
            if (blocks == null || NovalisTerrainSupport.requiredChunks(view).stream().anyMatch(chunk ->
                    !level.areEntitiesLoaded(chunk.toLong()) || !level.isPositionEntityTicking(chunk.getWorldPosition()))
                    || !blocks.noBlockCollision(null, view)
                    || BlockPos.betweenClosedStream(view).anyMatch(pos ->
                            EntityType.PLAYER.isBlockDangerous(blocks.getBlockState(pos))
                                    || !blocks.getFluidState(pos).isEmpty())) {
                return false;
            }
        }
        return MovingTriangleViews.candidates(level, area).isEmpty() && WaterworksStones.nativeTops(level, area).isEmpty()
                && level.getEntities((Entity) null, area, e -> !e.isRemoved() && !e.isSpectator() && !e.noPhysics).isEmpty();
    }

    @SubscribeEvent
    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) ACTIVE.remove(level);
    }
}
