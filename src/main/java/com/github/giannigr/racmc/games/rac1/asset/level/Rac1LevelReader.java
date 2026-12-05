package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import com.github.giannigr.racmc.levels.loading.LevelLoader.SourceIdentity;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Optional;

/** Selects the measured archive and shares one transient gameplay read for a preparation. */
public final class Rac1LevelReader {
    private Rac1LevelReader() {}

    public static Source select(int level, Slice slice, Rac1MediaLease lease) throws AssetFormatException {
        for (var candidate : Rac1ArtLevel.values()) {
            if (candidate.number() == level) return new Source(candidate, slice, lease);
        }
        throw new AssetFormatException("No verified RaC1 archive profile for level " + level);
    }

    /** Worker-local, valid only during preparation. Existing art/audio/collision decoders borrow its lease. */
    public static final class Source {
        private final Rac1ArtLevel level;
        private final Slice slice;
        private final Rac1MediaLease lease;
        private Rac1Gameplay gameplay;
        private Optional<Rac1GrindPathSource.Table> grindPaths;
        private ByteBuffer kerwanGameplay;

        private Source(Rac1ArtLevel level, Slice slice, Rac1MediaLease lease) {
            this.level = level;
            this.slice = slice;
            this.lease = lease;
        }

        public Rac1ArtLevel level() { return level; }

        public Slice slice() { return slice; }

        public Rac1MediaLease lease() { return lease; }

        public SourceIdentity identity() {
            return new SourceIdentity(LevelId.rac1(level), lease.revision(), lease.discKey(), lease.generation());
        }

        public Rac1Gameplay gameplay()
                throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
            if (slice == Slice.CLIENT_AUDIO) throw new IllegalStateException("Audio cannot request gameplay data");
            lease.checkValid();
            if (gameplay == null) {
                gameplay = kerwanGameplay == null ? Rac1Gameplay.read(lease, level)
                        : Rac1Gameplay.decode(kerwanGameplay, Rac1LevelProfile.of(level).mobys());
            }
            lease.checkValid();
            return gameplay;
        }

        /** Typed geometry for the collision census or a consumer's explicit cable or grind binding. */
        public Optional<Rac1GrindPathSource.Table> grindPaths()
                throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
            if (slice != Slice.SERVER_GAMEPLAY && slice != Slice.SERVER_COLLISION && slice != Slice.CLIENT_COLLISION) {
                throw new IllegalStateException("Expected collision or server gameplay preparation");
            }
            lease.checkValid();
            if (grindPaths == null) {
                var archive = new Rac1GrindPathSource.Archive(LevelId.rac1(level), lease.discKey());
                // Kerwan cables have always depended on verified art and their own table, independently of MOBYs.
                grindPaths = kerwanGameplay == null ? gameplay().grindPaths(archive)
                        : Rac1GrindPathSource.decode(archive, kerwanGameplay);
            }
            lease.checkValid();
            return grindPaths;
        }

        void verifyKerwanCableSource()
                throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
            if (level != Rac1ArtLevel.KERWAN) throw new AssetFormatException("Not the Kerwan cable archive");
            if (kerwanGameplay == null) {
                kerwanGameplay = Rac1LevelMedia.read(lease, level).gameplay();
                grindPaths = null;
            }
        }
    }
}
