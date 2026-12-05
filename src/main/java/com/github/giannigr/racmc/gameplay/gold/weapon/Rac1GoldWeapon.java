package com.github.giannigr.racmc.gameplay.gold.weapon;

import java.util.List;
import java.util.Optional;

/** Stable family keys shared by the Novalis offers, ownership, and presentation. */
public enum Rac1GoldWeapon {
    TESLA_CLAW(0, "tesla_claw", "racmc:tesla_claw", 60_000),
    BOMB_GLOVE(1, "bomb_glove", "racmc:bomb_glove", 20_000),
    DEVASTATOR(2, "devastator", "racmc:devastator", 60_000),
    PYROCITOR(3, "pyrocitor", "racmc:pyrocitor", 30_000),
    MINE_GLOVE(4, "mine_glove", "racmc:mine_glove", 10_000),
    BLASTER(5, "blaster", "racmc:blaster", 20_000),
    MORPH_O_RAY(6, "morph_o_ray", "racmc:morph_o_ray", 20_000),
    GLOVE_OF_DOOM(7, "glove_of_doom", "racmc:glove_of_doom", 10_000),
    DECOY_GLOVE(8, "decoy_glove", "racmc:decoy_glove", 10_000),
    SUCK_CANNON(9, "suck_cannon", "racmc:suck_cannon", 10_000);

    public static final int GOLD_BOLT_PRICE = 4;
    private static final List<Rac1GoldWeapon> FAMILIES = List.of(values());

    private final int index;
    private final String id;
    private final String baseItemId;
    private final int normalBoltPrice;

    Rac1GoldWeapon(int index, String id, String baseItemId, int normalBoltPrice) {
        this.index = index;
        this.id = id;
        this.baseItemId = baseItemId;
        this.normalBoltPrice = normalBoltPrice;
    }

    /** The verified case key, independent of enum declaration order. */
    public int index() {
        return index;
    }

    public String id() {
        return id;
    }

    public String baseItemId() {
        return baseItemId;
    }

    public int normalBoltPrice() {
        return normalBoltPrice;
    }

    public static Optional<Rac1GoldWeapon> byIndex(int index) {
        return FAMILIES.stream().filter(family -> family.index == index).findFirst();
    }

    public static Optional<Rac1GoldWeapon> byId(String id) {
        return FAMILIES.stream().filter(family -> family.id.equals(id)).findFirst();
    }

    public static Optional<Rac1GoldWeapon> byBaseItemId(String baseItemId) {
        return FAMILIES.stream().filter(family -> family.baseItemId.equals(baseItemId)).findFirst();
    }
}
