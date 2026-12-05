package com.github.giannigr.racmc.games.rac1.asset.level;

import java.util.List;

public final class Rac1LiquidGridFixtures {
    private Rac1LiquidGridFixtures() {}

    public static Rac1LiquidGridImage image() {
        int palette = Rac1LiquidGridImage.SIDE * Rac1LiquidGridImage.SIDE;
        var stored = new byte[palette + 1024];
        stored[palette] = 45;
        stored[palette + 1] = 80;
        stored[palette + 2] = 90;
        return new Rac1LiquidGridImage(15, List.of(new Rac1LiquidGridImage.Frame(stored, 0, palette)));
    }
}
