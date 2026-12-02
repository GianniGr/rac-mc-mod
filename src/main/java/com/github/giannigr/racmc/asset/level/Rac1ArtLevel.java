package com.github.giannigr.racmc.asset.level;

/** Retail RaC1 levels admitted by the client art importer. */
public enum Rac1ArtLevel {
    NOVALIS(1),
    KERWAN(3);

    private final int number;

    Rac1ArtLevel(int number) {
        this.number = number;
    }

    public int number() {
        return number;
    }
}
