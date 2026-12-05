package com.github.giannigr.racmc.levels.loading;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelReader;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Prepares one consumer's slice on its asset worker. The consumer owns installation and retirement. */
public final class LevelLoader {
    public enum Game { RAC1, RAC2, RAC3 }

    public enum Slice { CLIENT_ART, CLIENT_AUDIO, CLIENT_COLLISION, SERVER_COLLISION, SERVER_GAMEPLAY }

    public enum Support { PLAYABLE, SCENERY_ONLY, UNRESOLVED, UNSUPPORTED }

    /** Authored archive number, scoped to a game. Separate from Minecraft dimensions and saved profiles. */
    public record LevelId(Game game, int number) {
        public LevelId {
            Objects.requireNonNull(game);
            if (number < 0) throw new IllegalArgumentException("Negative level archive number");
        }

        public static LevelId rac1(Rac1ArtLevel level) {
            return new LevelId(Game.RAC1, level.number());
        }
    }

    public record MediaMatch(Optional<String> discKey, long generation) {
        public MediaMatch {
            Objects.requireNonNull(discKey);
            if (generation < 0) throw new IllegalArgumentException("Negative media generation");
        }
    }

    public record SourceIdentity(LevelId level, Rac1DiscRevision revision, String discKey, long generation) {}

    /** Scope is a consumer-owned stable identifier (such as a placement row or linked service ID). */
    public record Coverage(String scope, Support support, String detail) {
        public Coverage {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(support);
            Objects.requireNonNull(detail);
        }
    }

    public record Data<T>(T value, List<Coverage> coverage) {
        public Data {
            Objects.requireNonNull(value);
            coverage = List.copyOf(coverage);
        }

        public static <T> Data<T> of(T value) {
            return new Data<>(value, List.of());
        }
    }

    public record Loaded<T>(SourceIdentity source, Slice slice, Data<T> data) {}

    @FunctionalInterface
    public interface Prepare<T> {
        /** Decode and validate the selected slice, without publishing or retaining source/lease. */
        Data<T> read(Rac1LevelReader.Source source) throws Exception;
    }

    private LevelLoader() {}

    /** Acquire only the verified selection for this path and generation; never try a different edition. */
    public static Rac1MediaLease openRac1(Rac1MediaManager media, Path path, MediaMatch match) throws IOException {
        var lease = match.discKey().isPresent() ? media.lease(path, match.discKey().get()) : media.leaseCurrent();
        boolean accepted = false;
        try {
            if (!lease.sourcePath().equals(path.toAbsolutePath().normalize())) {
                throw new IOException("Verified RaC1 selection does not match the requested path");
            }
            verifyRac1(lease, match);
            accepted = true;
            return lease;
        } finally {
            if (!accepted) lease.close();
        }
    }

    /**
     * Verify the borrowed lease, select the game reader and stage one typed result.
     * The owner retains its visit/profile/cache context and rechecks it before actual installation.
     * A launch may borrow one lease for all selected levels, validate the entire batch, then publish.
     */
    public static <T> Loaded<T> loadLevel(LevelId level, Game game, Slice slice, Rac1MediaLease lease,
            MediaMatch match, BooleanSupplier requestCurrent, Prepare<T> prepare) throws Exception {
        if (game != level.game()) throw new IOException("Level belongs to a different game: " + level);
        Objects.requireNonNull(slice);
        checkRequest(requestCurrent);
        var source = switch (game) {
            case RAC1 -> {
                verifyRac1(lease, match);
                yield Rac1LevelReader.select(level.number(), slice, lease);
            }
            case RAC2, RAC3 -> throw new IOException("Unsupported level reader for " + game);
        };
        var identity = new SourceIdentity(level, lease.revision(), lease.discKey(), lease.generation());
        var data = Objects.requireNonNull(prepare.read(source));
        lease.checkValid();
        checkRequest(requestCurrent);
        return new Loaded<>(identity, slice, data);
    }

    private static void verifyRac1(Rac1MediaLease lease, MediaMatch match) throws IOException {
        if (lease.generation() != match.generation()
                || match.discKey().filter(key -> !key.equals(lease.discKey())).isPresent()) {
            throw new IOException("Verified RaC1 edition or generation does not match the request");
        }
        boolean canonical = Rac1DiscCatalog.supported().profiles().stream().anyMatch(profile ->
                profile.revision() == lease.revision() && profile.matchesImageSize(lease.imageSizeBytes())
                        && Rac1DiscIdentity.key(profile.revision(), profile).equals(lease.discKey()));
        if (!canonical) throw new IOException("Unsupported verified RaC1 media identity");
        lease.checkValid();
    }

    private static void checkRequest(BooleanSupplier requestCurrent) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || !requestCurrent.getAsBoolean()) {
            throw new InterruptedIOException("Level load request retired or cancelled");
        }
    }
}
