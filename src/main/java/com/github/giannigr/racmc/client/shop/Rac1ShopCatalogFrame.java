package com.github.giannigr.racmc.client.shop;

import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import java.util.List;

/** One placed or portable draw snapshot, keyed by stock rather than the mutable weapon/ammo kind. */
public record Rac1ShopCatalogFrame(List<Row> rows, int selection) {
    public record Row(Rac1ShopOffer stock, boolean ammo) {
        int iconFrame() { return ammo ? 2:0; }
        int price() { return ammo ? stock.stock().unitPrice(false):stock.stock().weaponPrice(); }
    }

    public Rac1ShopCatalogFrame {
        rows=List.copyOf(rows);
        if (rows.stream().anyMatch(row -> !row.stock().permitted(false))
                || rows.stream().map(Row::stock).distinct().count()!=rows.size()
                || (rows.isEmpty() ? selection!=-1 : selection<0 || selection>=rows.size()))
            throw new IllegalArgumentException("Invalid Gadgetron stock");
    }

    Row selected() { return selection<0 ? null:rows.get(selection); }
    int frameX() { return frameX(selection); }
    static int frameX(int slot) { return 8+56*slot; }

    double cellScale(Rac1ShopLayout.Rectangle strip) {
        if (rows.size()<=2) return 1; // Preserve #51's original one- and two-offer pixel positions.
        return Math.min(1,Math.min(strip.width()/frameX(rows.size()),strip.height()/58));
    }

    static int frameColor(long tick) {
        int intensity=64+Math.max(0,((int)tick&15)*4-32);
        // Retail packs the pulse via 0x10202 in GS AABBGGRR; 0x80 is opaque.
        return 0xff000000 | (intensity*2)<<16 | (intensity*2)<<8 | intensity;
    }
}
