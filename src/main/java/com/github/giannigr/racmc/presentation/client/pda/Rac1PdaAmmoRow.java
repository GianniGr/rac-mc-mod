package com.github.giannigr.racmc.presentation.client.pda;

import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopCatalogFrame;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/** Snapshot shared by the PDA's visible row, selected preview and purchase intent. */
public record Rac1PdaAmmoRow(List<Rac1ShopOffer> offers, int selection) {
    public static final Rac1PdaAmmoRow EMPTY = new Rac1PdaAmmoRow(List.of(), -1);
    public static final int MONITOR = 5;
    public static final int MAX_OFFERS = 11;
    private static final List<Rac1ShopOffer> ELIGIBLE = Arrays.stream(Rac1ShopOffer.values())
            .filter(offer -> offer.permitted(true)).toList();
    public record Cell(Rac1ShopOffer offer, int index, boolean selected) {
        public int iconX() { return frameX() + 4; }
        public int frameX() { return 8 + 56 * index; }
    }

    public Rac1PdaAmmoRow {
        offers = List.copyOf(offers);
        if (offers.size()>MAX_OFFERS || offers.stream().anyMatch(offer -> !offer.permitted(true))
                || offers.stream().distinct().count() != offers.size()
                || (offers.isEmpty() ? selection != -1 : selection < 0 || selection >= offers.size())) {
            throw new IllegalArgumentException("Invalid PDA ammo row");
        }
    }

    Rac1PdaAmmoRow refresh(Predicate<Rac1ShopOffer> available) {
        var owned = ELIGIBLE.stream().filter(available).toList();
        return replace(owned);
    }

    Rac1PdaAmmoRow without(Rac1ShopOffer offer) {
        return replace(offers.stream().filter(candidate -> candidate!=offer).toList());
    }

    private Rac1PdaAmmoRow replace(List<Rac1ShopOffer> owned) {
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

    Rac1PdaAmmoRow select(Rac1ShopOffer stock) {
        int next=offers.indexOf(stock);
        return next<0 || next==selection ? this : new Rac1PdaAmmoRow(offers,next);
    }

    public Rac1ShopOffer selected() {
        return selection < 0 ? null : offers.get(selection);
    }

    public Cell cell(int index) {
        return new Cell(offers.get(index), index, index == selection);
    }

    /** Keep authored cell size; scroll only the visible subset, leaving selection and scene pose in full-row space. */
    public Rac1ShopCatalogFrame viewport(double width) {
        int capacity = Math.max(1, (int) ((width - 8) / 56));
        int count = Math.min(offers.size(), capacity);
        int start = Math.clamp(selection - count / 2, 0, offers.size() - count);
        return new Rac1ShopCatalogFrame(offers.subList(start, start + count).stream()
                .map(offer -> new Rac1ShopCatalogFrame.Row(offer, true)).toList(), selection - start);
    }
}
