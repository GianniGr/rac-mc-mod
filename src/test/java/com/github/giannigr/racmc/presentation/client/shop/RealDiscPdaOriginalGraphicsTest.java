package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.asset.pda.*;
import com.github.giannigr.racmc.presentation.client.pda.*;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.*;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Local source/hidden-GPU checks only; no scene export or interactive client/server. */
@EnabledIfSystemProperty(named="racmc.isoImage",matches=".+")
class RealDiscPdaOriginalGraphicsTest {
    @TempDir Path temp;
    @Test void remoteGraphicsHaveOriginalFontsIconsStringsAndNoSpokenPayload() throws Exception {
        var path=Path.of(System.getProperty("racmc.isoImage")).toAbsolutePath().normalize();
        var validator=new Rac1DiscValidator();
        try (var media=new Rac1MediaManager(validator,temp.resolve("pda-original-graphics.properties"))) {
            media.start(); media.select(path);
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(120);
            while ((media.isChecking() || media.completedAttempts()==0) && System.nanoTime()<deadline) Thread.sleep(5);
            assertTrue(media.isReady(),() -> media.attemptResult().toString());
            var result=media.attemptResult().orElseThrow();
            var profile=validator.catalog().profiles().stream().filter(p -> p.revision()==result.revision()).findFirst().orElseThrow();
            String key=Rac1DiscIdentity.key(result.revision(),profile);
            try (var lease=media.lease(path,key)) {
                var remote=Rac1PdaOriginalSource.load(lease,key,null,null);
                var source=remote.graphics();
                assertNull(source.voice()); assertNull(source.deniedCue());
                assertNull(source.cursorCue()); assertNull(source.purchaseCue());
                assertFalse(source.showcases().containsKey(Rac1ShopOffer.WALLOPER));
                assertFalse(source.showcases().containsKey(Rac1ShopOffer.TAUNTER));
                assertEquals(11,source.body().classNumber());
                assertEquals(5,source.icons().size());
                assertEquals(176,source.showcase(Rac1ShopOffer.PYROCITOR).product().id());
                assertEquals(177,source.showcase(Rac1ShopOffer.TESLA_CLAW).product().id());
                var bomb=source.showcase(Rac1ShopOffer.BOMB_AMMO);
                assertNull(bomb.ammo(),"PDA item-10 is a panel, not the above-pad ammo actor");
                assertEquals(192,bomb.product().id());
                assertEquals(1,Rac1ShopActorDrawing.initial(bomb.product()));
                var posed=Rac1ShopActorDrawing.pose(bomb.product(),1,0);
                assertEquals(1140,posed.vertices().size());
                assertEquals(1200,posed.triangles().size());
                assertArrayEquals(new float[]{0,0,2.8f,0,.5f,-.05f,-.02f,.06f},bomb.panel());
                assertEquals("b1ed432d5039d02adaf0b7af38a94423cf47cad64329745463393a819aa3fbaa",
                        hash(bomb.icons().get(2).rgba()));
                var single=Rac1ShopPreviewDrawing.monitor(source,Rac1PdaAmmoRow.MONITOR,1);
                var pair=Rac1ShopPreviewDrawing.monitor(source,Rac1PdaAmmoRow.MONITOR,2);
                assertTrue(single.width()>=64 && pair.width()>=120 && pair.width()>single.width());
                assertTrue(single.height()>=58 && pair.height()>=58);
                assertNotNull(source.shop().graphics().fonts().get("small"));
                for (int id:source.ui().required()) assertTrue(source.text().get(id).length>0);
                var oldFailure=assertThrows(IllegalArgumentException.class,() ->
                        new Rac1ShopTicker(source.shop().sceneTables().led(),source.text(),
                                source.shop().sceneTables().tickerIds(),bound -> 0));
                assertTrue(oldFailure.getMessage().contains("20321"),"Reproduce the owner's exact production text-bag mismatch");
                assertEquals(71,remote.audio().clips().get(Rac1PdaRemoteAudio.Role.OPEN).cueId());
                assertEquals(69,remote.audio().clips().get(Rac1PdaRemoteAudio.Role.CURSOR).cueId());
                assertEquals(70,remote.audio().clips().get(Rac1PdaRemoteAudio.Role.DENIED).cueId());
                assertEquals(74,remote.audio().clips().get(Rac1PdaRemoteAudio.Role.CLOSED).cueId());
                System.out.println("PDA ORIGINAL GRAPHICS "+lease.revision()+" class11/source remote, original small font/60015 icons/regional strings; no speech");
                if ("1".equals(System.getenv("RACMC_TEST_SHOP_C1_GPU"))) try (var hidden=new Rac1ShopOrderedGpuTest.Hidden()) {
                    productionAmmoLayers(source);
                    productionPanels(remote);
                    var warm=Rac1PdaOriginalSource.load(lease,key,source.product().animated(),temp.resolve("local-cache"));
                    productionPanels(warm);
                    System.out.println("PDA PRODUCTION CONSTRUCTION "+lease.revision()
                            +" cold+warm exact importer and all24 weighted ticker choices/presenter/LED targets pass; OPEN71 DENIED70 CLOSED74");
                    var browse=Rac1ShopPreviewDrawing.renderRemote(source,Rac1ShopPreviewDrawing.Presentation.browse());
                    var quote=Rac1ShopPreviewDrawing.renderRemote(source,new Rac1ShopPreviewDrawing.Presentation(Rac1ShopClientFlow.Mode.CONFIRM,25,250));
                    assertEquals(512,browse.width()); assertEquals(source.pal() ? 448:416,browse.height());
                    assertEquals(browse.rgba().length,quote.rgba().length);
                    assertFalse(Arrays.equals(browse.rgba(),quote.rgba()));
                    assertTrue(nonzeroAlpha(browse.rgba())>100);
                    assertEquals(source.pal() ? "71a5866dc030b346fa62d885a217b94f3c5f0ed2bec1c39e7c5e417000650371"
                            :"2f9bed086d5abfd3a44b1b5947a1e0f245a899839e741c790d6c47596f73ca30",hash(browse.rgba()),
                            "Static remote ink/render must remain identical to the retained isolated candidate, not console parity");
                    var catalog=Rac1ShopPreviewDrawing.renderCatalog(source,Rac1ShopPreviewDrawing.Presentation.browse(),true);
                    var catalogQuote=Rac1ShopPreviewDrawing.renderCatalog(source,
                            new Rac1ShopPreviewDrawing.Presentation(Rac1ShopClientFlow.Mode.CONFIRM,7,175),true);
                    assertTrue(nonzeroAlpha(catalog.rgba())>100);
                    assertFalse(Arrays.equals(browse.rgba(),catalog.rgba()),"Bomb shell must not contain substituted Blaster product");
                    assertFalse(Arrays.equals(catalog.rgba(),catalogQuote.rgba()),"Original Yes/No edges remain visible");
                    var kioskCatalog=Rac1ShopPreviewDrawing.renderCatalog(source,Rac1ShopPreviewDrawing.Presentation.browse(),false);
                    assertArrayEquals(catalog.rgba(),kioskCatalog.rgba(),"Neither shell may insert an unverified product hologram");
                    System.out.println("PDA/BOMB CATALOG GPU shell="+hash(catalog.rgba())+" quote="+hash(catalogQuote.rgba())
                            +"; no Blaster product substitution; exact MC quote is supplemental, not retail art");
                    System.out.println("PDA ORIGINAL GPU browse="+hash(browse.rgba())+" quote25/250="+hash(quote.rgba())
                            +" coverage="+nonzeroAlpha(browse.rgba())+"; no native/live pixel acceptance claim");
                    // Actual kiosk production loader remains speech-enabled and keeps its own cue70 path.
                    var kiosk=Rac1ShopPreviewSource.load(lease,key,source.product().animated(),temp.resolve("local-cache"),
                            Rac1ShopImportProfile.disabled());
                    assertNotNull(kiosk.voice());
                    assertNotNull(kiosk.showcase(Rac1ShopOffer.BOMB_AMMO).ammo());
                    assertNotNull(kiosk.showcase(Rac1ShopOffer.WALLOPER));
                    assertNotNull(kiosk.showcase(Rac1ShopOffer.TAUNTER));
                    placedCatalogSentinel(kiosk);
                    try (var session=new Rac1ShopPresenterSession(() -> true,(clip,gain) -> new Rac1ShopVoicePlayback.Handle() {
                        public boolean active() { return false; } // no device; exercise muted/drained production lifecycle
                        public void close() {}
                    }); var target=new Rac1ShopActorDrawing.PresenterTarget(kiosk)) {
                        session.attach(kiosk.presenter().animated().animations(),kiosk.voice(),bound -> 0);
                        for (boolean blaster:new boolean[]{false,true,false,true}) {
                            session.select(blaster);
                            var hashes=new HashSet<String>();
                            for (int step=0;step<6;step++) {
                                var f=session.tick(120,true);
                                hashes.add(hash(target.frame(f.sequence(),f.seconds()).rgba()));
                                assertNotEquals(Rac1ShopVoicePlayback.State.CLOSED,session.voice().state());
                            }
                            assertTrue(hashes.size()>1,"Actual kiosk presenter rasters must evolve after each navigation");
                        }
                        System.out.println("KIOSK PRODUCTION NAVIGATION "+lease.revision()
                                +" both directions/repeated selections; real presenter rasters evolve; muted voice stays live; no playback");
                    }
                    assertNotNull(kiosk.deniedCue()); assertEquals(70,kiosk.deniedCue().cueId());
                    var weapon=new Rac1ShopPreviewOffer(false);
                    assertEquals(0,weapon.iconFrame()); assertEquals(2500,weapon.displayedPrice(kiosk.facts()));
                    var weaponFrame=Rac1ShopPreviewDrawing.render(kiosk,weapon);
                    var weaponConfirm=Rac1ShopPreviewDrawing.render(kiosk,weapon,
                            new Rac1ShopPreviewDrawing.Presentation(Rac1ShopClientFlow.Mode.CONFIRM,1,2500));
                    var ammoFrame=Rac1ShopPreviewDrawing.render(kiosk,new Rac1ShopPreviewOffer(true));
                    var maxed=Rac1ShopPreviewDrawing.render(kiosk,new Rac1ShopPreviewOffer(true),
                            new Rac1ShopPreviewDrawing.Presentation(Rac1ShopClientFlow.Mode.MAXED,1,0));
                    assertFalse(Arrays.equals(weaponFrame.rgba(),ammoFrame.rgba()));
                    assertFalse(Arrays.equals(weaponFrame.rgba(),weaponConfirm.rgba()));
                    assertFalse(Arrays.equals(ammoFrame.rgba(),maxed.rgba()));
                    assertTrue(nonzeroAlpha(maxed.rgba())>100);
                    System.out.println("KIOSK PRODUCTION "+lease.revision()+" weapon2500="+hash(weaponFrame.rgba())
                            +" confirmation="+hash(weaponConfirm.rgba())+" Maxed="+hash(maxed.rgba())+"; cue70 preserved");
                }
                assertEquals(1,media.completedAttempts());
            }
        }
    }

    private static void placedCatalogSentinel(Rac1ShopPreviewSource kiosk) {
        var offers=Rac1ShopOffer.registered(false);
        assertEquals(13,offers.size());
        for (var stock:List.of(offers.subList(0,1),offers.subList(0,2),offers)) {
            var rows=stock.stream().map(offer -> new Rac1ShopCatalogFrame.Row(offer,offer.ammoOnly())).toList();
            try (var target=new Rac1ShopPreviewDrawing.KioskTarget(kiosk,stock)) {
                var before=target.frame(new Rac1ShopCatalogFrame(rows,0),Rac1ShopPreviewDrawing.Presentation.browse());
                assertTrue(nonzeroAlpha(before.rgba())>100);
                var last=new Rac1ShopCatalogFrame(rows,rows.size()-1);
                var after=target.frame(last,Rac1ShopPreviewDrawing.Presentation.browse());
                assertEquals(stock.size()==1,Arrays.equals(before.rgba(),after.rgba()));
                if (stock.size()>2)
                    assertTrue((last.frameX()+56)*last.cellScale(target.monitor(5))<=target.monitor(5).width()+.001);
            }
        }
    }

    private static void productionAmmoLayers(Rac1ShopPreviewSource source) throws Exception {
        var offers=Arrays.stream(Rac1ShopOffer.values()).filter(offer -> offer.permitted(true)).toList();
        assertEquals(11,offers.size());
        wideAmmoLayers(source,offers);
        var browse=Rac1ShopPreviewDrawing.Presentation.browse();
        try (var target=new Rac1ShopPreviewDrawing.RemoteTarget(source,0)) {
            assertArrayEquals(target.frame(Rac1PdaAmmoRow.EMPTY,browse).rgba(),target.shell(Rac1PdaAmmoRow.EMPTY).rgba());
        }
        var bombOnly=new Rac1PdaAmmoRow(List.of(Rac1ShopOffer.BOMB_AMMO),0);
        try (var target=new Rac1ShopPreviewDrawing.RemoteTarget(source,1)) {
            var shell=target.shell(bombOnly);
            assertLayers(target,bombOnly,shell,target.product(bombOnly.selected()),target.row(bombOnly));
            var review=new Rac1ShopPreviewDrawing.Presentation(Rac1ShopClientFlow.Mode.CONFIRM,7,175);
            var updated=new Rac1ShopPreviewDrawing.Presentation(Rac1ShopClientFlow.Mode.CONFIRM,8,200);
            var browseFrame=target.frame(bombOnly,browse);
            var reviewFrame=target.frame(bombOnly,review);
            assertFalse(Arrays.equals(browseFrame.rgba(),reviewFrame.rgba()));
            assertFalse(Arrays.equals(reviewFrame.rgba(),target.frame(bombOnly,updated).rgba()));
        }
        var pair=List.of(Rac1ShopOffer.BLASTER,Rac1ShopOffer.BOMB_AMMO);
        try (var target=new Rac1ShopPreviewDrawing.RemoteTarget(source,2)) {
            var left=new Rac1PdaAmmoRow(pair,0);
            var right=new Rac1PdaAmmoRow(pair,1);
            var shell=target.shell(left);
            var leftProduct=target.product(left.selected());
            var leftRow=target.row(left);
            var rightProduct=target.product(right.selected());
            var rightRow=target.row(right);
            assertLayers(target,left,shell,leftProduct,leftRow);
            assertLayers(target,right,shell,rightProduct,rightRow);
            assertFalse(Arrays.equals(leftProduct.pixels().rgba(),rightProduct.pixels().rgba()));
            assertFalse(Arrays.equals(leftRow.pixels().rgba(),rightRow.pixels().rgba()));
        }
    }

    private static void wideAmmoLayers(Rac1ShopPreviewSource source,List<Rac1ShopOffer> offers) throws Exception {
        long start=System.nanoTime();
        var target=new Rac1ShopPreviewDrawing.RemoteTarget(source,offers.size());
        try (target) {
            var first=new Rac1PdaAmmoRow(offers,0);
            var shell=target.shell(first);
            double shellMillis=(System.nanoTime()-start)/1e6;
            double totalMillis=0,peakMillis=0,firstMillis=0;
            long retained=0;
            var seenProducts=new HashSet<String>();
            var seenRows=new HashSet<String>();
            var strip=target.monitor(Rac1PdaAmmoRow.MONITOR);
            assertTrue(first.viewport(strip.width()).rows().size()<offers.size());
            for (int i=0;i<offers.size();i++) {
                var row=new Rac1PdaAmmoRow(offers,i);
                long tick=System.nanoTime();
                var productLayer=target.product(row.selected());
                var stripLayer=target.row(row);
                double ms=(System.nanoTime()-tick)/1e6;
                if (i==0) firstMillis=ms;
                totalMillis+=ms;
                peakMillis=Math.max(peakMillis,ms);
                byte[] product=productLayer.pixels().rgba(),cells=stripLayer.pixels().rgba();
                retained+=product.length+cells.length;
                assertTrue(seenProducts.add(hash(product)),"Distinct original product for "+row.selected());
                assertTrue(seenRows.add(hash(cells)),"Distinct focus frame for "+row.selected());
                assertLayers(target,row,shell,productLayer,stripLayer);
            }
            System.out.printf("PDA 11-offer GPU preparation: shell %.2f ms; first pair %.2f ms; mean pair %.2f ms; max pair %.2f ms;"
                            +" retained %d cropped RGBA bytes (+%d shell), %d visible cells%n",
                    shellMillis,firstMillis,totalMillis/offers.size(),peakMillis,retained,shell.rgba().length,
                    first.viewport(strip.width()).rows().size());
        }
        assertThrows(IllegalStateException.class,() -> target.product(offers.getFirst()));
    }

    private static void assertLayers(Rac1ShopPreviewDrawing.RemoteTarget target,Rac1PdaAmmoRow row,
                                     Rac1ShopOrderedGpu.Readback shell,Rac1ShopPreviewDrawing.RemoteMonitor product,
                                     Rac1ShopPreviewDrawing.RemoteMonitor strip) {
        var actual=shell.rgba();
        for (var layer:List.of(product,strip)) {
            var pixels=layer.pixels();
            byte[] data=pixels.rgba();
            for (int y=0;y<pixels.height();y++)
                System.arraycopy(data,y*pixels.width()*4,actual,
                        ((layer.y()+y)*shell.width()+layer.x())*4,pixels.width()*4);
        }
        assertArrayEquals(target.frame(row,Rac1ShopPreviewDrawing.Presentation.browse()).rgba(),actual,
                "The shell and two original monitor patches must equal the monolithic "+row.selected()+" frame");
    }
    private static void productionPanels(Rac1PdaOriginalSource source) {
        var ids=source.graphics().shop().sceneTables().tickerIds();
        for (int i=0;i<ids.length;i++) {
            final int selection=i;
            try (var panels=new Rac1PdaOriginalPanels(source,bound -> selection)) {
                assertEquals(ids[i],panels.tickerId());
                var first=panels.presenterFrame();
                assertEquals(512,first.width());
                panels.advance(12);
                assertFalse(Arrays.equals(first.rgba(),panels.presenterFrame().rgba()),
                        "Actual remote idle target must change, not merely return a512-wide frame");
                var line=panels.tickerFrame();
                assertEquals(512,line.width()); assertEquals(128,line.height());
                if (i==0) {
                    panels.advance(108);
                    var visible=panels.tickerFrame();
                    assertTrue(nonzeroAlpha(visible.rgba())>0,"Ticker must actually contain visible source glyph pixels");
                    panels.advance(12);
                    assertFalse(Arrays.equals(visible.rgba(),panels.tickerFrame().rgba()),
                            "Production remote ticker must scroll, not just allocate");
                }
            }
        }
    }
    private static int nonzeroAlpha(byte[] rgba) { int n=0; for (int i=3;i<rgba.length;i+=4) if (rgba[i]!=0) n++; return n; }
    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
