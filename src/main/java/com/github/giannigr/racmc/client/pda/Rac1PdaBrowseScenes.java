package com.github.giannigr.racmc.client.pda;

import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Screen-owned original browse frames for the current ordered ammo row, including its empty state. */
final class Rac1PdaBrowseScenes<T> {
    private List<Rac1ShopOffer> offers;
    private final List<T> frames = new ArrayList<>();

    T frame(Rac1PdaAmmoRow row, Function<Rac1PdaAmmoRow, T> prepare, Consumer<T> release) {
        if (!row.offers().equals(offers)) {
            clear(release);
            try {
                if (row.offers().isEmpty()) {
                    frames.add(prepare.apply(row));
                } else {
                    for (int i = 0; i < row.offers().size(); i++) {
                        frames.add(prepare.apply(new Rac1PdaAmmoRow(row.offers(), i)));
                    }
                }
                offers = row.offers();
            } catch (RuntimeException | Error failure) {
                clear(release);
                throw failure;
            }
        }
        return frames.get(Math.max(0, row.selection()));
    }

    void clear(Consumer<T> release) {
        frames.forEach(release);
        frames.clear();
        offers = null;
    }
}
