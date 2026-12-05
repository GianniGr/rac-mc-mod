package com.github.giannigr.racmc.presentation.client.pda;

import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Screen-owned monitor layers, keyed by an exact selection within the current owned roster. */
final class Rac1PdaBrowseScenes<T> {
    record Frame<T>(Rac1PdaAmmoRow row,T layers) {}

    private List<Rac1ShopOffer> offers;
    private final HashMap<Integer,Frame<T>> frames=new HashMap<>();
    private Frame<T> shown;

    /** One selection per tick. The requested offer takes precedence over speculative neighbors. */
    void prepareNext(Rac1PdaAmmoRow row, Function<Rac1PdaAmmoRow,T> prepare, Consumer<T> release) {
        if (!row.offers().equals(offers)) {
            clear(release);
            offers=row.offers();
        }
        int next=-1;
        int distance=Integer.MAX_VALUE;
        for (int i=0;i<offers.size();i++) {
            int fromSelected=Math.abs(row.selection()-i);
            if (!frames.containsKey(i) && fromSelected<distance) {
                next=i;
                distance=fromSelected;
            }
        }
        if (next>=0) {
            var candidate=new Rac1PdaAmmoRow(offers,next);
            frames.put(next,new Frame<>(candidate,prepare.apply(candidate)));
        }
    }

    Frame<T> visible(Rac1PdaAmmoRow row) {
        if (!row.offers().equals(offers)) return null;
        var exact=frames.get(row.selection());
        if (exact!=null) shown=exact;
        return shown;
    }

    void clear(Consumer<T> release) {
        frames.values().forEach(frame -> release.accept(frame.layers()));
        frames.clear();
        offers=null;
        shown=null;
    }
}
