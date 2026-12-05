package com.github.giannigr.racmc.gameplay.shop;

import java.util.*;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;

/** Complete, staged vanilla inventory delivery; no live mutation until the server commit. */
public final class Rac1ShopDelivery {
    public enum Kind { WEAPON, AMMO }
    public enum Failure { INVALID_QUANTITY, STALE_OFFER, STOCK_CAP, FULL }
    public record Staged(Rac1ShopDelivery delivery,Failure failure) {}
    private final List<ItemStack> before,after;
    private final Kind kind;
    private final int arrows,quantity,grantedArrows;
    private final long price;
    private Rac1ShopDelivery(List<ItemStack> before,List<ItemStack> after,Kind kind,int arrows,int quantity,int grant,long price) {
        this.before=before; this.after=after; this.kind=kind; this.arrows=arrows;
        this.quantity=quantity; this.grantedArrows=grant; this.price=price;
    }
    public Kind kind() { return kind; }
    public int arrows() { return arrows; }
    public int quantity() { return quantity; }
    public int grantedArrows() { return grantedArrows; }
    public long price() { return price; }
    public static Kind offer(Inventory inventory,Item weapon) {
        return Rac1AmmoPolicy.owns(inventory,weapon) ? Kind.AMMO : Kind.WEAPON;
    }
    private static Kind offer(Inventory inventory,Item weapon,Rac1ShopOffer offer,boolean portable) {
        if (!offer.permitted(portable)) return null;
        boolean owned=Rac1AmmoPolicy.owns(inventory,weapon);
        if (offer.weaponOnly()) return owned ? null:Kind.WEAPON;
        if (owned) return Kind.AMMO;
        return portable || offer.ammoOnly() ? null:Kind.WEAPON;
    }
    /** Legacy wire/accessor name only; authoritative dedicated ammo, main inventory plus offhand. */
    public static int arrows(Inventory inventory) {
        return Rac1AmmoPolicy.count(inventory,RacMcItems.BLASTER_AMMO.get());
    }
    public static Staged stage(Inventory inventory,Item weapon,Kind expected,int quantity) {
        return stageWithAmmo(inventory,weapon,expected,quantity,RacMcItems.BLASTER_AMMO.get(),arrows(inventory));
    }
    /** Package-local deterministic inventory fixture seam; production always uses the P34 player count. */
    static Staged stageWithAmmo(Inventory inventory,Item weapon,Kind expected,int quantity,Item ammo,int count) {
        return stageBlaster(inventory,weapon,expected,quantity,ammo,count,false);
    }
    /** Portable catalog is ammo-only; cannot turn an absent weapon into a weapon sale. */
    public static Staged stagePdaAmmo(Inventory inventory,Item weapon,int quantity) {
        var ammo=RacMcItems.BLASTER_AMMO.get();
        return stagePdaWithAmmo(inventory,weapon,quantity,ammo,Rac1AmmoPolicy.count(inventory,ammo));
    }
    static Staged stagePdaWithAmmo(Inventory inventory,Item weapon,int quantity,Item ammo,int count) {
        return stageBlaster(inventory,weapon,Kind.AMMO,quantity,ammo,count,true);
    }
    private static Staged stageBlaster(Inventory inventory,Item weapon,Kind expected,int quantity,Item ammo,int count,
                                      boolean portable) {
        return stageStock(inventory,weapon,ammo,Rac1ShopOffer.BLASTER,expected,quantity,count,portable);
    }
    static Staged stageSelected(Inventory inventory,Rac1ShopOffer offer,int quantity,boolean portable) {
        var weapon=offer.stock().weapon().orElse(null);
        var ammo=offer.stock().ammo().orElse(null);
        if (weapon==null || ammo==null && !offer.weaponOnly()) return new Staged(null,Failure.STALE_OFFER);
        Kind kind=offer(inventory,weapon,offer,portable);
        if (kind==null) return new Staged(null,Failure.STALE_OFFER);
        return stageStock(inventory,weapon,ammo,offer,kind,quantity,
                ammo==null ? 0:Rac1AmmoPolicy.count(inventory,ammo),portable);
    }
    /** Item parameters also admit synthetic vanilla fixtures without registering placeholder mod items. */
    static Staged stageStock(Inventory inventory,Item weapon,Item ammo,Rac1ShopOffer offer,Kind expected,int quantity,
                             int count,boolean portable) {
        var stock=offer.stock();
        if (quantity<1 || quantity>offer.maxRequestQuantity() || expected==Kind.WEAPON && quantity!=1)
            return new Staged(null,Failure.INVALID_QUANTITY);
        if (offer(inventory,weapon,offer,portable)!=expected)
            return new Staged(null,Failure.STALE_OFFER);
        if (expected==Kind.AMMO && quantity>Math.max(0,stock.cap()-count)) return new Staged(null,Failure.STOCK_CAP);
        int grant=expected==Kind.WEAPON ? Math.max(0,stock.weaponFill()-count):quantity;
        long price=expected==Kind.WEAPON ? stock.weaponPrice():Math.multiplyExact((long)quantity,stock.unitPrice(portable));
        return stageDelivery(inventory,weapon,ammo,expected,count,quantity,grant,price);
    }

    static Staged stageShiftySale(Inventory inventory) {
        var launcher = RacMcItems.RYNO.get();
        var ammo = RacMcItems.RYNO_AMMO.get();
        if (Rac1AmmoPolicy.owns(inventory, launcher)) return new Staged(null, Failure.STALE_OFFER);
        int count = Rac1AmmoPolicy.count(inventory, ammo);
        if (count > Rac1AmmoPolicy.RYNO.cap() - Rac1ShiftySale.ROUNDS) return new Staged(null, Failure.STOCK_CAP);
        return stageDelivery(inventory, launcher, ammo, Kind.WEAPON, count, 1, Rac1ShiftySale.ROUNDS, Rac1ShiftySale.PRICE);
    }

    static Staged stageHelgaSale(Inventory inventory, ItemStack cursor) {
        var gadget = RacMcItems.SWINGSHOT.get();
        if (cursor.is(gadget) || Rac1AmmoPolicy.owns(inventory, gadget)) {
            return new Staged(null, Failure.STALE_OFFER);
        }
        return stageDelivery(inventory, gadget, null, Kind.WEAPON, 0, Rac1HelgaSale.QUANTITY, 0, Rac1HelgaSale.PRICE);
    }

    private static Staged stageDelivery(Inventory inventory,Item weapon,Item ammo,Kind expected,
                                        int count,int quantity,int grant,long price) {
        var before=snapshot(inventory); var after=copy(before);
        // Stage weapon FIRST. A spare slot that fits only the weapon is not complete capacity.
        if (expected==Kind.WEAPON && !insert(after,new ItemStack(weapon),1,inventory))
            return new Staged(null,Failure.FULL);
        if (grant>0 && !insert(after,new ItemStack(ammo),grant,inventory))
            return new Staged(null,Failure.FULL);
        return new Staged(new Rac1ShopDelivery(before,after,expected,count,quantity,grant,price),null);
    }
    private static boolean insert(List<ItemStack> slots,ItemStack delivery,int remaining,Inventory inventory) {
        // Merge compatible main/offhand stacks, but never auto-equip into armor or an empty offhand.
        int[] order=new int[37]; for (int i=0;i<36;i++) order[i]=i; order[36]=40;
        for (int slot:order) {
            var stack=slots.get(slot);
            if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(stack,delivery)) continue;
            int room=Math.max(0,Math.min(stack.getMaxStackSize(),inventory.getMaxStackSize(stack))-stack.getCount());
            int n=Math.min(remaining,room); if (n>0) { stack.grow(n); remaining-=n; }
            if (remaining==0) return true;
        }
        for (int slot=0;slot<36;slot++) if (slots.get(slot).isEmpty()) {
            int n=Math.min(remaining,Math.min(delivery.getMaxStackSize(),inventory.getMaxStackSize(delivery)));
            if (n<=0) continue;
            slots.set(slot,delivery.copyWithCount(n)); remaining-=n;
            if (remaining==0) return true;
        }
        return false;
    }
    public boolean unchanged(Inventory inventory) {
        if (inventory.getContainerSize()!=before.size()) return false;
        for (int i=0;i<before.size();i++) if (!ItemStack.matches(before.get(i),inventory.getItem(i))) return false;
        return true;
    }
    /** Preallocate all replacement stacks before any live mutation or debit. */
    List<ItemStack> replacements() { return copy(after); }
    List<ItemStack> originals() { return copy(before); }
    static void install(Inventory inventory,List<ItemStack> slots) {
        // Vanilla Inventory.setItem only assigns a compartment slot; no insert/drop/event callbacks.
        for (int i=0;i<slots.size();i++)
            if (!ItemStack.matches(inventory.getItem(i),slots.get(i))) inventory.setItem(i,slots.get(i));
    }
    private static List<ItemStack> snapshot(Inventory inventory) {
        if (inventory.items.size()!=36 || inventory.offhand.size()!=1 || inventory.getContainerSize()!=41)
            throw new IllegalArgumentException("Unsupported player inventory layout");
        var out=new ArrayList<ItemStack>(41);
        for (int i=0;i<41;i++) out.add(inventory.getItem(i).copy());
        return out;
    }
    private static List<ItemStack> copy(List<ItemStack> source) {
        var out=new ArrayList<ItemStack>(source.size()); for (var item:source) out.add(item.copy()); return out;
    }
}
