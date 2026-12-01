package com.github.giannigr.racmc.client.shop;

import com.github.giannigr.racmc.shop.*;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** Actual kiosk screen's offer/quantity adapter. Quote facts alone authorize a review. */
public final class Rac1ShopScreenCommerce {
    private final Rac1ShopClientFlow flow;
    private final Rac1CommerceSelection catalog;
    private final Rac1ShopQuantity quantity=new Rac1ShopQuantity();
    // Bridge the receipt/inventory packet ordering visually; ownership always returns to inventory.
    private static final int INVENTORY_SYNC_TICKS=40;
    private final EnumMap<Rac1ShopOffer,Long> awaitingInventory=new EnumMap<>(Rac1ShopOffer.class);
    public Rac1ShopScreenCommerce(UUID token) {
        this(token,offer -> offer==Rac1ShopOffer.BLASTER
                || offer.stock().weapon().isPresent() && offer.stock().ammo().isPresent());
    }
    public Rac1ShopScreenCommerce(UUID token,boolean bombRegistered) {
        this(token,offer -> offer==Rac1ShopOffer.BLASTER || bombRegistered && offer==Rac1ShopOffer.BOMB_AMMO);
    }
    Rac1ShopScreenCommerce(UUID token,Predicate<Rac1ShopOffer> available) {
        flow=new Rac1ShopClientFlow(token);
        catalog=new Rac1CommerceSelection(false,available);
    }
    Rac1ShopScreenCommerce(UUID token,List<Rac1ShopOffer> stock) {
        flow=new Rac1ShopClientFlow(token);
        catalog=new Rac1CommerceSelection(false,stock);
    }
    public Rac1ShopClientFlow flow() { return flow; }
    public Rac1CommerceSelection catalog() { return catalog; }
    public Rac1ShopQuantity quantity() { return quantity; }
    public boolean move(int direction) {
        if (flow.mode()!=Rac1ShopClientFlow.Mode.BROWSE || !catalog.move(direction)) return false;
        quantity.clear(); return true;
    }
    public Rac1ShopNetwork.Command request() {
        if (flow.mode()!=Rac1ShopClientFlow.Mode.BROWSE) return null;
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
            boolean ammo=owned || awaitingInventory.containsKey(key);
            if (quote!=null && quote.offer()==key) ammo=quote.kind()==Rac1ShopDelivery.Kind.AMMO;
            else if (key==catalog.offer() && quantity.active()) ammo=true;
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
