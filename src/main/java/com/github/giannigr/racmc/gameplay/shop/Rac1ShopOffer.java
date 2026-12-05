package com.github.giannigr.racmc.gameplay.shop;

import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveStock;
import java.util.Arrays;
import java.util.List;

/** Server allowlist; the client selects a row, never a price, an item or a grant. */
public enum Rac1ShopOffer {
    BLASTER(0, Rac1AmmoPolicy.BLASTER),
    BOMB_AMMO(1, Rac1AmmoPolicy.BOMB_GLOVE),
    BOMB_STARTER(2, Rac1AmmoPolicy.BOMB_GLOVE),
    DEVASTATOR(3, Rac1AmmoPolicy.DEVASTATOR),
    PYROCITOR(4, Rac1AmmoPolicy.PYROCITOR),
    TESLA_CLAW(5, Rac1AmmoPolicy.TESLA_CLAW),
    MINE_GLOVE(MineGloveStock.SHOP_OFFER, Rac1AmmoPolicy.MINE_GLOVE),
    GLOVE_OF_DOOM(7, Rac1AmmoPolicy.GLOVE_OF_DOOM),
    DECOY_GLOVE(8, Rac1AmmoPolicy.DECOY_GLOVE),
    DRONE_DEVICE(9, Rac1AmmoPolicy.DRONE_DEVICE),
    VISIBOMB_GUN(10, Rac1AmmoPolicy.VISIBOMB_GUN),
    RYNO_AMMO(11, Rac1AmmoPolicy.RYNO),
    WALLOPER(12, Rac1AmmoPolicy.WALLOPER),
    TAUNTER(13, Rac1AmmoPolicy.TAUNTER);

    private final int wireId;
    private final Rac1AmmoPolicy stock;
    Rac1ShopOffer(int wireId, Rac1AmmoPolicy stock) {
        this.wireId = wireId;
        this.stock = stock;
    }

    public int wireId() { return wireId; }
    static Rac1ShopOffer fromWire(int id) {
        for (var offer : values()) if (offer.wireId == id) return offer;
        throw new IllegalArgumentException("Unknown shop offer wire ID: " + id);
    }

    public Rac1AmmoPolicy stock() { return stock; }
    public boolean ammoOnly() { return this == RYNO_AMMO; }
    public boolean weaponOnly() { return !stock.hasAmmo(); }
    /** Preserve legacy command admission for smaller catalogs; inventory quotes still enforce their own cap. */
    public int maxRequestQuantity() {
        if (weaponOnly()) return 1;
        if (ammoOnly()) return stock.cap();
        return Math.clamp(stock.cap(),Rac1AmmoPolicy.BLASTER.cap(),Rac1AmmoPolicy.MAX_ORDER);
    }
    public String label() {
        return switch (this) {
            case BLASTER -> "Blaster";
            case BOMB_AMMO, BOMB_STARTER -> "Bomb Glove";
            case DEVASTATOR -> "Devastator";
            case PYROCITOR -> "Pyrocitor";
            case TESLA_CLAW -> "Tesla Claw";
            case MINE_GLOVE -> "Mine Glove";
            case GLOVE_OF_DOOM -> "Glove of Doom";
            case DECOY_GLOVE -> "Decoy Glove";
            case DRONE_DEVICE -> "Drone Device";
            case VISIBOMB_GUN -> "Visibomb Gun";
            case RYNO_AMMO -> "R.Y.N.O.";
            case WALLOPER -> "Walloper";
            case TAUNTER -> "Taunter";
        };
    }

    public static List<Rac1ShopOffer> registered(boolean portable) {
        return Arrays.stream(values())
                .filter(offer -> offer.permitted(portable) && offer.isRegistered())
                .toList();
    }

    /** First-visit L01 stock. The Bomb Glove row only sells ammo for a carried glove. */
    public static List<Rac1ShopOffer> novalisLandingStock() {
        return List.of(BOMB_AMMO, PYROCITOR);
    }

    public boolean isRegistered() {
        return stock.weapon().isPresent() && (weaponOnly() || stock.ammo().isPresent());
    }

    public boolean previewAvailability() {
        return this != BLASTER && this != BOMB_AMMO && this != BOMB_STARTER;
    }
    /** BOMB_AMMO is the stable Bomb stock wire ID; kiosk kind is derived by the server.
     * The legacy free-claim ordinal is reserved and never purchasable. */
    public boolean permitted(boolean portable) { return this != BOMB_STARTER && !(portable && weaponOnly()); }
}
