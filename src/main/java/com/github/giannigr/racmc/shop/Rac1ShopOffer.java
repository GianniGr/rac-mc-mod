package com.github.giannigr.racmc.shop;

import com.github.giannigr.racmc.item.weapon.Rac1AmmoPolicy;

/** Server allowlist; the client selects a row, never a price, an item or a grant. */
public enum Rac1ShopOffer {
    BLASTER(Rac1AmmoPolicy.BLASTER, "Blaster"),
    BOMB_AMMO(Rac1AmmoPolicy.BOMB_GLOVE, "Bomb Glove"),
    BOMB_STARTER(Rac1AmmoPolicy.BOMB_GLOVE, "Bomb Glove"),
    DEVASTATOR(Rac1AmmoPolicy.DEVASTATOR, "Devastator");

    private final Rac1AmmoPolicy stock;
    private final String label;
    Rac1ShopOffer(Rac1AmmoPolicy stock, String label) {
        this.stock = stock;
        this.label = label;
    }
    public Rac1AmmoPolicy stock() { return stock; }
    public String label() { return label; }
    /** BOMB_AMMO is the stable Bomb stock wire ID; kiosk kind is derived by the server.
     * The legacy free-claim ordinal is reserved and never purchasable. */
    public boolean permitted(boolean portable) { return this != BOMB_STARTER; }
}
