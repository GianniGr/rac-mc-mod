package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.*;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="racmc.isoImage",matches=".+")
class RealDiscGadgetronCatalogTest {
    @TempDir Path temp;

    @Test void verifiedLeaseLoadsExactNovalisCatalogAndCueInMemory() throws Exception {
        var path=Path.of(System.getProperty("racmc.isoImage")).toAbsolutePath().normalize();
        var validator=new Rac1DiscValidator();
        try (var media=new Rac1MediaManager(validator,temp.resolve("gadgetron.properties"))) {
            media.select(path);
            RealDiscShopLeaseTest.await(media);
            var revision=media.attemptResult().orElseThrow().revision();
            var profile=validator.catalog().profiles().stream().filter(p -> p.revision()==revision).findFirst().orElseThrow();
            try (var lease=media.lease(path,Rac1DiscIdentity.key(revision,profile))) {
                var measured=new Rac1ShopImportProfile();
                var source=Rac1ShopPreviewSource.load(lease,lease.discKey(),null,null,measured);
                assertFalse(measured.nanos().containsKey("disc-validation"));
                var bomb=source.showcase(Rac1ShopOffer.BOMB_AMMO);
                assertEquals(5,bomb.icons().size());
                for (var icon:bomb.icons()) { assertEquals(32,icon.width()); assertEquals(32,icon.height()); }
                assertEquals(List.of("9f85753a656c030d5c723fb6cc9c1780fbbb388ffd3ae740726986814bd81e56",
                        "b1ed432d5039d02adaf0b7af38a94423cf47cad64329745463393a819aa3fbaa",
                        "e178c297d5bbf85f25b2001c3e48c048bc94e81145d418fc6fcba0de40742dde"),
                        java.util.stream.IntStream.of(0,2,3).mapToObj(i -> hash(bomb.icons().get(i).rgba())).toList());
                assertArrayEquals(new float[]{0,0,2.8f,0,.5f,-.05f,-.02f,.06f},bomb.panel());
                assertArrayEquals(new float[]{0,0,0,0,0,0,-.2f,0,0,0,0,0,.5235988f,0,0,0,1,-.05f,.2f,0},bomb.holograms());
                assertTrue(bomb.name().length>0);
                assertActor(bomb.product(),192,1,1140,1200);
                assertActor(bomb.ammo(),226,0,218,240);

                var pyro=source.showcase(Rac1ShopOffer.PYROCITOR);
                var tesla=source.showcase(Rac1ShopOffer.TESLA_CLAW);
                assertArsenalActorPair(pyro,176,214,-3.4f,-2.15f,-.15f,.12f,0,-.3f,.05f);
                assertArsenalActorPair(tesla,177,213,-3,-1.9f,-.13f,.11f,.3f,0,0);
                assertNotEquals(hash(pyro.icons().get(0).rgba()),hash(tesla.icons().get(0).rgba()));
                assertNotEquals(hash(pyro.icons().get(2).rgba()),hash(tesla.icons().get(2).rgba()));
                for (var stock:Rac1ShopOffer.registered(false)) {
                    if (stock==Rac1ShopOffer.BLASTER) continue;
                    var art=source.showcase(stock);
                    assertTrue(art.name().length>0,stock.name());
                    assertFalse(Rac1ShopActorDrawing.pose(art.product(),
                            Rac1ShopActorDrawing.initial(art.product()),0).triangles().isEmpty(),stock.name());
                    assertNotNull(Rac1ShopPreviewDrawing.icon(source,new Rac1ShopCatalogFrame.Row(stock,stock.ammoOnly())));
                    if (stock.weaponOnly()) {
                        assertNull(art.ammo());
                    } else {
                        assertNotNull(Rac1ShopPreviewDrawing.icon(source,new Rac1ShopCatalogFrame.Row(stock,true)));
                        assertFalse(Rac1ShopActorDrawing.pose(art.ammo(),0,0).triangles().isEmpty(),stock.name());
                    }
                }

                var single=new Rac1ShopPreviewDrawing.SceneLayout(source,1).monitor(5);
                var pair=new Rac1ShopPreviewDrawing.SceneLayout(source,2).monitor(5);
                assertTrue(single.width()>=64 && single.height()>=58);
                assertTrue(pair.width()>=120 && pair.height()>=58);
                assertTrue(single.width()<pair.width());
                var popup=Rac1ShopPreviewDrawing.popup(source);
                assertTrue(popup.y()+popup.height()<=pair.y(),"GUI pulse must stay outside the popup");
                var offers=Rac1ShopOffer.registered(false);
                var placed=new Rac1ShopPreviewDrawing.SceneLayout(source,offers.size());
                var screen=new Rac1ShopScreenCommerce(java.util.UUID.randomUUID(),offers);
                for (boolean ownsLauncher:List.of(false,true)) {
                    java.util.function.Predicate<Rac1ShopOffer> owns=offer -> ownsLauncher && offer.ammoOnly();
                    screen.refresh(owns);
                    while (screen.move(1)) { /* Reach the last visible cell via ordinary browse. */ }
                    var stock=screen.frame(owns,0);
                    assertEquals(ownsLauncher,stock.rows().stream().anyMatch(row -> row.stock().ammoOnly()));
                    assertEquals(Rac1ShopOffer.TAUNTER,stock.selected().stock());
                    int count=stock.rows().size();
                    var placedStrip=new Rac1ShopPreviewDrawing.SceneLayout(source,count).monitor(5);
                    var remoteStrip=Rac1ShopPreviewDrawing.monitor(source,5,count);
                    for (var strip:List.of(placedStrip,remoteStrip)) {
                        double cell=stock.cellScale(strip);
                        assertTrue(cell>0);
                        assertTrue((stock.frameX()+56)*cell<=strip.width()+.001);
                        assertTrue(58*cell<=strip.height()+.001);
                    }
                }
                for (var art:List.of(pyro,tesla)) {
                    assertPanelCoverage(source,art,placed.monitor(1),false);
                    assertPanelCoverage(source,art,Rac1ShopPreviewDrawing.monitor(source,1,offers.size()),true);
                }
                System.out.println(revision+" monitor 5: one="+single+" two="+pair);

                var cursor=source.cursorCue();
                assertNotNull(cursor);
                assertEquals(69,cursor.cueId());
                assertEquals(61*56,cursor.pcm().length);
                assertEquals(22050,cursor.rate(),.01);
                assertFalse(cursor.repeat()); assertEquals(-1,cursor.loopStart());
                assertEquals("2500b2b095f5d7526e7792bd391e25a1b44c53ff1daa939c4bffcba0c76a08af",cursor.adpcmHash());

                var denied=source.deniedCue();
                assertNotNull(denied);
                assertEquals(70,denied.cueId());
                assertEquals("ae74ce496e7ea88b48f2e1d5c6fd40f9fe3482345ccf1ab3a6fc226b1eb165c8",denied.adpcmHash());

                var cue=source.purchaseCue();
                assertNotNull(cue);
                assertEquals(75,cue.cueId());
                assertEquals(660*56,cue.pcm().length);
                assertEquals(22050,cue.rate(),.01);
                assertFalse(cue.repeat()); assertEquals(-1,cue.loopStart());
                System.out.println(revision+" item 10 bank 60010; class 192 sequence 1, rigid 226;"
                        +" class 11 local 7 cue="+cue.cueId()+" ADPCM="+cue.adpcmHash());
                media.invalidateLeases();
                assertThrows(IOException.class,() -> Rac1ShopPreviewSource.load(lease,lease.discKey(),null,null,measured));
            }
            assertEquals(1,media.completedAttempts());
        }
    }

    private static void assertArsenalActorPair(Rac1ShopPreviewSource.Showcase art,int weapon,int ammo,
                                               float x,float y,float z,float extraZ,float ammoX,float weaponX,float weaponZ) {
        assertEquals(weapon,art.product().id());
        assertEquals(ammo,art.ammo().id());
        assertEquals(1,Rac1ShopActorDrawing.initial(art.product()));
        assertFalse(Rac1ShopActorDrawing.pose(art.product(),1,0).triangles().isEmpty());
        assertFalse(Rac1ShopActorDrawing.pose(art.ammo(),0,0).triangles().isEmpty());
        assertEquals(5,art.icons().size());
        for (var icon:art.icons()) {
            assertEquals(32,icon.width());
            assertEquals(32,icon.height());
        }
        assertNotEquals(hash(art.icons().get(0).rgba()),hash(art.icons().get(2).rgba()));
        assertArrayEquals(new float[]{0,-1.57f,-3},java.util.Arrays.copyOf(art.panel(),3),.0001f);
        assertArrayEquals(new float[]{x,y,z,extraZ},java.util.Arrays.copyOfRange(art.panel(),4,8),.0001f);
        var holo=art.holograms();
        assertArrayEquals(new float[]{0,0,0},java.util.Arrays.copyOf(holo,3),.0001f);
        assertArrayEquals(new float[]{ammoX,0,-.2f},java.util.Arrays.copyOfRange(holo,4,7),.0001f);
        assertArrayEquals(new float[]{0,.4f,0},java.util.Arrays.copyOfRange(holo,8,11),.0001f);
        assertArrayEquals(new float[]{0,-(float)Math.PI/2},java.util.Arrays.copyOfRange(holo,12,14),.0001f);
        assertArrayEquals(new float[]{weaponX,0,weaponZ},java.util.Arrays.copyOfRange(holo,16,19),.0001f);
    }

    private static void assertPanelCoverage(Rac1ShopPreviewSource source,Rac1ShopPreviewSource.Showcase art,
                                            Rac1ShopLayout.Rectangle panel,boolean ammo) {
        var base=source.presentation().panelBase();
        var placement=art.panel();
        var rotation=java.util.Arrays.copyOf(placement,3);
        for (int i=0;i<3;i++) base[i]+=placement[4+i];
        if (!ammo) base[2]+=placement[7];
        int height=source.pal() ? 448:416;
        double tanY=.63*(source.pal() ? .756:.775);
        var mesh=Rac1ShopActorDrawing.pose(art.product(),1,0);
        assertTrue(mesh.vertices().stream().anyMatch(vertex -> {
            var pose=Rac1ShopActorDrawing.rotate(rotation,vertex.x(),vertex.y(),vertex.z());
            double depth=3.8-pose[0]-base[0];
            double x=(1+(base[1]+pose[1])/(depth*.63))*256;
            double y=64-(base[2]+pose[2]-1.5)*height/(2*depth*tanY);
            return depth>0 && x>=0 && x<panel.width() && y>=0 && y<panel.height();
        }),"The frozen weapon shape must reach the original item monitor");
    }

    private static void assertActor(Rac1ShopPreviewSource.Actor actor,int id,int sequence,int vertices,int triangles) {
        assertEquals(id,actor.id());
        if (actor.animated()!=null) assertEquals(sequence,Rac1ShopActorDrawing.initial(actor));
        var posed=Rac1ShopActorDrawing.pose(actor,sequence,0);
        assertEquals(vertices,posed.vertices().size());
        assertEquals(triangles,posed.triangles().size());
        assertEquals(1,actor.textures().size());
        assertEquals(64,actor.textures().getFirst().width());
        assertEquals(64,actor.textures().getFirst().height());
    }

    private static String hash(byte[] rgba) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(rgba)); }
        catch (java.security.NoSuchAlgorithmException unavailable) { throw new AssertionError(unavailable); }
    }
}
