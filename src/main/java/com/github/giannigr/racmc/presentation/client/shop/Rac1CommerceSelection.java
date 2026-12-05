package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases;
import java.util.List;

/** Selected stock for the placed Gadgetron catalog. No transaction authority. */
public final class Rac1CommerceSelection {
    private List<Rac1ShopOffer> rows=List.of();
    private Rac1ShopOffer selected;
    private boolean purchased;
    Rac1CommerceSelection(List<Rac1ShopOffer> rows) {
        replaceRows(rows);
    }
    public boolean replaceRows(List<Rac1ShopOffer> next) {
        if (rows.equals(next)) return false;
        rows=List.copyOf(next);
        if (selected==null || !rows.contains(selected)) {
            selected=rows.isEmpty() ? null:rows.getFirst();
            purchased=false;
        }
        return true;
    }
    public Rac1ShopOffer offer() { return selected; }
    public boolean blaster() { return selected==Rac1ShopOffer.BLASTER; }
    void requested() { purchased=false; }
    boolean purchased() { return purchased; }
    public List<Rac1ShopOffer> rows() { return rows; }
    /** Original short-list browsing has endpoints, not wraparound or a purchase side effect. */
    public boolean move(int direction) {
        if (direction!=1 && direction!=-1) throw new IllegalArgumentException("Browse direction");
        if (rows.isEmpty()) return false;
        int index=rows.indexOf(selected),next=Math.clamp(index+direction,0,rows.size()-1);
        return select(rows.get(next));
    }
    boolean select(Rac1ShopOffer offer) {
        if (offer==selected || !rows.contains(offer)) return false;
        selected=offer; purchased=false; return true;
    }
    void purchased(Rac1ShopPurchases.Quote quote) {
        if (quote.offer()==selected) purchased=true;
    }
}
