package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.NovalisCrankWorld;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatforms;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainGenerator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Launch data is scoped to the exact locked LevelStorageAccess, never a global current profile. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisCollisionWorld {
    private record Launch(NovalisCollisionIdentity saved, NovalisCollisionMedia.Prepared prepared, boolean fresh) {}
    private static final String OPT_IN = "novalis-original-collision.path";
    private static final Map<LevelStorageAccess, Launch> LAUNCHES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, NovalisCollisionMedia.Prepared> ACTIVE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private NovalisCollisionWorld() {}

    public static void integratedLaunch(LevelStorageAccess storage, boolean fresh, NovalisCollisionMedia.Source source) {
        prepare(storage, fresh && !storage.hasWorldData(), source);
    }

    public static void dedicatedLaunch(LevelStorageAccess storage, boolean existing) {
        prepare(storage, !existing, null);
    }

    public static NovalisCollisionIdentity identity(MinecraftServer server) {
        var prepared = ACTIVE.get(server);
        return prepared == null ? NovalisCollisionIdentity.NATIVE : prepared.identity();
    }

    /** Both vanilla entry points can write level.dat before the server startup event. */
    private static void prepare(LevelStorageAccess storage, boolean newlyCreated, NovalisCollisionMedia.Source integrated) {
        try {
            Path world = storage.getLevelPath(LevelResource.ROOT);
            var saved = NovalisCollisionStorage.read(world);
            NovalisCollisionStorage.checkOwnership(world, saved);
            boolean fresh = newlyCreated && !NovalisCollisionStorage.hasRegionStorage(world);
            NovalisCollisionMedia.Prepared prepared = null;
            if (saved.original() || fresh) {
                prepared = integrated == null ? dedicatedMedia(saved.original()) : NovalisCollisionMedia.await(integrated);
                if (saved.original() && (prepared == null || !saved.equals(prepared.identity()))) {
                    throw new IOException("Verified collision does not match the saved Novalis exterior");
                }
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
            var saved = NovalisCollisionStorage.read(world);
            if (launch == null) {
                if (saved.original()) throw new IOException("Original Novalis collision was not prepared for this launch");
                NovalisCollisionStorage.checkOwnership(world, saved);
                return;
            }
            if (!saved.equals(launch.saved)) throw new IOException("Novalis collision activation changed during startup");
            var prepared = launch.prepared;
            if (prepared == null) {
                activateCranks(server, world, launch.fresh);
                return;
            }
            LevelStem stem = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM)
                    .get(Registries.levelToLevelStem(NovalisLevel.LEVEL));
            if (stem == null || !(stem.generator() instanceof NovalisTerrainGenerator generator)) {
                throw new IOException("The original Novalis exterior requires the standard terrain generator");
            }
            generator.validateOriginal(prepared.mesh());
            NovalisPlatforms.validateOriginal(prepared.mesh());
            if (!saved.original()) NovalisCollisionStorage.activate(world, prepared.identity());
            generator.enableOriginal(prepared.identity());
            ACTIVE.put(server, prepared);
            activateCranks(server, world, launch.fresh);
        } catch (Exception failure) {
            throw startupFailure(failure);
        }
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

    private static NovalisCollisionMedia.Prepared dedicatedMedia(boolean required) throws Exception {
        Path config = FMLPaths.CONFIGDIR.get().resolve(RacMcConstants.MOD_ID).resolve(OPT_IN);
        if (Files.notExists(config, LinkOption.NOFOLLOW_LINKS)) {
            if (required) throw new IOException("This world requires dedicated original Novalis collision media");
            return null;
        }
        if (!Files.isRegularFile(config, LinkOption.NOFOLLOW_LINKS) || Files.size(config) > 8192) {
            throw new IOException("Invalid dedicated Novalis collision opt-in");
        }
        String selection = Files.readString(config).strip();
        if (selection.isEmpty() && !required) return null;
        if (selection.isEmpty() || selection.contains("\n") || selection.contains("\r")) {
            throw new IOException("Dedicated Novalis collision requires one local ISO path");
        }
        Path image = config.getParent().resolve(selection);
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), config)) {
            manager.verifyTemporarily(image).get(NovalisCollisionMedia.LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return NovalisCollisionMedia.await(manager::leaseCurrent);
        }
    }

    @SubscribeEvent
    public static void loaded(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension().equals(NovalisLevel.LEVEL)) {
            var prepared = ACTIVE.get(level.getServer());
            if (prepared != null) LevelTriangleMeshes.register(level, prepared.mesh());
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        ACTIVE.remove(event.getServer());
    }
}
