package com.github.giannigr.racmc.client.pda;

import com.github.giannigr.racmc.shop.*;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.world.entity.player.Inventory;

/** Screen's production catalog/quantity/receipt adapter; no world, balance prediction or local delivery. */
public final class Rac1PdaScreenCommerce {
    private final Rac1PdaClientFlow flow;
    private final Predicate<Rac1ShopOffer> available;
    private Rac1PdaAmmoRow row = Rac1PdaAmmoRow.EMPTY;
    private int quantity=1;
    public Rac1PdaScreenCommerce(UUID token, Inventory inventory) {
        this(token, offer -> offer.stock().ammo().isPresent() && offer.stock().owns(inventory));
    }
    Rac1PdaScreenCommerce(UUID token, Predicate<Rac1ShopOffer> available) {
        flow=new Rac1PdaClientFlow(token);
        this.available=available;
        refresh();
    }
    public Rac1PdaClientFlow flow() { return flow; }
    public Rac1PdaAmmoRow row() { return row; }
    public int quantity() { return quantity; }
    /** A pending or displayed quote keeps the row bound to the exact reviewed offer. */
    public boolean refresh() {
        return flow.mode()==Rac1PdaClientFlow.Mode.BROWSE && replaceRow(row.refresh(available));
    }
    public boolean move(int direction) {
        return flow.mode()==Rac1PdaClientFlow.Mode.BROWSE && replaceRow(row.move(direction));
    }
    private boolean replaceRow(Rac1PdaAmmoRow next) {
        if (next==row) return false;
        row=next;
        quantity=1;
        return true;
    }
    public Rac1PdaNetwork.Command request() {
        var selected=row.selected();
        if (!flow.editable() || selected==null || !available.test(selected)) return null;
        quantity=1;
        return flow.request(quantity,selected);
    }
    public Rac1PdaNetwork.Command adjust(int delta,long balance) {
        if (flow.mode()!=Rac1PdaClientFlow.Mode.CONFIRM) return null;
        var quote=flow.quote();
        var stock=quote.offer().stock();
        int max=(int)Math.max(1,Math.min(stock.cap()-quote.currentAmmo(),
                Math.max(0,balance)/stock.unitPrice(true)));
        int next=Math.clamp(quantity+delta,1,max);
        if (next==quantity) return null;
        flow.cancelQuote(); quantity=next;
        return flow.request(quantity,quote.offer());
    }
    public boolean receive(Rac1PdaNetwork.Reply reply) {
        if (!flow.receive(reply)) return false;
        if (flow.quote()!=null) quantity=flow.quote().quantity();
        refresh();
        return true;
    }
    public Rac1PdaNetwork.Command confirm() { return flow.confirm(); }
}
