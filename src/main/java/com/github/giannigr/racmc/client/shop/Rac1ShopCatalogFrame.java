package com.github.giannigr.racmc.client.shop;

import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import java.util.List;

/** One kiosk draw snapshot, keyed by stock rather than by the mutable weapon/ammo kind. */
record Rac1ShopCatalogFrame(List<Row> rows, int selection) {
    record Row(Rac1ShopOffer stock, boolean ammo) {
        int iconFrame() { return ammo ? 2:0; }
        int price() { return ammo ? stock.stock().unitPrice(false):stock.stock().weaponPrice(); }
    }

    Rac1ShopCatalogFrame {
        rows=List.copyOf(rows);
        if (rows.size()>2) throw new IllegalArgumentException("Unsupported kiosk stock count");
        java.util.Objects.checkIndex(selection,rows.size());
    }

    Row selected() { return rows.get(selection); }
    int frameX() { return 8+56*selection; }

    static int frameColor(long tick) {
        int intensity=64+Math.max(0,((int)tick&15)*4-32);
        // Retail packs the pulse via 0x10202 in GS AABBGGRR; 0x80 is opaque.
        return 0xff000000 | (intensity*2)<<16 | (intensity*2)<<8 | intensity;
    }
}
