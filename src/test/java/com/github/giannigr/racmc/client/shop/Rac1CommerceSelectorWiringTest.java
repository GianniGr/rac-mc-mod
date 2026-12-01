package com.github.giannigr.racmc.client.shop;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Installation/gating guards complement transaction tests; not live Minecraft rendering proof. */
class Rac1CommerceSelectorWiringTest {
    private String source(String path) throws Exception {
        return Files.readString(Path.of(System.getProperty("racmc.projectDir"),
                "src/main/java/com/github/giannigr/racmc/client",path+".java"));
    }
    @Test void bothOriginalScreensSelectTypedOfferAndRequireCatalogPresentation() throws Exception {
        for (var path:new String[]{"shop/Rac1ShopPreviewScreen","pda/Rac1PdaOriginalScreen"}) {
            var s=source(path);
            assertTrue(s.contains("if (flow.activationDown(key))"));
            assertTrue(s.contains("if (switchable()) moveCatalog(direction)"));
            assertFalse(s.contains("cycleCatalog"));
            assertTrue(s.contains("catalog=commerce.catalog()"));
            assertTrue(s.contains("commerce.request()"));
            assertTrue(s.contains("Rac1CommerceCatalogDrawing.draw"));
            assertTrue(s.contains("!catalogPresented"));
            assertTrue(s.contains("private boolean switchable()"));
        }
        assertTrue(source("shop/Rac1ShopClientPackets").contains("packet.token(),clicked"));
    }
    @Test void kioskComposesBothRowsInOneTargetAndPdaKeepsItsRemoteRoutes() throws Exception {
        var kiosk=source("shop/Rac1ShopPreviewScreen");
        assertTrue(kiosk.contains("scene=new Rac1ShopPreviewDrawing.KioskTarget(source,catalog.rows().size())"));
        assertTrue(kiosk.contains("scene.frame(next,ui)"));
        assertFalse(kiosk.contains("Rac1ShopPreviewDrawing.renderCatalog("));
        assertFalse(kiosk.contains("Rac1ShopPreviewDrawing.renderRemote("));

        var pda=source("pda/Rac1PdaOriginalScreen");
        assertTrue(pda.contains("catalog.blaster() ? Rac1ShopPreviewDrawing.renderRemote(source.graphics(),presentation())"));
        assertTrue(pda.contains(":Rac1ShopPreviewDrawing.renderCatalog(source.graphics(),presentation(),true)"));
        assertFalse(pda.contains("Rac1ShopPreviewDrawing.KioskTarget"));
        assertFalse(pda.contains("GLFW.GLFW_KEY_TAB"));
    }
    @Test void placedCursorCueIsOnlyDispatchedAfterAnAdmittedBrowseStep() throws Exception {
        var screen=source("shop/Rac1ShopPreviewScreen");
        var movement=screen.substring(screen.indexOf("private void moveCatalog"),
                screen.indexOf("private void releaseTexture"));
        var dispatch="playCue(Role.CURSOR,source.cursorCue());";
        int guard=movement.indexOf("if (!switchable() || !compositionVisible() || !commerce.move(direction)) return;");
        assertTrue(guard>=0 && movement.indexOf(dispatch)>guard);
        assertEquals(screen.indexOf("Role.CURSOR"),screen.lastIndexOf("Role.CURSOR"),
                "Only the browse edge dispatches the placed cue");
        assertFalse(movement.contains("voice.cancel()"));
    }
    @Test void placedDenialCueUsesTheAcceptedOpeningEdgeWithoutAStockFilter() throws Exception {
        var screen=source("shop/Rac1ShopPreviewScreen");
        var reply=screen.substring(screen.indexOf("public void reply("),screen.indexOf("@Override protected void init()"));
        int accepted=reply.indexOf("if (commerce.receive(");
        int denied=reply.indexOf("if (flow.deniedOpening()!=denied && source!=null) playCue(Role.DENIED,source.deniedCue());");
        int presenterStockFilter=reply.indexOf("catalog.blaster()");
        assertTrue(accepted>=0 && denied>accepted && denied<presenterStockFilter);
        assertTrue(reply.substring(0,accepted).contains("long denied=flow.deniedOpening();"));
    }
    @Test void tabOnlyRevealsLiveOwnerBalanceInReservedFooter() throws Exception {
        var screen=source("shop/Rac1ShopPreviewScreen");
        var pressed=screen.substring(screen.indexOf("boolean keyPressed"),screen.indexOf("if (key==GLFW.GLFW_KEY_ESCAPE)"));
        assertTrue(pressed.contains("if (key==GLFW.GLFW_KEY_TAB)"));
        assertTrue(pressed.contains("boltsHeld=true"));
        assertTrue(pressed.contains("return true;"));
        assertFalse(pressed.contains("activate()"));
        assertFalse(pressed.contains("moveCatalog"));
        assertFalse(pressed.contains("send("));
        assertTrue(screen.contains("if (key==GLFW.GLFW_KEY_TAB) { boltsHeld=false; return true; }"));
        assertTrue(screen.replace("\r\n","\n").contains("if (!minecraft.isWindowActive()) {\n            boltsHeld=false;"));
        assertTrue(screen.contains("reveal ? player.getPersistentData().getLong(\"racmcBolts\"):0"));
        assertTrue(screen.contains("footer-2*font.lineHeight-4"));
        assertEquals("Hold Tab: show bolts",Rac1ShopPreviewScreen.boltLabel(false,42));
        assertEquals("Bolts: 0",Rac1ShopPreviewScreen.boltLabel(true,0));
        assertEquals("Bolts: 9223372036854775807",Rac1ShopPreviewScreen.boltLabel(true,Long.MAX_VALUE));
        assertEquals("Bolts: 41",Rac1ShopPreviewScreen.boltLabel(true,41));
        assertEquals(.5f,Rac1ShopPreviewScreen.boltScale(200,100));
        assertEquals(1f,Rac1ShopPreviewScreen.boltScale(100,200));
        var hud=source("Rac1BoltHud");
        assertTrue(hud.contains("if (mc.screen instanceof com.github.giannigr.racmc.client.shop.Rac1ShopPreviewScreen) return;"));
    }
    @Test void supplementalCatalogCannotSubstituteBlasterProductArtOrSpeech() throws Exception {
        var draw=source("shop/Rac1ShopPreviewDrawing");
        assertTrue(draw.contains("!remote && !catalog"));
        assertTrue(draw.contains("catalog && (s==1 || s==5)"));
        assertTrue(draw.contains("ui.popup() && !catalog"));
        assertTrue(draw.contains("if (stock==null) drawReferenceAbovePad"));
        assertTrue(draw.contains("compose(gpu,source,offer,ui,layout,surfaces,false,false,stock)"));
        assertTrue(draw.contains("draw(gpu,text,source,product,"));
        var screen=source("shop/Rac1ShopPreviewScreen");
        assertTrue(screen.contains("presenterSession.tick(3,minecraft.isWindowActive())"));
        assertFalse(screen.contains("error==null && catalog.blaster() && flow.mode()"));
        assertFalse(screen.substring(screen.indexOf("private void moveCatalog"),
                screen.indexOf("private void releaseTexture")).contains("presenter.suspend()"));
        assertTrue(screen.contains("commerce.request()"));
        assertTrue(source("shop/Rac1ShopScreenCommerce").contains("flow.beginBuy(catalog.offer())"));
        var ui=source("shop/Rac1CommerceCatalogDrawing");
        assertTrue(ui.contains("return false;"));
        assertTrue(ui.contains("availableHeight<panelHeight"));
        assertFalse(ui.contains("g.fill(0,0"));
        assertTrue(ui.contains("int y=top+4"));
    }
}
