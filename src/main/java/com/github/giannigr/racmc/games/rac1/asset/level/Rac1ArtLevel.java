package com.github.giannigr.racmc.games.rac1.asset.level;

/** Retail RaC1 levels admitted by the client art importer. */
public enum Rac1ArtLevel {
    NOVALIS(1),
    ARIDIA(2),
    KERWAN(3),
    RILGAR_RACE_COURSE(5);

    private final int number;

    Rac1ArtLevel(int number) {
        this.number = number;
    }

    public int number() {
        return number;
    }
}
