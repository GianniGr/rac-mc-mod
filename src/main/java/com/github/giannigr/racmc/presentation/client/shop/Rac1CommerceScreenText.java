package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.gameplay.shop.Rac1ShopDelivery;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Quote;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Status;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Purchase terms absent from the original art, and messages for blocked actions. */
public final class Rac1CommerceScreenText {
    public static final String RESIZE = "Enlarge the window to review the offer. Esc closes.";

    private Rac1CommerceScreenText() {}

    public static String terms(Rac1ShopOffer offer,boolean ammo,Quote quote) {
        if (quote!=null && quote.offer()!=offer) quote=null;
        var stock=offer.stock();
        if (ammo) {
            return (quote==null ? "" : "Currently carried: "+quote.currentAmmo()+" rounds. ")
                    +"Ammo cap: "+stock.cap()+" rounds.";
        }
        if (offer.weaponOnly()) return "";
        if (quote==null) return "Restocks ammo up to "+stock.weaponFill()+" rounds.";
        if (quote.kind()!=Rac1ShopDelivery.Kind.WEAPON) return "";
        if (quote.deliveredAmmo()==0) return "No ammo added. Your current rounds are kept.";
        return "Adds "+quote.deliveredAmmo()+" rounds (restocks up to "+stock.weaponFill()+").";
    }

    public static String purchased(String terms) {
        return terms.isEmpty() ? "Purchase complete." : "Purchase complete. "+terms;
    }

    public static String failure(Status outcome) {
        String reason=outcome==null ? "No quote received." : switch (outcome) {
            case INSUFFICIENT -> "Not enough bolts.";
            case STOCK_CAP -> "Ammo is at its carrying limit.";
            case FULL -> "Not enough inventory space.";
            case STALE_OFFER -> "Inventory changed or the required weapon is missing.";
            case STALE_QUOTE -> "The quote expired.";
            case STALE_BALANCE -> "Your bolt balance changed.";
            case EXHAUSTED -> "Close and reopen to request another quote.";
            default -> "The offer is unavailable.";
        };
        return reason+" Backspace: browse. Esc: close.";
    }

    public record Layout(List<FormattedCharSequence> lines,int sceneBottom,boolean fits) {
        public void draw(GuiGraphics graphics,Font font) {
            if (!fits) {
                graphics.drawString(font,"Enlarge the window",4,Math.max(0,graphics.guiHeight()-font.lineHeight-2),0xffffff);
                return;
            }
            int y=sceneBottom+2;
            for (var line:lines) {
                graphics.drawString(font,line,4,y,0xffffff);
                y+=font.lineHeight;
            }
        }
    }

    /** Reserve only the lines that are actually shown, without covering the original art. */
    public static Layout layout(Font font,int width,int height,String message) {
        if (message.isEmpty()) return new Layout(List.of(),height,true);
        var lines=font.split(Component.literal(message),Math.max(1,width-8));
        int bottom=height-lines.size()*font.lineHeight-4;
        return bottom<height/2 ? new Layout(List.of(),height,false) : new Layout(lines,bottom,true);
    }
}
