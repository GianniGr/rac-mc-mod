package com.github.giannigr.racmc.novalis.mechanism;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.NovalisChairmanBridgeMedia.Frame;
import com.github.giannigr.racmc.asset.level.NovalisChairmanBridgeMedia.Geometry;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.collision.NovalisCaveWall;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionNetwork;
import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.story.ChairmanBridgePhase;
import com.github.giannigr.racmc.story.StoryServer;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** Publishes a single immutable pose for both class-746 halves and their collider. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisChairmanBridge {
    public static final int LOWERING_TICKS = ChairmanBridgePhase.LOWERING_TICKS;
    private static final Map<Level, Installation> ACTIVE = Collections.synchronizedMap(new IdentityHashMap<>());

    private NovalisChairmanBridge() {}

    private static final class Installation {
        private final NovalisCollisionIdentity identity;
        private final Geometry geometry;
        private volatile Accepted accepted;
        private final Map<TriangleMesh, TriangleMesh> views = new IdentityHashMap<>();

        Installation(NovalisCollisionIdentity identity, Geometry geometry, int ticks) {
            this.identity = identity;
            this.geometry = geometry;
            accepted = sample(ticks);
        }

        private Accepted sample(int ticks) {
            return new Accepted(ticks, geometry.frame(raiseAt(ticks)));
        }

        synchronized void publish(int ticks) {
            if (ticks <= accepted.ticks()) return;
            accepted = sample(ticks);
            views.clear();
        }

        synchronized TriangleMesh compose(TriangleMesh base) {
            return views.computeIfAbsent(base, mesh -> mesh.withAdditionalTriangles(accepted.frame().faces()));
        }
    }

    private record Accepted(int ticks, Frame frame) {}

    public static void attach(Level level, NovalisCollisionIdentity identity, Geometry geometry, int initialTicks) {
        if (!level.dimension().equals(NovalisLevel.LEVEL) || !NovalisExteriorProfile.hasChairmanBridge(identity)
                || !validTicks(initialTicks) || ACTIVE.putIfAbsent(level, new Installation(identity, geometry, initialTicks)) != null) {
            throw new IllegalArgumentException("Invalid Chairman bridge installation");
        }
        if (level instanceof ServerLevel serverLevel) {
            var installation = ACTIVE.get(level);
            StoryServer.get(serverLevel.getServer()).chairmanBridgePhase(serverLevel)
                    .ifPresent(state -> installation.publish(state.loweredTicks()));
        }
    }

    public static boolean validTicks(int ticks) {
        return ticks >= 0 && ticks <= LOWERING_TICKS;
    }

    private static double raiseAt(int ticks) {
        return (LOWERING_TICKS - ticks) / (double) LOWERING_TICKS;
    }

    public static TriangleMesh compose(Level level, TriangleMesh terrain) {
        var bridge = ACTIVE.get(level);
        return bridge == null ? terrain : bridge.compose(terrain);
    }

    public static @Nullable Frame frame(Level level) {
        var bridge = ACTIVE.get(level);
        return bridge == null ? null : bridge.accepted.frame();
    }

    public static int loweredTicks(Level level) {
        var bridge = ACTIVE.get(level);
        return bridge == null ? 0 : bridge.accepted.ticks();
    }

    public static void updateClient(@Nullable Level level, NovalisCollisionIdentity identity, int ticks) {
        var bridge = level == null || !level.isClientSide ? null : ACTIVE.get(level);
        if (bridge != null && bridge.identity.equals(identity) && validTicks(ticks)) bridge.publish(ticks);
    }

    @SubscribeEvent
    private static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
        var bridge = ACTIVE.get(level);
        if (bridge == null || bridge.accepted.ticks() == LOWERING_TICKS) return;
        var terrain = NovalisCaveWall.terrainWithoutBridge(level);
        if (terrain == null) return;
        var story = StoryServer.get(level.getServer());
        var state = story.chairmanBridgePhase(level).orElse(null);
        int ticks = bridge.accepted.ticks();
        if (state == null || state.loweredTicks() != ticks) return;
        if (ChairmanBridgeSweep.clear(level, terrain, bridge.geometry, raiseAt(ticks), raiseAt(ticks + 1))
                && story.advanceChairmanBridge(level, state)) {
            bridge.publish(ticks + 1);
            NovalisCollisionNetwork.bridgeAdvanced(level, bridge.identity, ticks + 1);
        }
    }

    @SubscribeEvent
    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) ACTIVE.remove(level);
    }
}
