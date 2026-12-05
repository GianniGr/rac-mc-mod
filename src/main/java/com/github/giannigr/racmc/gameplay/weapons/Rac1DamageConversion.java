package com.github.giannigr.racmc.gameplay.weapons;

/** Approved conversion for original outgoing HP damage, applied once before native mitigation. */
public final class Rac1DamageConversion {
    public static final float DEFAULT_WEAPON_BOOST = 1.5F;
    private static final float MINECRAFT_HP_PER_RAC_DAMAGE = 5;

    private Rac1DamageConversion() {}

    public static float rawHp(float originalDamage) {
        return rawHp(originalDamage, DEFAULT_WEAPON_BOOST);
    }

    public static float rawHp(float originalDamage, float weaponBoost) {
        return (originalDamage * MINECRAFT_HP_PER_RAC_DAMAGE) * weaponBoost;
    }
}
