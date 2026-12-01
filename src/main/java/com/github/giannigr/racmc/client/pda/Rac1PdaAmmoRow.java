package com.github.giannigr.racmc.client.pda;

import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static com.github.giannigr.racmc.shop.Rac1ShopOffer.BLASTER;
import static com.github.giannigr.racmc.shop.Rac1ShopOffer.BOMB_AMMO;

/** Snapshot shared by the PDA's visible row, selected preview and purchase intent. */
public record Rac1PdaAmmoRow(List<Rac1ShopOffer> offers, int selection) {
    public static final Rac1PdaAmmoRow EMPTY = new Rac1PdaAmmoRow(List.of(), -1);
    public static final int MONITOR = 5;
    public record Cell(Rac1ShopOffer offer, int index, boolean selected) {
        public int iconX() { return frameX() + 4; }
        public int frameX() { return 8 + 56 * index; }
    }

    public Rac1PdaAmmoRow {
        offers = List.copyOf(offers);
        if (offers.stream().anyMatch(offer -> !offer.permitted(true))
                || offers.stream().distinct().count() != offers.size()
                || (offers.isEmpty() ? selection != -1 : selection < 0 || selection >= offers.size())) {
            throw new IllegalArgumentException("Invalid PDA ammo row");
        }
    }

    Rac1PdaAmmoRow refresh(Predicate<Rac1ShopOffer> available) {
        var owned = new ArrayList<Rac1ShopOffer>(2);
        if (available.test(BLASTER)) owned.add(BLASTER);
        if (available.test(BOMB_AMMO)) owned.add(BOMB_AMMO);
        if (offers.equals(owned)) return this;
        if (owned.isEmpty()) return EMPTY;
        int kept = selected() == null ? -1 : owned.indexOf(selected());
        return new Rac1PdaAmmoRow(owned, Math.max(0, kept));
    }

    Rac1PdaAmmoRow move(int direction) {
        if (direction != -1 && direction != 1) throw new IllegalArgumentException("Browse direction");
        if (offers.isEmpty()) return this;
        int next = Math.clamp(selection + direction, 0, offers.size() - 1);
        return next == selection ? this : new Rac1PdaAmmoRow(offers, next);
    }

    public Rac1ShopOffer selected() {
        return selection < 0 ? null : offers.get(selection);
    }

    public Cell cell(int index) {
        return new Cell(offers.get(index), index, index == selection);
    }
}
