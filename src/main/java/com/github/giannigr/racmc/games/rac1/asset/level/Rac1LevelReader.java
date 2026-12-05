package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import java.io.IOException;
import java.util.Optional;

/** Selects the measured archive and shares one lazy gameplay decode for a preparation. */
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

        private Source(Rac1ArtLevel level, Slice slice, Rac1MediaLease lease) {
            this.level = level;
            this.slice = slice;
            this.lease = lease;
        }

        public Rac1ArtLevel level() { return level; }

        public Slice slice() { return slice; }

        public Rac1MediaLease lease() { return lease; }

        public Rac1Gameplay gameplay()
                throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
            if (slice == Slice.CLIENT_AUDIO) throw new IllegalStateException("Audio cannot request gameplay data");
            if (gameplay == null) gameplay = Rac1Gameplay.read(lease, level);
            return gameplay;
        }

        /** Typed geometry for a gameplay consumer's explicit cable or grind binding. */
        public Optional<Rac1GrindPathSource.Table> grindPaths()
                throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
            if (slice != Slice.SERVER_GAMEPLAY) throw new IllegalStateException("Expected server gameplay preparation");
            var archive = new Rac1GrindPathSource.Archive(LevelId.rac1(level), lease.discKey());
            return gameplay().grindPaths(archive);
        }
    }
}
