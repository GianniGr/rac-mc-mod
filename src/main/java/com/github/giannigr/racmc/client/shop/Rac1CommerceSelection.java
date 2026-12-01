package com.github.giannigr.racmc.client.shop;

import com.github.giannigr.racmc.shop.*;
import java.util.*;
import java.util.function.Predicate;

/** Supplemental MC catalog, not an invented original retail row. No transaction authority. */
public final class Rac1CommerceSelection {
    private final boolean portable;
    private List<Rac1ShopOffer> rows=List.of();
    private Rac1ShopOffer selected;
    private Rac1ShopPurchases.Quote receipt;
    public Rac1CommerceSelection(boolean portable,boolean bombRegistered) {
        this(portable,bombRegistered ? List.of(Rac1ShopOffer.BLASTER,Rac1ShopOffer.BOMB_AMMO):List.of(Rac1ShopOffer.BLASTER));
    }
    public Rac1CommerceSelection(boolean portable,List<Rac1ShopOffer> rows) {
        this.portable=portable;
        replaceRows(rows);
    }
    Rac1CommerceSelection(boolean portable,Predicate<Rac1ShopOffer> available) {
        this(portable,Arrays.stream(Rac1ShopOffer.values())
                .filter(offer -> offer.permitted(portable)).filter(available).toList());
    }
    public boolean replaceRows(List<Rac1ShopOffer> next) {
        if (rows.equals(next)) return false;
        rows=List.copyOf(next);
        if (selected==null || !rows.contains(selected)) {
            selected=rows.isEmpty() ? null:rows.getFirst();
            receipt=null;
        }
        return true;
    }
    public Rac1ShopOffer offer() { return selected; }
    public boolean blaster() { return selected==Rac1ShopOffer.BLASTER; }
    public void requested() { receipt=null; }
    public List<Rac1ShopOffer> rows() { return rows; }
    /** Caller must cancel any displayed quote first; never call while a request/receipt is pending. */
    public void cycle() {
        if (rows.isEmpty()) return;
        selected=rows.get((rows.indexOf(selected)+1)%rows.size()); receipt=null;
    }
    /** Original short-list browsing has endpoints, not wraparound or a purchase side effect. */
    public boolean move(int direction) {
        if (direction!=1 && direction!=-1) throw new IllegalArgumentException("Browse direction");
        if (rows.isEmpty()) return false;
        int index=rows.indexOf(selected),next=Math.clamp(index+direction,0,rows.size()-1);
        if (index==next) return false;
        selected=rows.get(next); receipt=null; return true;
    }
    public void purchased(Rac1ShopPurchases.Quote quote) {
        receipt=quote;
    }
    public String label() {
        if (selected==null) return "No owned weapons with Gadgetron ammunition";
        var stock=selected.stock();
        return portable || selected.ammoOnly()
                ? selected.label()+" ammo refill: "+stock.unitPrice(portable)+" bolts/round; cap "+stock.cap()
                :selected.label()+(selected.previewAvailability() ? " (Minecraft preview availability)":"");
    }
    public List<String> details(Rac1ShopPurchases.Quote quote) {
        if (selected==null) return List.of(label());
        var stock=selected.stock();
        if (quote==null || quote.offer()!=selected) return receipt==null ? List.of(label(),
                        selected.weaponOnly() ? "Weapon only: "+stock.weaponPrice()+" bolts"
                                : !portable && !blaster() && !selected.ammoOnly()
                                ? "Unowned: "+stock.weaponPrice()+" bolts, top up to "+stock.weaponFill()
                                +" | Owned: "+stock.unitPrice(false)+"/round, cap "+stock.cap()
                                : "Enter: request quote (no charge)")
                :List.of(label(),"Server receipt: "+(selected.weaponOnly() ? "1 weapon"
                                : (receipt.kind()==Rac1ShopDelivery.Kind.WEAPON ? "1 weapon + ":"")+receipt.deliveredAmmo()+" rounds"),
                        "Paid "+receipt.price()+" bolts",
                        "Enter: request a NEW quote (no automatic repeat)");
        if (!blaster() && quote.kind()==Rac1ShopDelivery.Kind.WEAPON)
            return List.of(selected==Rac1ShopOffer.BOMB_AMMO ? "MC paid weapon offer":label(),
                    selected.label()+" x1"+(selected.weaponOnly() ? ""
                            : " + "+quote.deliveredAmmo()+" rounds (top up to "+stock.weaponFill()+")"),
                    "TOTAL: "+quote.price()+" bolts",
                    "Enter / original Yes: confirm; Backspace / No: cancel");
        return List.of(label(),"Current: "+quote.currentAmmo()+"; deliver: "+quote.deliveredAmmo()+" rounds",
                "TOTAL: "+quote.price()+" bolts; quantity: "+quote.quantity(),
                "Enter / original Yes: confirm; Backspace / No: cancel");
    }
}
