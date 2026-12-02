package com.github.giannigr.racmc.client.pda;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Static install/lifetime guards, not live raster/audio acceptance. */
class Rac1PdaOriginalWiringTest {
    private final Path root=Path.of(System.getProperty("racmc.projectDir"));
    private String source(String path) throws Exception {
        return Files.readString(root.resolve("src/main/java/com/github/giannigr/racmc/"+path+".java"));
    }
    @Test void originalClaimsOnlyTheCurrentDrawAndSharedCounterCoversTheHandoff() throws Exception {
        var screen=source("client/pda/Rac1PdaOriginalScreen");
        var status=screen.substring(screen.indexOf("private String screenText("),screen.indexOf("public boolean ownsPinnedBolts"));
        assertFalse(status.contains("racmcBolts"));
        int reset=screen.indexOf("pinnedBoltsFrame=null;");
        assertTrue(reset>=0 && reset<screen.indexOf("drawPinnedBolts(graphics,walletBottom);"));
        assertTrue(screen.contains("return pinnedBoltsFrame==graphics;"));
        var drawing=screen.substring(screen.indexOf("private void drawPinnedBolts"),screen.indexOf("private ResourceLocation upload"));
        int assetGuard=drawing.indexOf("Rac1BoltHudDefinition.complete");
        int fitGuard=drawing.indexOf("Rac1BoltHudLayout.fits");
        int claim=drawing.indexOf("pinnedBoltsFrame=graphics;");
        int companion=drawing.indexOf("Rac1BoltHud.drawGoldBelowImported");
        assertTrue(assetGuard>=0 && fitGuard>assetGuard && claim>fitGuard && companion>claim);

        var hud=source("client/Rac1BoltHud");
        assertTrue(hud.contains("instanceof Rac1PdaScreen"));
        assertTrue(hud.contains("pda.ownsPinnedBolts(graphics)) return;"));
        assertTrue(hud.contains("drawPinnedText(graphics, mc, mc.player.getPersistentData().getLong(\"racmcBolts\"),"));
        var nativeScreen=source("client/pda/Rac1PdaScreen");
        int balance=nativeScreen.indexOf("screen.racmc.pda.balance");
        int nativeCompanion=nativeScreen.indexOf("Rac1BoltHud.drawGoldBelowNative");
        assertTrue(balance>=0 && nativeCompanion>balance && nativeCompanion<nativeScreen.indexOf("screen.racmc.pda.ammo"));
    }
    @Test void originalScreenInstalledWithoutModernWidgetOrSpokenVendorFallback() throws Exception {
        assertTrue(source("client/pda/Rac1PdaClientPackets").contains("new Rac1PdaOriginalScreen(packet.token(),packet.hand())"));
        var screen=source("client/pda/Rac1PdaOriginalScreen");
        assertFalse(screen.contains("Button.builder"));
        assertFalse(screen.contains("SoundEvents"));
        assertTrue(screen.contains("source.graphics().voice()!=null"));
        assertTrue(screen.contains("remoteTarget.frame(row,ui)"));
        assertFalse(screen.contains("Rac1ShopPreviewDrawing.renderCatalog"));
        assertTrue(screen.contains("text.draw(graphics,font)"));
        assertTrue(screen.contains("remoteTarget.count()==row.offers().size()"));
        assertTrue(screen.contains("Gadgetron PDA unavailable. Esc: close."));
    }
    @Test void privateContextAndIndividualCancellationDoNotPauseOrHideTheWorld() throws Exception {
        var screen=source("client/pda/Rac1PdaOriginalScreen");
        assertTrue(screen.contains("boolean isPauseScreen() { return false; }"));
        assertTrue(screen.contains("void renderBackground(GuiGraphics graphics,int x,int y,float partial) {}"));
        assertTrue(screen.contains("getItemInHand(hand)==stack"));
        assertTrue(screen.contains("Rac1PdaClientPackets.send(flow.close())"));
        assertTrue(screen.contains("flow.presented(flow.quote().id())"));
        assertTrue(screen.contains("consent.approve"));
        assertFalse(screen.contains("Rac1ShopTransactionServer"));
        assertFalse(screen.contains("Rac1ShopObserverClient"));
    }
    @Test void originalRemoteLoaderUsesTypedLeaseAndNoSpokenPayloadWhileOldShopEntryRemainsExplicit() throws Exception {
        var loader=source("client/pda/Rac1PdaOriginalSource");
        assertTrue(loader.contains("RacMcClient.media().lease"));
        assertTrue(loader.contains("Rac1PdaRemoteProgram.read(lease)"));
        assertTrue(loader.contains("Rac1PdaRemoteAudio.read(lease,program)"));
        assertFalse(loader.contains("Rac1DiscValidator"));
        var shared=source("client/shop/Rac1ShopPreviewSource");
        assertTrue(shared.contains("cacheRoot,true)"));
        assertTrue(shared.contains("cacheRoot,false)"));
        var drawing=source("client/shop/Rac1ShopPreviewDrawing");
        assertTrue(drawing.contains("ui,optimized,false)"));
        assertTrue(drawing.contains("if (!remote && !catalog) Rac1ShopActorDrawing.draw"));
    }
    @Test void actualScreenUsesTheTestedConstructionBeforeOpenAndTickerUsesCompleteSceneText() throws Exception {
        var screen=source("client/pda/Rac1PdaOriginalScreen");
        assertTrue(screen.contains("panels=new Rac1PdaOriginalPanels(source,"));
        assertTrue(screen.indexOf("panels=new Rac1PdaOriginalPanels")<screen.indexOf("play(Role.OPEN)"));
        assertFalse(screen.contains("new Rac1ShopTicker("));
        assertTrue(screen.contains("panels.presenterFrame()"));
        assertTrue(screen.contains("panels.tickerFrame()"));
        assertTrue(screen.contains("panels.close()"));
        var panels=source("client/pda/Rac1PdaOriginalPanels");
        assertTrue(panels.contains("graphics.shop().sceneTables().led(),graphics.shop().text()"));
        assertTrue(panels.indexOf("ticker=new Rac1ShopTicker")<panels.indexOf("presenter=new"));
        assertTrue(source("client/pda/Rac1PdaOriginalSource").contains("return load(lease,main.discKey(),main.blaster(),root.get())"));
    }
    @Test void cursorDispatchIsLimitedToAnAcceptedBrowseMoveOrQuantityChange() throws Exception {
        var screen=source("client/pda/Rac1PdaOriginalScreen");
        int adjust=screen.indexOf("private void adjust(int delta)");
        int move=screen.indexOf("private void moveCatalog(int direction)");
        int keys=screen.indexOf("@Override public boolean keyPressed");
        int release=screen.indexOf("@Override public boolean keyReleased");
        String quantity=screen.substring(adjust,screen.indexOf("private boolean switchable()"));
        String browse=screen.substring(move,keys);
        String input=screen.substring(keys,release).replace("\r\n","\n");
        String cursor="play(Role.CURSOR)";
        assertTrue(browse.contains("if (!switchable() || source==null || error!=null || !commerce.move(direction)) return;"));
        assertTrue(browse.indexOf(cursor)>browse.indexOf("!commerce.move(direction)) return;"));
        assertTrue(quantity.contains("if (command==null) return;"));
        assertTrue(quantity.indexOf(cursor)>quantity.indexOf("if (command==null) return;"));
        assertTrue(quantity.replace("\r\n","\n").contains(
                "if (Rac1PdaOriginalCuePolicy.quantityCursor(heldTicks)) play(Role.CURSOR);\n"
                +"        Rac1PdaClientPackets.send(command);"));
        var init=screen.substring(screen.indexOf("protected void init()"),screen.indexOf("private boolean context()"));
        assertTrue(init.contains("if (InputConstants.isKeyDown(window,key)) flow.activationDown(key);"));
        assertTrue(input.contains("if (flow.activationDown(key)) {\n"
                +"                int direction=key==GLFW.GLFW_KEY_LEFT ? -1:1;\n"
                +"                if (switchable()) moveCatalog(direction);"));
        assertEquals(2,screen.split(java.util.regex.Pattern.quote(cursor),-1).length-1);
    }

    @Test void browseFocusDoesNotInvalidateTheScene() throws Exception {
        var screen=source("client/pda/Rac1PdaOriginalScreen");
        var move=screen.substring(screen.indexOf("private void moveCatalog("),screen.indexOf("@Override public boolean keyPressed"));
        assertFalse(move.contains("dirty=true"),"Arrow focus must not schedule a full scene rebuild on the next draw");
        assertTrue(screen.contains("browseScenes.visible(row)"),"Browse draw must use prepared monitor layers");
        var tick=screen.substring(screen.indexOf("void tick()"),screen.indexOf("private void fail("));
        assertTrue(tick.contains("prepareBrowse();"));
        assertTrue(tick.contains("browseScenes.prepareNext(row"));
        assertTrue(tick.contains("if (!browseWorkDue) return;"));
        assertTrue(tick.indexOf("browseWorkDue=false;")<tick.indexOf("remoteTarget.shell(row)"));
        assertTrue(screen.contains("if (remoteTarget!=null) { remoteTarget.close(); remoteTarget=null; }"));
        assertTrue(screen.contains("catalogPresented=readable && !preparingOffer"));
        assertTrue(screen.contains("displayedRow=new DisplayedRow(layers.row(),texture,blit)"));
    }

    @Test void transactionCueDispatchFollowsAcceptedNonClosingReceipt() throws Exception {
        var screen=source("client/pda/Rac1PdaOriginalScreen");
        var reply=screen.substring(screen.indexOf("public void reply("),screen.indexOf("public boolean isPauseScreen()"));
        int accepted=reply.indexOf("if (!commerce.receive(packet)) return;");
        int closed=reply.indexOf("if (flow.mode()==Rac1PdaClientFlow.Mode.CLOSED) { onClose(); return; }");
        int pending=reply.indexOf("boolean awaitingBuy=flow.awaitingBuy();");
        int policy=reply.indexOf("Rac1PdaOriginalCuePolicy.receipt(previous,awaitingBuy,packet.result().status(),");
        assertTrue(pending>=0 && accepted>pending && closed>accepted && policy>closed);
        assertTrue(reply.contains("deliberateQuote,packet.result().replay());"));
        assertTrue(reply.indexOf("if (cue!=null) play(cue);")>policy);
    }
}
