package com.github.giannigr.racmc.gameplay.collision.rac1;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarButtonGeometry;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.OriginalCollisionGenerator;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCrankWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainGenerator;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiMedia;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;

/** Launch data is scoped to the exact locked LevelStorageAccess, never a global current profile. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisCollisionWorld {
    private record Launch(Map<ResourceKey<Level>, NovalisCollisionIdentity> saved,
                          Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared> prepared, boolean fresh) {}
    private static final String OPT_IN = "novalis-original-collision.path";
    private static final Map<LevelStorageAccess, Launch> LAUNCHES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared>> ACTIVE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private NovalisCollisionWorld() {}

    public static void integratedLaunch(LevelStorageAccess storage, boolean fresh, NovalisCollisionMedia.Source source) {
        prepare(storage, fresh && !storage.hasWorldData(), source);
    }

    public static void dedicatedLaunch(LevelStorageAccess storage, boolean existing) {
        prepare(storage, !existing, null);
    }

    public static NovalisCollisionIdentity identity(MinecraftServer server) {
        return identity(server, NovalisLevel.LEVEL);
    }

    public static NovalisCollisionIdentity identity(MinecraftServer server, ResourceKey<Level> level) {
        var prepared = ACTIVE.getOrDefault(server, Map.of()).get(level);
        return prepared == null ? NovalisCollisionIdentity.NATIVE : prepared.identity();
    }

    /** A respawn must use the geometry admitted for this world, including native mode. */
    public static boolean matchesActiveGeometry(ServerLevel level) {
        var prepared = ACTIVE.getOrDefault(level.getServer(), Map.of()).get(level.dimension());
        var mesh = LevelTriangleMeshes.baked(level);
        return mesh == (prepared == null ? null : prepared.mesh());
    }

    /** Read-only access to the exact original admission attached to this live server level. */
    public static Optional<NovalisCollisionMedia.Prepared> activeOriginal(ServerLevel level) {
        var prepared = ACTIVE.getOrDefault(level.getServer(), Map.of()).get(level.dimension());
        return prepared != null && LevelTriangleMeshes.baked(level) == prepared.mesh()
                ? Optional.of(prepared) : Optional.empty();
    }

    public static Optional<RilgarButtonGeometry.Prepared> rilgarButtonGeometry(ServerLevel level) {
        if (!level.getServer().isSameThread()) return Optional.empty();
        return activeOriginal(level).flatMap(NovalisCollisionMedia.Prepared::rilgarButtons);
    }

    /** Race inputs are valid only on the exact level with its prepared Original mesh attached. */
    public static @Nullable NovalisCollisionMedia.Prepared originalRaceMedia(ServerLevel level) {
        return activeOriginal(level).filter(prepared -> prepared.rilgarRacers() != null).orElse(null);
    }

    static NovalisCollisionNetwork.Offer offer(MinecraftServer server) {
        var prepared = ACTIVE.getOrDefault(server, Map.of());
        Map<ResourceKey<Level>, NovalisCollisionIdentity> result = new LinkedHashMap<>();
        prepared.forEach((level, local) -> result.put(level, local.identity()));
        return new NovalisCollisionNetwork.Offer(result, NovalisCollisionMedia.stoneTopDigest(prepared),
                NovalisCollisionMedia.movers(prepared, server.isSingleplayer() && RilgarTaxiMedia.standingEnabled()));
    }

    /** Both vanilla entry points can write level.dat before the server startup event. */
    private static void prepare(LevelStorageAccess storage, boolean newlyCreated, NovalisCollisionMedia.Source integrated) {
        try {
            Path world = storage.getLevelPath(LevelResource.ROOT);
            var saved = readIdentities(world);
            boolean fresh = newlyCreated;
            Map<ResourceKey<Level>, OriginalCollisionProfile> requested = new LinkedHashMap<>();
            for (var dimension : NovalisCollisionStorage.LEVELS.values()) {
                var identity = saved.get(dimension.level());
                var profile = identity.original() ? OriginalCollisionProfiles.require(dimension.level(), identity) : null;
                if (profile == NovalisExteriorProfile.CHAIRMAN_BRIDGE && integrated == null
                        && !OriginalCollisionProfiles.ALLOW_DEDICATED_CHAIRMAN) {
                    throw new IOException("This Novalis collision profile requires an integrated server");
                }
                NovalisCollisionStorage.checkOwnership(world, dimension, identity, profile);
                if (profile != null) requested.put(dimension.level(), profile);
                if (fresh && NovalisCollisionStorage.hasRegionStorage(world, dimension)) fresh = false;
            }
            boolean required = !requested.isEmpty();
            if (fresh) {
                for (var level : OriginalCollisionProfiles.BY_LEVEL.keySet()) {
                    requested.putIfAbsent(level, OriginalCollisionProfiles.freshProfile(level, integrated != null));
                }
            }
            Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared> prepared = Map.of();
            if (!requested.isEmpty()) {
                prepared = integrated == null ? dedicatedMedia(required, requested.values(), saved)
                        : NovalisCollisionMedia.await(integrated, requested.values(), saved, true);
            }
            LAUNCHES.put(storage, new Launch(saved, prepared, fresh));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Novalis collision startup was interrupted");
        } catch (Exception failure) {
            throw startupFailure(failure);
        }
    }

    @SubscribeEvent
    public static void start(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        Path world = server.getWorldPath(LevelResource.ROOT);
        var storage = ((NovalisCollisionServerAccess) server).racmc$novalisStorage();
        Launch launch = LAUNCHES.remove(storage);
        try {
            var saved = readIdentities(world);
            if (launch == null) {
                for (var storageEntry : NovalisCollisionStorage.LEVELS.entrySet()) {
                    var identity = saved.get(storageEntry.getKey());
                    if (identity.original()) throw new IOException("Original collision was not prepared for this launch");
                    NovalisCollisionStorage.checkOwnership(world, storageEntry.getValue(), identity, null);
                }
                return;
            }
            if (!saved.equals(launch.saved)) throw new IOException("Collision activation changed during startup");
            var stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
            Map<ResourceKey<Level>, OriginalCollisionGenerator> generators = new LinkedHashMap<>();
            for (var entry : launch.prepared.entrySet()) {
                var stem = stems.get(Registries.levelToLevelStem(entry.getKey()));
                var generator = stem == null ? null : stem.generator();
                var prepared = entry.getValue();
                if (!(generator instanceof OriginalCollisionGenerator original)) {
                    throw new IOException("Original collision requires the standard terrain generator for " + entry.getKey().location());
                }
                original.validateOriginal(prepared.profile(), prepared.collision());
                generators.put(entry.getKey(), original);
            }
            for (var entry : launch.prepared.entrySet()) {
                var level = entry.getKey();
                var prepared = entry.getValue();
                if (!saved.get(level).original()) {
                    NovalisCollisionStorage.activate(world, NovalisCollisionStorage.LEVELS.get(level), prepared.identity());
                }
                generators.get(level).enableOriginal(prepared.profile(), prepared.identity());
            }
            ACTIVE.put(server, launch.prepared);
            activateCranks(server, world, launch.fresh);
            var logger = LogUtils.getLogger();
            launch.prepared.forEach((level, prepared) -> reportCoverage(level, prepared.coverage(), logger::info));
        } catch (Exception failure) {
            throw startupFailure(failure);
        }
    }

    private static void reportCoverage(ResourceKey<Level> level, List<Coverage> coverage, Consumer<String> report) {
        if (coverage.isEmpty()) return;
        // Admitted level keys are registered profiles; assembly bounds the entries and supplies synthesized text.
        var message = new StringJoiner("; ", "Original collision coverage for " + level.location() + ": ", "");
        for (var item : coverage) {
            message.add(item.support().name() + " " + item.scope() + ": " + item.detail());
        }
        report.accept(message.toString());
    }

    private static Map<ResourceKey<Level>, NovalisCollisionIdentity> readIdentities(Path world) throws IOException {
        Map<ResourceKey<Level>, NovalisCollisionIdentity> result = new LinkedHashMap<>();
        for (var storage : NovalisCollisionStorage.LEVELS.values()) {
            result.put(storage.level(), NovalisCollisionStorage.read(world, storage));
        }
        return result;
    }

    private static void activateCranks(MinecraftServer server, Path world, boolean fresh) throws IOException {
        LevelStem stem = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM)
                .get(Registries.levelToLevelStem(NovalisLevel.LEVEL));
        if (stem != null && stem.generator() instanceof NovalisTerrainGenerator) {
            NovalisCrankWorld.launch(server, world, fresh);
        }
    }

    private static IllegalStateException startupFailure(Exception failure) {
        // Some verifier exceptions include a local filename; never relay them to clients or logs.
        String reason = failure instanceof IOException ? failure.getMessage() : "Verified local collision could not be prepared";
        if (reason == null || !reason.matches("[A-Za-z0-9 ._\\[\\],:-]{1,160}")) {
            reason = "The local activation, chunk ownership or verified collision could not be validated";
        }
        return new IllegalStateException("Novalis collision startup refused: " + reason);
    }

    private static Map<ResourceKey<Level>, NovalisCollisionMedia.Prepared> dedicatedMedia(boolean required,
            Collection<OriginalCollisionProfile> profiles, Map<ResourceKey<Level>, NovalisCollisionIdentity> saved)
            throws Exception {
        Path config = FMLPaths.CONFIGDIR.get().resolve(RacMcConstants.MOD_ID).resolve(OPT_IN);
        if (Files.notExists(config, LinkOption.NOFOLLOW_LINKS)) {
            if (required) throw new IOException("This world requires dedicated original Novalis collision media");
            return Map.of();
        }
        if (!Files.isRegularFile(config, LinkOption.NOFOLLOW_LINKS) || Files.size(config) > 8192) {
            throw new IOException("Invalid dedicated Novalis collision opt-in");
        }
        String selection = Files.readString(config).strip();
        if (selection.isEmpty() && !required) return Map.of();
        if (selection.isEmpty() || selection.contains("\n") || selection.contains("\r")) {
            throw new IOException("Dedicated Novalis collision requires one local ISO path");
        }
        Path image = config.getParent().resolve(selection);
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), config)) {
            manager.verifyTemporarily(image).get(NovalisCollisionMedia.LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return NovalisCollisionMedia.await(manager::leaseCurrent, profiles, saved, false);
        }
    }

    @SubscribeEvent
    public static void loaded(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var prepared = ACTIVE.getOrDefault(level.getServer(), Map.of()).get(level.dimension());
            if (prepared != null) {
                prepared.attach(level);
                Rac1LedgeTraversal.enroll(level, prepared.mesh(), prepared.identity(), null, player -> false);
            }
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        ACTIVE.remove(event.getServer());
    }
}
