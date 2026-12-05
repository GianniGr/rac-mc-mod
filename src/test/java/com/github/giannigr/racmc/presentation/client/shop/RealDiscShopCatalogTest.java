package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer.*;
import static org.junit.jupiter.api.Assertions.*;

/** Source admission and the placed kiosk projection, without opening a graphics context. */
@EnabledIfSystemProperty(named="racmc.isoImage",matches=".+")
class RealDiscShopCatalogTest {
    @Test void admittedSourceSuppliesThreeDistinctPanelsAndBothIconKindsInOneStrip() throws Exception {
        var path=Path.of(System.getProperty("racmc.isoImage"));
        var validator=new Rac1DiscValidator();
        String key;
        try (var result=validator.inspect(path)) {
            assertTrue(result.isSupported());
            var revision=result.image().revision();
            var profile=validator.catalog().profiles().stream().filter(p -> p.revision()==revision).findFirst().orElseThrow();
            key=Rac1DiscIdentity.key(revision,profile);
        }
        var source=Rac1ShopPreviewSource.load(path,key);
        var offers=List.of(BLASTER,BOMB_AMMO,DEVASTATOR);
        var rows=offers.stream().map(offer -> new Rac1ShopCatalogFrame.Row(offer,false)).toList();
        for (int selection=0;selection<rows.size();selection++) {
            var stock=rows.get(selection).stock();
            var panel=Rac1ShopPreviewDrawing.panel(source,stock);
            assertEquals(List.of(168,192,157).get(selection).intValue(),panel.actor().id());
            assertEquals(1,Rac1ShopActorDrawing.initial(panel.actor()));
            assertTrue(panel.name().length>0);
            var weapon=Rac1ShopPreviewDrawing.icon(source,rows.get(selection));
            var ammo=Rac1ShopPreviewDrawing.icon(source,new Rac1ShopCatalogFrame.Row(stock,true));
            assertEquals(32,weapon.width());
            assertEquals(32,ammo.width());
            assertFalse(Arrays.equals(weapon.rgba(),ammo.rgba()));
        }
        assertEquals(204,source.showcase(DEVASTATOR).ammo().id());
        var stock=new Rac1ShopCatalogFrame(rows,2);
        var strip=new Rac1ShopPreviewDrawing.SceneLayout(source,3).monitor(5);
        assertTrue(strip.width()>new Rac1ShopPreviewDrawing.SceneLayout(source,2).monitor(5).width());
        assertTrue(stock.cellScale(strip)>0);
        assertTrue((stock.frameX()+56)*stock.cellScale(strip)<=strip.width()+1e-8);
        assertTrue(58*stock.cellScale(strip)<=strip.height()+1e-8);
    }
}
