package com.github.giannigr.racmc.shop;

import com.github.giannigr.racmc.item.weapon.Rac1AmmoPolicy;
import java.util.Arrays;
import java.util.List;

/** Server allowlist; the client selects a row, never a price, an item or a grant. */
public enum Rac1ShopOffer {
    BLASTER(0, Rac1AmmoPolicy.BLASTER),
    BOMB_AMMO(1, Rac1AmmoPolicy.BOMB_GLOVE),
    BOMB_STARTER(2, Rac1AmmoPolicy.BOMB_GLOVE),
    DEVASTATOR(3, Rac1AmmoPolicy.DEVASTATOR),
    PYROCITOR(4, Rac1AmmoPolicy.PYROCITOR),
    TESLA_CLAW(5, Rac1AmmoPolicy.TESLA_CLAW);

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
    /** Preserve legacy command admission for smaller catalogs; inventory quotes still enforce their own cap. */
    public int maxRequestQuantity() {
        return Math.clamp(stock.cap(),Rac1AmmoPolicy.BLASTER.cap(),Rac1AmmoPolicy.MAX_ORDER);
    }
    public String label() {
        return switch (this) {
            case BLASTER -> "Blaster";
            case BOMB_AMMO, BOMB_STARTER -> "Bomb Glove";
            case DEVASTATOR -> "Devastator";
            case PYROCITOR -> "Pyrocitor";
            case TESLA_CLAW -> "Tesla Claw";
        };
    }

    public static List<Rac1ShopOffer> registered(boolean portable) {
        return Arrays.stream(values())
                .filter(offer -> offer.permitted(portable) && offer.stock.weapon().isPresent() && offer.stock.ammo().isPresent())
                .toList();
    }

    public boolean previewAvailability() { return this == DEVASTATOR || this == PYROCITOR || this == TESLA_CLAW; }
    /** BOMB_AMMO is the stable Bomb stock wire ID; kiosk kind is derived by the server.
     * The legacy free-claim ordinal is reserved and never purchasable. */
    public boolean permitted(boolean portable) { return this != BOMB_STARTER; }
}
