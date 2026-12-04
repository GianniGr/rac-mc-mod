package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.NovalisCaveWallMedia;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleRays;
import com.github.giannigr.racmc.item.weapon.bomb.Rac1Bomb;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.mechanism.NovalisChairmanBridge;
import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.worldgen.Rac1AuthoredObjects;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Level 01, class 729, placement 857. Only the wall-bearing exterior profile admits this receiver. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisCaveWall {
    private static final Map<Level, State> ACTIVE = Collections.synchronizedMap(new IdentityHashMap<>());

    private NovalisCaveWall() {}

    public static boolean supports(NovalisCollisionIdentity identity) {
        return NovalisExteriorProfile.hasCaveWall(identity);
    }

    record Geometry(TriangleMesh baked, TriangleMesh intact, AABB bounds) {
        static Geometry prepare(TriangleMesh baked, List<TriangleMesh.Triangle> faces) {
            Vec3 first = faces.getFirst().a();
            var bounds = new AABB(first, first);
            for (var face : faces) {
                for (Vec3 point : List.of(face.a(), face.b(), face.c())) {
                    bounds = bounds.minmax(new AABB(point, point));
                }
            }
            return new Geometry(baked, baked.withAdditionalTriangles(faces), bounds);
        }

        boolean owns(TriangleMesh.RayHit hit) {
            return hit.triangleId() >= baked.size() && hit.triangleId() < intact.size();
        }
    }

    private static final class State {
        final Geometry geometry;
        final NovalisCollisionIdentity identity;
        volatile boolean opened;

        State(Geometry geometry, NovalisCollisionIdentity identity, boolean opened) {
            this.geometry = geometry;
            this.identity = identity;
            this.opened = opened;
        }

        TriangleMesh mesh() { return opened ? geometry.baked() : geometry.intact(); }
    }

    static void attach(Level level, NovalisCollisionIdentity identity, Geometry geometry, boolean openedForClient) {
        if (!level.dimension().equals(NovalisLevel.LEVEL) || !supports(identity)) {
            throw new IllegalArgumentException("Invalid cave wall level or profile");
        }
        boolean opened = level instanceof ServerLevel server
                ? Receipt.get(server).matches(identity) : openedForClient;
        var state = new State(geometry, identity, opened);
        if (NovalisExteriorProfile.hasChairmanBridge(identity)) {
            LevelTriangleMeshes.register(level, geometry.baked(),
                    () -> NovalisChairmanBridge.compose(level, state.mesh()), geometry.bounds(),
                    () -> NovalisChairmanBridge.compose(level, geometry.baked()));
        } else {
            LevelTriangleMeshes.register(level, geometry.baked(), state::mesh, geometry.bounds());
        }
        ACTIVE.put(level, state);
    }

    public static TriangleMesh terrainWithoutBridge(ServerLevel level) {
        var state = ACTIVE.get(level);
        return state == null ? null : state.mesh();
    }

    public static boolean opened(Level level) {
        var state = ACTIVE.get(level);
        return state != null && state.opened;
    }

    public static void openClient(Level level, NovalisCollisionIdentity identity) {
        var state = ACTIVE.get(level);
        if (level != null && level.isClientSide && state != null && state.identity.equals(identity)) {
            state.opened = true;
        }
    }

    @SubscribeEvent
    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) ACTIVE.remove(level);
    }

    /** Called only for a normal, paid Bomb Glove projectile's terminal mesh impact. */
    public static boolean strike(ServerLevel level, Rac1Bomb bomb, Vec3 from, Vec3 to, TriangleRays.MeshHit expected) {
        var state = ACTIVE.get(level);
        if (state == null || state.opened || !level.getServer().isSameThread() || bomb.level() != level
                || !state.geometry.owns(expected.triangle())
                || !Rac1AuthoredObjects.loadedArea(level, state.geometry.bounds())
                || !Rac1AuthoredObjects.loadedArea(level, new AABB(from, to))) return false;
        var player = bomb.acceptedOwner();
        var pos = BlockPos.containing(expected.getLocation());
        if (player == null || !level.mayInteract(player, pos)
                || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) return false;

        var ray = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, bomb);
        if (!(TriangleRays.clip(level, ray) instanceof TriangleRays.MeshHit found)
                || !found.triangle().equals(expected.triangle()) || !Receipt.get(level).record(state.identity)) {
            return false;
        }
        state.opened = true;
        NovalisCollisionNetwork.wallOpened(level, state.identity);
        return true;
    }

    static final class Receipt extends SavedData {
        private static final Factory<Receipt> FACTORY =
                new Factory<>(() -> new Receipt(new CompoundTag()), (tag, registries) -> new Receipt(tag));
        private final CompoundTag data;

        Receipt(CompoundTag data) { this.data = data.copy(); }

        static Receipt get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(FACTORY, "racmc_novalis_cave_wall");
        }

        boolean matches(NovalisCollisionIdentity identity) {
            return supports(identity) && data.contains("wall", Tag.TAG_COMPOUND)
                    && data.getCompound("wall").equals(key(identity));
        }

        boolean record(NovalisCollisionIdentity identity) {
            if (!supports(identity) || data.contains("wall")) return false;
            data.put("wall", key(identity));
            setDirty();
            return true;
        }

        private static CompoundTag key(NovalisCollisionIdentity identity) {
            var tag = new CompoundTag();
            tag.putString("dimension", NovalisLevel.LEVEL.location().toString());
            tag.putInt("placement", NovalisCaveWallMedia.PLACEMENT);
            tag.putInt("class", NovalisCaveWallMedia.MOBY_CLASS);
            tag.putInt("profile", identity.profile());
            tag.putString("digest", identity.digest());
            return tag;
        }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            return tag.merge(data.copy());
        }
    }
}
