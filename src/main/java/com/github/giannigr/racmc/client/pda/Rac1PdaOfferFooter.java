package com.github.giannigr.racmc.client.pda;

import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.shop.Rac1ShopPurchases.Quote;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Supplement to the original monitors; a clipped quote cannot authorize Yes. */
final class Rac1PdaOfferFooter {
    private Rac1PdaOfferFooter() {}

    static List<FormattedCharSequence> lines(Font font, int width, Rac1PdaScreenCommerce commerce) {
        return lines(font, width, commerce, commerce.row().selected());
    }

    static List<FormattedCharSequence> lines(Font font, int width, Rac1PdaScreenCommerce commerce, Rac1ShopOffer offer) {
        return text(commerce, offer).stream().flatMap(line -> wrap(font, width, line).stream()).toList();
    }

    static List<String> text(Rac1PdaScreenCommerce commerce, Rac1ShopOffer selected) {
        var row = commerce.row();
        if (selected == null) return List.of("No owned weapons with PDA ammo", "Esc: close");

        var stock = selected.stock();
        String name = selected.label();
        var lines = new ArrayList<String>();
        lines.add(name + " ammo: " + stock.unitPrice(true) + " bolts/round; cap " + stock.cap());
        var flow = commerce.flow();
        Quote quote = flow.quote();
        if (quote != null && quote.offer() == selected) {
            lines.add("Current: " + quote.currentAmmo() + "; deliver: " + quote.deliveredAmmo() + " rounds");
            lines.add("TOTAL: " + quote.price() + " bolts; quantity: " + quote.quantity());
            lines.add("Arrows: quantity in quote | Enter: explicit Yes | Backspace: No | Esc: close");
        } else if (flow.mode() == Rac1PdaClientFlow.Mode.BROWSE) {
            var receipt = flow.lastPurchase();
            if (receipt != null && receipt.offer() == selected)
                lines.add("Server receipt: " + receipt.deliveredAmmo() + " rounds; paid " + receipt.price() + " bolts");
            lines.add((row.offers().size() > 1 ? "Left/Right: previous/next | " : "")
                    + "Enter: request quote | Esc: close");
        } else if (flow.mode() == Rac1PdaClientFlow.Mode.FAILURE) {
            lines.add("Backspace: browse | Esc: close");
        } else {
            lines.add("Awaiting result | Esc: close");
        }
        return lines;
    }

    static int height(Font font, int width, Rac1PdaScreenCommerce commerce, List<FormattedCharSequence> lines) {
        int count = lines.size();
        // Reserve every owned browse label (including a receipt), independent of the visible window and focus.
        if (commerce.flow().mode() == Rac1PdaClientFlow.Mode.BROWSE) {
            for (var offer : commerce.row().offers()) {
                if (offer == commerce.row().selected()) continue;
                count = Math.max(count, lines(font, width, commerce, offer).size());
            }
        }
        return count * font.lineHeight + 8;
    }

    private static List<FormattedCharSequence> wrap(Font font, int width, String line) {
        return font.split(Component.literal(line), Math.max(1, width - 12));
    }

    static boolean draw(GuiGraphics graphics, Font font, List<FormattedCharSequence> lines, int top, int available) {
        int height = lines.size() * font.lineHeight + 8;
        if (top < 0 || available < height || top + height > graphics.guiHeight() || graphics.guiWidth() < 80) {
            if (available >= font.lineHeight + 4)
                graphics.drawString(font, "MC: resize to review quote; Yes disabled", 4, top + 2, 0xffffff);
            return false;
        }
        int y = top + 4;
        for (var line : lines) {
            graphics.drawString(font, line, 6, y, 0xffffff);
            y += font.lineHeight;
        }
        return true;
    }
}
