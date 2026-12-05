package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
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

    /** Look up the cell in this drawn slice, using the monitor RTT's nearest-texel copy. */
    public Rac1ShopOffer stockAt(Rac1ShopLayout.Rectangle strip,double sourceX,double sourceY) {
        if (!strip.contains(sourceX,sourceY)) return null;
        double x=Math.floor(sourceX-strip.x())+.5,y=Math.floor(sourceY-strip.y())+.5;
        double scale=cellScale(strip);
        if (y<2*scale || y>=58*scale) return null;
        for (int i=0;i<rows.size();i++) {
            if (x>=frameX(i)*scale && x<frameX(i+1)*scale) return rows.get(i).stock();
        }
        return null;
    }

    static int frameColor(long tick) {
        int intensity=64+Math.max(0,((int)tick&15)*4-32);
        // Retail packs the pulse via 0x10202 in GS AABBGGRR; 0x80 is opaque.
        return 0xff000000 | (intensity*2)<<16 | (intensity*2)<<8 | intensity;
    }
}
