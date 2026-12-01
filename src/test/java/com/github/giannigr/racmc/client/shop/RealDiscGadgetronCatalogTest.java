package com.github.giannigr.racmc.client.shop;

import com.github.giannigr.racmc.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.iso.*;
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
                var bomb=source.bomb();
                assertNotNull(bomb);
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

                var single=new Rac1ShopPreviewDrawing.SceneLayout(source,1).monitor(5);
                var pair=new Rac1ShopPreviewDrawing.SceneLayout(source,2).monitor(5);
                assertTrue(single.width()>=64 && single.height()>=58);
                assertTrue(pair.width()>=120 && pair.height()>=58);
                assertTrue(single.width()<pair.width());
                var popup=Rac1ShopPreviewDrawing.popup(source);
                assertTrue(popup.y()+popup.height()<=pair.y(),"GUI pulse must stay outside the popup");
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
