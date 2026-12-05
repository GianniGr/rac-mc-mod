package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.gameplay.shop.*;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** Actual kiosk screen's offer/quantity adapter. Quote facts alone authorize a review. */
public final class Rac1ShopScreenCommerce {
    private final Rac1ShopClientFlow flow;
    private final Rac1CommerceSelection catalog;
    private final List<Rac1ShopOffer> stock;
    private final boolean landing;
    private final Rac1ShopQuantity quantity=new Rac1ShopQuantity();
    // Bridge the receipt/inventory packet ordering visually; ownership always returns to inventory.
    private static final int INVENTORY_SYNC_TICKS=40;
    private final EnumMap<Rac1ShopOffer,Long> awaitingInventory=new EnumMap<>(Rac1ShopOffer.class);
    public Rac1ShopScreenCommerce(UUID token) {
        this(token,offer -> offer==Rac1ShopOffer.BLASTER || offer.isRegistered());
    }
    public Rac1ShopScreenCommerce(UUID token,boolean bombRegistered) {
        this(token,offer -> offer==Rac1ShopOffer.BLASTER || bombRegistered && offer==Rac1ShopOffer.BOMB_AMMO);
    }
    Rac1ShopScreenCommerce(UUID token,Predicate<Rac1ShopOffer> available) {
        this(token,Arrays.stream(Rac1ShopOffer.values()).filter(offer -> offer.permitted(false)).filter(available).toList());
    }
    Rac1ShopScreenCommerce(UUID token,List<Rac1ShopOffer> stock) {
        this(token,stock,false);
    }
    Rac1ShopScreenCommerce(UUID token,List<Rac1ShopOffer> stock,boolean landing) {
        flow=new Rac1ShopClientFlow(token);
        this.stock=List.copyOf(stock);
        this.landing=landing;
        catalog=new Rac1CommerceSelection(visibleStock(offer -> false));
    }
    List<Rac1ShopOffer> stock() { return stock; }
    private List<Rac1ShopOffer> visibleStock(Predicate<Rac1ShopOffer> owns) {
        return stock.stream().filter(offer -> !(offer.ammoOnly() || landing && offer==Rac1ShopOffer.BOMB_AMMO)
                || owns.test(offer)).toList();
    }
    boolean refresh(Predicate<Rac1ShopOffer> owns) {
        var old=catalog.offer();
        if (!catalog.replaceRows(visibleStock(owns))) return false;
        if (old!=catalog.offer()) {
            if (flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM) flow.cancel();
            // Leave in-flight requests bound to their own sequence and offer.
            quantity.clear();
        }
        return true;
    }
    public Rac1ShopClientFlow flow() { return flow; }
    public Rac1CommerceSelection catalog() { return catalog; }
    public Rac1ShopQuantity quantity() { return quantity; }
    public boolean move(int direction) {
        if (flow.mode()!=Rac1ShopClientFlow.Mode.BROWSE || !catalog.move(direction)) return false;
        quantity.clear(); return true;
    }
    boolean select(Rac1ShopOffer stock) {
        if (stock==null || flow.mode()!=Rac1ShopClientFlow.Mode.BROWSE || !catalog.select(stock)) return false;
        quantity.clear(); return true;
    }
    public Rac1ShopNetwork.Command request() {
        if (flow.mode()!=Rac1ShopClientFlow.Mode.BROWSE || catalog.offer()==null) return null;
        catalog.requested(); return flow.beginBuy(catalog.offer());
    }
    public boolean receive(Rac1ShopNetwork.Reply packet,long balance) {
        return receive(packet,balance,0,() -> {});
    }
    boolean receive(Rac1ShopNetwork.Reply packet,long balance,long tick,Runnable purchaseCue) {
        var previous=flow.mode();
        if (!flow.receive(packet)) return false;
        if (flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM) {
            var quote=flow.quote();
            if (quote.offer()!=catalog.offer()) {
                flow.cancel();
                quantity.clear();
                return true;
            }
            quantity.accept(quote,balance);
            if (quote.kind()==Rac1ShopDelivery.Kind.WEAPON) awaitingInventory.remove(quote.offer());
        } else quantity.clear();
        if (Rac1ShopPresenter.purchased(previous,flow.mode(),flow.outcome())) {
            var receipt=packet.result().quote();
            catalog.purchased(receipt);
            if (receipt.kind()==Rac1ShopDelivery.Kind.WEAPON)
                awaitingInventory.put(receipt.offer(),tick+INVENTORY_SYNC_TICKS);
            if (!packet.result().replay()) purchaseCue.run();
        }
        return true;
    }
    Rac1ShopCatalogFrame frame(Predicate<Rac1ShopOffer> owns,long tick) {
        var stock=catalog.rows();
        var quote=flow.quote();
        var rows=stock.stream().map(key -> {
            boolean owned=owns.test(key);
            if (owned || tick>=awaitingInventory.getOrDefault(key,Long.MAX_VALUE)) awaitingInventory.remove(key);
            boolean ammo=key.ammoOnly() || !key.weaponOnly()
                    && (owned || awaitingInventory.containsKey(key) || key==catalog.offer() && quantity.active());
            if (quote!=null && quote.offer()==key) ammo=quote.kind()==Rac1ShopDelivery.Kind.AMMO;
            return new Rac1ShopCatalogFrame.Row(key,ammo);
        }).toList();
        return new Rac1ShopCatalogFrame(rows,stock.indexOf(catalog.offer()));
    }
    public Rac1ShopNetwork.Command requote(long tick) {
        if (flow.mode()!=Rac1ShopClientFlow.Mode.CONFIRM) return null;
        int requested=quantity.request(tick);
        return requested==0 ? null:flow.request(requested,catalog.offer());
    }
    public boolean adjust(int delta) {
        return (flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM || flow.mode()==Rac1ShopClientFlow.Mode.WAIT_QUOTE)
                && quantity.adjust(delta);
    }
}
