package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.content.block.Rac1VendorBlockEntity;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpc;
import com.github.giannigr.racmc.presentation.client.Rac1BoltHudLayout;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.games.rac1.asset.pda.Rac1PdaRemoteAudio.Role;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.UUID;
import java.util.EnumMap;
import com.github.giannigr.racmc.gameplay.shop.*;
import org.lwjgl.glfw.GLFW;

/** Per-viewer original menu drawing/input; all commerce goes through server-issued quotes. */
public final class Rac1ShopPreviewScreen extends Screen {
    private static final org.slf4j.Logger LOGGER=org.slf4j.LoggerFactory.getLogger(Rac1ShopPreviewScreen.class);
    private final Object vendor;
    private final Rac1ShopFacing facing;
    private final Path path;
    private final Object cache;
    private final String discKey;
    private final long mediaGeneration;
    private CompletableFuture<Rac1ShopPreviewSource> loading;
    private Rac1ShopPreviewSource source;
    private Rac1ShopCatalogFrame drawnCatalog;
    private record DisplayedCase(ResourceLocation texture,Rac1ShopLayout.Blit blit,int sourceHeight) {
        double sourceX(double x) { return blit.sourceX(x,0,512); }
        double sourceY(double y) { return blit.sourceY(y,0,sourceHeight); }
    }
    private DisplayedCase displayedCase;
    private int walletBottom;
    private Rac1ShopPreviewDrawing.KioskTarget scene;
    private Rac1ShopPreviewDrawing.Presentation drawnUi;
    private final Rac1ShopQuantity quantity;
    private long quantityTicks;
    private int drawnQuantity;
    private Rac1ShopPreviewDrawing.QuantityTarget quantityTarget;
    private ResourceLocation quantityTexture;
    private ResourceLocation texture;
    private ResourceLocation tickerTexture;
    private ResourceLocation presenterTexture;
    private long presenterFrames;
    private Rac1ShopTicker ticker;
    private Rac1ShopTickerDrawing.Target tickerTarget;
    private Rac1ShopActorDrawing.PresenterTarget presenterTarget;
    private UUID textureQuote;
    private String error;
    private final Rac1ShopClientFlow flow;
    private final Rac1CommerceSelection catalog;
    private boolean catalogPresented;
    private final Rac1ShopMouseConfirmation mouseConfirmation=new Rac1ShopMouseConfirmation();
    private final Rac1ShopVoicePlayback voice;
    private Rac1ShopPresenter presenter;
    private boolean pendingVoiceReceipt;
    private boolean dirty=true;
    private int held,heldFrames;
    private final long clickNanos;
    private long sourceReadyNanos,gpuPreparationNanos,gpuPanelsReadyNanos,textureReadyNanos;
    private boolean preparedAtOpen,usableLogged;
    Rac1ShopPreviewScreen(Object vendor,Path path,Object cache,String discKey,UUID token,long clickNanos,
                          Rac1ShopFacing facing) {
        super(Component.literal("Gadgetron"));
        this.vendor=vendor; this.path=path; this.cache=cache; this.discKey=discKey;
        this.facing=facing;
        this.mediaGeneration=RacMcClient.media().generation();
        this.clickNanos=clickNanos;
        boolean landing=vendor instanceof NovalisNpc;
        commerce=new Rac1ShopScreenCommerce(token,landing
                ? Rac1ShopOffer.novalisLandingStock().stream().filter(Rac1ShopOffer::isRegistered).toList()
                : Rac1ShopOffer.registered(false),landing);
        flow=commerce.flow(); catalog=commerce.catalog(); quantity=commerce.quantity();
        // Owner-accepted provisional clock; all sound stays owned by this private screen.
        this.presenterSession=new Rac1ShopPresenterSession(() -> minecraft!=null && minecraft.screen==this
                && error==null && flow.mode()!=Rac1ShopClientFlow.Mode.CLOSED && valid(),
                Rac1ShopVoiceSound.backend(() -> minecraft.getSoundManager()));
        this.voice=presenterSession.voice();
    }
    public UUID token() { return flow.token(); }
    private final Rac1ShopPresenterSession presenterSession;
    private final Rac1ShopScreenCommerce commerce;
    private final EnumMap<Role,Rac1ShopOneShot> cues=new EnumMap<>(Role.class);
    private void stopCue(Role role) {
        var sound=cues.remove(role);
        if (sound!=null) {
            try {
                sound.close();
                minecraft.getSoundManager().stop(sound);
            } catch (RuntimeException failure) {
                LOGGER.warn("Could not stop Gadgetron {} cue",role,failure);
            }
        }
    }
    private void stopCues() {
        for (var role:java.util.List.copyOf(cues.keySet())) stopCue(role);
    }
    private void playCue(Role role,Rac1AudioCatalog.Clip clip) {
        if (clip==null || error!=null || minecraft.screen!=this || !valid() || !minecraft.isWindowActive()) return;
        try {
            stopCue(role);
            var sound=new Rac1ShopOneShot(clip,role);
            cues.put(role,sound);
            minecraft.getSoundManager().play(sound);
        } catch (RuntimeException failure) {
            stopCue(role);
            LOGGER.warn("Original Gadgetron {} cue unavailable",role,failure);
        }
    }
    Object animationTarget() { return valid() ? vendor:null; }
    Rac1ShopFacing facing() { return facing; }
    private boolean compositionVisible() {
        return texture!=null && error==null && Rac1ShopObserverClient.unfolded(vendor,facing);
    }
    public static boolean suppressesWorld(Object drawn) {
        var mc=net.minecraft.client.Minecraft.getInstance();
        return mc.screen instanceof Rac1ShopPreviewScreen shop
                && Rac1ShopAudience.suppressWorld(drawn,shop.vendor,shop.compositionVisible());
    }
    public void reply(Rac1ShopNetwork.Reply packet) {
        if (minecraft==null || minecraft.screen!=this || minecraft.player==null) return;
        var previous=flow.mode();
        long denied=flow.deniedOpening();
        if (commerce.receive(packet,minecraft.player.getPersistentData().getLong("racmcBolts"),quantityTicks,
                () -> { if (source!=null) playCue(Role.PURCHASE,source.purchaseCue()); })) {
            if (flow.deniedOpening()!=denied && source!=null) playCue(Role.DENIED,source.deniedCue());
            if (Rac1ShopPresenter.purchased(previous,flow.mode(),flow.outcome())) {
                if (packet.result().quote().offer()==Rac1ShopOffer.BLASTER) {
                    if (presenter!=null) presenter.purchaseAccepted();
                    else pendingVoiceReceipt=true;
                }
            }
            mouseConfirmation.clear(); catalogPresented=false;
            dirty=true; if (flow.mode()==Rac1ShopClientFlow.Mode.CLOSED) onClose();
        }
    }
    @Override protected void init() {
        displayedCase=null; catalogPresented=false; mouseConfirmation.clear();
        if (loading==null && error==null) Rac1ShopFrameProfile.open();
        KeyMapping.releaseAll();
        if (loading==null && error==null) {
            try {
                loading=Rac1ShopPreviewPreparation.request(path,
                        (com.github.giannigr.racmc.games.rac1.cache.Rac1CacheContent)cache,discKey);
                preparedAtOpen=loading.isDone() && !loading.isCompletedExceptionally();
            } catch (RejectedExecutionException busy) {
                error="Previous preview import still finishing. Esc closes; retry after it finishes.";
            }
        }
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        long profile=Rac1ShopFrameProfile.begin();
        try { tickPanels(); }
        finally { Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.SCREEN_TICK,profile); }
    }
    private void tickPanels() {
        for (var entry:java.util.List.copyOf(cues.entrySet()))
            if (!minecraft.getSoundManager().isActive(entry.getValue())) stopCue(entry.getKey());
        voice.tick();
        if (!valid()) { onClose(); return; }
        refreshCatalog();
        var previous=flow.mode();
        Rac1ShopClientPackets.send(flow.tick());
        if (flow.mode()!=previous) dirty=true;
        if (flow.mode()==Rac1ShopClientFlow.Mode.CLOSED) { onClose(); return; }
        quantityTicks++;
        if (flow.mode()!=Rac1ShopClientFlow.Mode.CONFIRM && flow.mode()!=Rac1ShopClientFlow.Mode.WAIT_QUOTE
                && flow.mode()!=Rac1ShopClientFlow.Mode.WAIT_BUY) quantity.clear();
        if (!minecraft.isWindowActive()) {
            stopCues();
            voice.cancel();
            pendingVoiceReceipt=false;
            if (presenter!=null) presenter.suspend();
            held=0; heldFrames=0; mouseConfirmation.clear(); mouseConfirmation.release();
            displayedCase=null; catalogPresented=false;
        }
        if (held!=0) for (int i=0;i<3;i++) {
            heldFrames++;
            if (heldFrames>47 || heldFrames>15 && heldFrames%8==0) adjust(held);
        }
        if (flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM) {
            var command=commerce.requote(quantityTicks);
            if (command!=null) {
                textureQuote=null; mouseConfirmation.clear();
                Rac1ShopClientPackets.send(command); dirty=true;
            }
        }
        if (source==null && error==null && loading!=null && loading.isDone()) {
            try { source=loading.join(); sourceReadyNanos=System.nanoTime(); }
            catch (CompletionException failure) {
                LOGGER.warn("Selected-disc Gadgetron preview import failed",failure.getCause());
                error="Selected-disc preview unavailable. Close and review import diagnostics.";
            }
        }
        if (source!=null && error==null) {
            try {
                if (ticker==null) {
                    long panelsProfile=Rac1ShopFrameProfile.begin();
                    gpuPreparationNanos=System.nanoTime();
                    scene=new Rac1ShopPreviewDrawing.KioskTarget(source,commerce.stock());
                    var random=new java.util.SplittableRandom(flow.token().getLeastSignificantBits());
                    ticker=new Rac1ShopTicker(source.shop().sceneTables().led(),source.shop().text(),
                            source.shop().sceneTables().tickerIds(),random::nextInt);
                    tickerTarget=new Rac1ShopTickerDrawing.Target(source.led());
                    presenterTarget=new Rac1ShopActorDrawing.PresenterTarget(source);
                    gpuPanelsReadyNanos=System.nanoTime();
                    Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.PANEL_CREATE,panelsProfile);
                    try {
                        presenter=presenterSession.attach(source.presenter().animated().animations(),source.voice(),random::nextInt);
                        if (pendingVoiceReceipt) { presenter.purchaseAccepted(); pendingVoiceReceipt=false; }
                        LOGGER.info("Gadgetron provisional header clock: {} English voices, texture barrier={}",
                                source.voice().clips().size(),presenterTarget.usesTextureBarrier());
                    } catch (IllegalArgumentException unavailable) {
                        voice.cancel();
                        var voiceIssue=source.voice().issue()!=null ? source.voice().issue():unavailable.getMessage();
                        LOGGER.warn("Provisional Gadgetron voice unavailable: {}",voiceIssue);
                    }
                }
                ticker.advance(3);
                long tickerProfile=Rac1ShopFrameProfile.begin();
                var tickerFrame=tickerTarget.frame(ticker.line());
                Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.TICKER,tickerProfile);
                var nextTicker=uploadImage(tickerFrame,"racmc_shop_ticker");
                if (tickerTexture!=null) minecraft.getTextureManager().release(tickerTexture);
                tickerTexture=nextTicker;
                presenterFrames+=3;
                Rac1ShopOrderedGpu.Readback presenterFrame;
                long presenterProfile=Rac1ShopFrameProfile.begin();
                if (presenter!=null) {
                    var frame=presenterSession.tick(3,minecraft.isWindowActive());
                    presenterFrame=presenterTarget.frame(frame.sequence(),frame.seconds());
                } else presenterFrame=presenterTarget.frame(presenterFrames);
                Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.PRESENTER,presenterProfile);
                var nextPresenter=uploadImage(presenterFrame,"racmc_shop_presenter");
                if (presenterTexture!=null) minecraft.getTextureManager().release(presenterTexture);
                presenterTexture=nextPresenter;
            } catch (RuntimeException failure) {
                LOGGER.warn("Original Gadgetron dynamic panel drawing failed",failure);
                error="Menu panel draw failed. Esc closes; pending purchases remain server-authoritative.";
                voice.cancel();
            }
            var q=flow.quote();
            var next=catalogFrame();
            boolean offerRemoved=q!=null && q.offer()!=catalog.offer();
            if (offerRemoved) q=null;
            if (error==null && (!next.equals(drawnCatalog) || dirty)) {
                var uiMode=offerRemoved ? Rac1ShopClientFlow.Mode.BROWSE
                        : quantity.active() && flow.mode()==Rac1ShopClientFlow.Mode.WAIT_QUOTE
                        ? Rac1ShopClientFlow.Mode.CONFIRM:flow.mode();
                var ui=new Rac1ShopPreviewDrawing.Presentation(uiMode,quantity.active() ? 1:q==null ? 1:q.quantity(),
                        quantity.active() ? next.selected().price():q==null ? 0:q.price());
                try {
                    if (!next.equals(drawnCatalog) || !ui.equals(drawnUi)) {
                        long compositionProfile=Rac1ShopFrameProfile.begin();
                        var composed=scene.frame(next,ui);
                        Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.COMPOSITION,compositionProfile);
                        upload(composed);
                        drawnUi=ui; drawnCatalog=next;
                    }
                    if (textureReadyNanos==0) textureReadyNanos=System.nanoTime();
                    dirty=false;
                }
                catch (RuntimeException failure) {
                    LOGGER.warn("Original Gadgetron preview drawing failed",failure);
                    error="Menu draw failed. Esc closes; check inventory/balance for any pending purchase."; voice.cancel(); releaseTexture();
                }
            }
            if (quantity.active() && drawnQuantity!=quantity.desired() && error==null) {
                try {
                    if (quantityTarget==null) quantityTarget=new Rac1ShopPreviewDrawing.QuantityTarget(source);
                    long total=(long)quantity.desired()*catalog.offer().stock().unitPrice(false);
                    var nextQuantity=uploadImage(quantityTarget.frame(quantity.desired(),total,catalog.offer()),"racmc_shop_quantity");
                    if (quantityTexture!=null) minecraft.getTextureManager().release(quantityTexture);
                    quantityTexture=nextQuantity; drawnQuantity=quantity.desired();
                } catch (RuntimeException failure) {
                    LOGGER.warn("Original quantity text drawing failed",failure);
                    error="Quantity draw failed. Esc closes; no predicted purchase."; voice.cancel();
                }
            }
            textureQuote=flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM && q!=null && q.offer()==next.selected().stock()
                    && quantity.matches(q)
                    && (!quantity.active() || drawnQuantity==q.quantity()) && error==null ? q.id():null;
        }
    }
    private Rac1ShopCatalogFrame catalogFrame() {
        var inventory=minecraft.player.getInventory();
        return commerce.frame(key -> key.stock().owns(inventory),quantityTicks);
    }
    private boolean currentCase() {
        return minecraft.screen==this && minecraft.isWindowActive() && valid() && !refreshCatalog()
                && compositionVisible() && displayedCase!=null && displayedCase.texture()==texture
                && drawnUi!=null && drawnUi.mode()==flow.mode() && drawnCatalog.equals(catalogFrame());
    }
    private void activate() {
        if (!catalogPresented || !currentCase()) return;
        switch (flow.mode()) {
            case BROWSE -> {
                Rac1ShopClientPackets.send(commerce.request());
            }
            case CONFIRM -> {
                if (held==0 && quantity.matches(flow.quote()) && flow.quote().id().equals(textureQuote))
                    Rac1ShopClientPackets.send(flow.confirm());
            }
            case DENIED, MAXED, FAILURE -> flow.cancel();
            default -> { }
        }
        dirty=true;
    }
    private void adjust(int delta) {
        if (commerce.adjust(delta)) { textureQuote=null; mouseConfirmation.clear(); dirty=true; }
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (key==GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        if (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER || key==GLFW.GLFW_KEY_SPACE) {
            if (flow.activationDown(key)) activate();
            return true;
        }
        if (key==GLFW.GLFW_KEY_BACKSPACE) { flow.cancel(); mouseConfirmation.clear(); dirty=true; return true; }
        if (key==GLFW.GLFW_KEY_LEFT || key==GLFW.GLFW_KEY_RIGHT) {
            if (flow.activationDown(key)) {
                int direction=key==GLFW.GLFW_KEY_LEFT ? -1:1;
                if (switchable()) moveCatalog(direction);
                else if (held==0) { held=direction; heldFrames=0; adjust(held); }
            }
            return true;
        }
        return true; // never pass movement, attack, look or inventory shortcuts through
    }
    @Override public boolean keyReleased(int key,int scan,int modifiers) {
        flow.release(key);
        if (key==GLFW.GLFW_KEY_LEFT || key==GLFW.GLFW_KEY_RIGHT) { held=0; heldFrames=0; }
        return true;
    }
    @Override public boolean mouseClicked(double mouseX,double mouseY,int button) {
        if (button==0 && !mouseConfirmation.press()) return true;
        if (button!=0 || !currentCase()) return true;
        double x=displayedCase.sourceX(mouseX),y=displayedCase.sourceY(mouseY);
        if (switchable()) {
            var stock=drawnCatalog.stockAt(scene.monitor(5),x,y);
            if (stock!=null) {
                if (commerce.select(stock)) selectionChanged();
                return true;
            }
        }
        if (scene.monitor(3).contains(x,y)) activateMouse();
        else if (scene.monitor(4).contains(x,y)) {
            if (flow.mode()==Rac1ShopClientFlow.Mode.BROWSE || flow.mode()==Rac1ShopClientFlow.Mode.WAIT_QUOTE
                    || flow.mode()==Rac1ShopClientFlow.Mode.UNCERTAIN) onClose();
            else { flow.cancel(); mouseConfirmation.clear(); dirty=true; }
        } else if (flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM) {
            var rect=Rac1ShopPreviewDrawing.popup(source);
            if (rect.contains(x,y)) {
                double px=x-rect.x(),py=y-rect.y();
                if (flow.quote().kind()==Rac1ShopDelivery.Kind.AMMO) {
                    if (py>=40 && py<=68 && px<24) adjust(-1);
                    else if (py>=40 && py<=68 && px>=56) adjust(1);
                } else if (py>=26 && py<56) activateMouse();
                else if (py>=56 && py<88) { flow.cancel(); mouseConfirmation.clear(); dirty=true; }
            }
        }
        return true;
    }
    private void activateMouse() {
        if (!catalogPresented) return;
        if (flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM
                && !mouseConfirmation.approve(flow.quote().id(),net.minecraft.Util.getMillis())) return;
        activate();
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if (button==0) mouseConfirmation.release();
        return true;
    }
    @Override public void mouseMoved(double mouseX,double mouseY) {
        if (displayedCase!=null && displayedCase.texture()==texture && flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM
                && !scene.monitor(3).contains(displayedCase.sourceX(mouseX),displayedCase.sourceY(mouseY)))
            mouseConfirmation.movedOutsideBuy();
    }
    private boolean valid() {
        if (minecraft==null || minecraft.player==null || minecraft.level==null) return false;
        if (vendor instanceof NovalisNpc actor) {
            boolean present=actor.level()==minecraft.level && minecraft.level.getEntity(actor.getId())==actor;
            return lifetime(present,minecraft.level.hasChunkAt(actor.blockPosition()),present && !actor.isRemoved(),
                    actor.canUse(minecraft.player));
        }
        var block=(Rac1VendorBlockEntity)vendor;
        boolean loaded=minecraft.level.hasChunkAt(block.getBlockPos());
        return lifetime(block.getLevel()==minecraft.level,loaded,
                loaded && !block.isRemoved() && minecraft.level.getBlockEntity(block.getBlockPos())==block,
                minecraft.player.canInteractWithBlock(block.getBlockPos(),0));
    }
    private boolean lifetime(boolean sameLevel,boolean loaded,boolean present,boolean reach) {
        return new Rac1ShopPreviewLifetime(minecraft.player.isAlive(),minecraft.player.isSpectator(),
                sameLevel,loaded,present,reach,
                RacMcClient.assets().isReady() && RacMcClient.assets().content().orElse(null)==cache,
                RacMcClient.media().isReady() && !RacMcClient.media().isChecking() && RacMcClient.media().generation()==mediaGeneration
                        && RacMcClient.media().configuredPath().filter(path::equals).isPresent()).open();
    }
    private void upload(Rac1ShopOrderedGpu.Readback frame) {
        var next=uploadImage(frame,"racmc_shop_preview");
        releaseTexture();
        texture=next;
    }
    private ResourceLocation uploadImage(Rac1ShopOrderedGpu.Readback frame,String name) {
        long imageProfile=Rac1ShopFrameProfile.begin();
        var image=new NativeImage(frame.width(),frame.height(),false);
        DynamicTexture dynamic=null;
        try {
            byte[] b=frame.rgba();
            for (int y=0;y<frame.height();y++) for (int x=0;x<frame.width();x++) {
                int at=(y*frame.width()+x)*4;
                image.setPixelRGBA(x,y,((b[at+3]&255)<<24)|((b[at+2]&255)<<16)|((b[at+1]&255)<<8)|(b[at]&255));
            }
            Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.IMAGE_CONVERT,imageProfile);
            long uploadProfile=Rac1ShopFrameProfile.begin();
            try {
                dynamic=new DynamicTexture(image);
                return minecraft.getTextureManager().register(name,dynamic);
            } finally { Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.TEXTURE_UPLOAD,uploadProfile); }
        } catch (RuntimeException | Error failure) {
            if (dynamic!=null) dynamic.close(); else image.close();
            throw failure;
        }
    }
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {
        long profile=Rac1ShopFrameProfile.begin();
        try { renderProfiled(graphics,mouseX,mouseY,partialTick); }
        finally { Rac1ShopFrameProfile.end(Rac1ShopFrameProfile.Stage.GUI_SUBMIT,profile); }
    }
    private void renderProfiled(GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {
        // No vanilla background/slots/buttons stand in for original product art.
        displayedCase=null;
        catalogPresented=false;
        var text=Rac1CommerceScreenText.layout(font,width,height,screenText());
        if (compositionVisible()) {
            int sh=source.pal() ? 448:416;
            var viewport=viewport(sh,text.sceneBottom());
            boolean readable=text.fits() && viewport.width()>=80;
            if (text.fits() && !readable && (switchable() || flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM)) {
                text=Rac1CommerceScreenText.layout(font,width,height,Rac1CommerceScreenText.RESIZE);
                viewport=viewport(sh,text.sceneBottom());
            }
            double scale=viewport.scale();
            int x=viewport.x(),y=viewport.y(),w=viewport.width(),h=viewport.height();
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            graphics.blit(texture,x,y,w,h,0,0,512,sh,512,sh);
            renderStockPulse(graphics,x,y,w/512.0,h/(double)sh);
            if (presenterTexture!=null) {
                var rect=scene.monitor(2);
                graphics.blit(presenterTexture,x+(int)(rect.x()*scale),y+(int)(rect.y()*scale),
                        (int)(rect.width()*scale),(int)(rect.height()*scale),0,0,
                        Math.min(512,(int)Math.ceil(rect.width())),Math.min(128,(int)Math.ceil(rect.height())),512,128);
            }
            if (tickerTexture!=null) {
                var rect=scene.monitor(0);
                graphics.blit(tickerTexture,x+(int)(rect.x()*scale),y+(int)(rect.y()*scale),
                        (int)(rect.width()*scale),(int)(rect.height()*scale),0,0,
                        Math.min(512,(int)Math.ceil(rect.width())),Math.min(128,(int)Math.ceil(rect.height())),512,128);
            }
            if (quantity.active() && quantityTexture!=null && drawnUi!=null && drawnUi.popup()) {
                var rect=Rac1ShopPreviewDrawing.popup(source);
                graphics.blit(quantityTexture,x+(int)(rect.x()*scale),y+(int)(rect.y()*scale),
                        (int)(rect.width()*scale),(int)(rect.height()*scale),0,0,
                        Math.min(512,(int)Math.ceil(rect.width())),Math.min(128,(int)Math.ceil(rect.height())),512,128);
            }
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            displayedCase=new DisplayedCase(texture,Rac1ShopLayout.Blit.scene(viewport),sh);
            catalogPresented=readable && drawnCatalog.selected().stock()==catalog.offer()
                    && drawnUi.mode()==flow.mode();
            UUID reviewed=catalogPresented && flow.mode()==Rac1ShopClientFlow.Mode.CONFIRM
                    && flow.quote()!=null && flow.quote().id().equals(textureQuote) ? textureQuote:null;
            if (reviewed!=null) flow.presented(reviewed);
            mouseConfirmation.presented(reviewed,net.minecraft.Util.getMillis());
            if (!usableLogged) {
                usableLogged=true;
                triggerImmediateNarration(true);
                LOGGER.info("Gadgetron click-to-first-usable submitted ms={} source-observed={} GPU-start={} GPU-panels-ready={} texture-ready={} CPU-prepared-at-open={}; unfold unchanged; not GPU-present timing",
                        (System.nanoTime()-clickNanos)/1e6,(sourceReadyNanos-clickNanos)/1e6,
                        (gpuPreparationNanos-clickNanos)/1e6,(gpuPanelsReadyNanos-clickNanos)/1e6,
                        (textureReadyNanos-clickNanos)/1e6,preparedAtOpen);
            }
        } else mouseConfirmation.clear();
        walletBottom=Rac1BoltHudLayout.commerceTop(text.sceneBottom(),font.lineHeight);
        text.draw(graphics,font);
    }

    private String screenText() {
        if (error!=null) return error;
        if (!compositionVisible()) return "Opening Gadgetron. Esc: close.";
        return switch (flow.mode()) {
            case WAIT_QUOTE -> "Waiting for a quote. Backspace: browse. Esc: close.";
            case WAIT_BUY -> "Waiting for purchase confirmation. Esc: close.";
            case UNCERTAIN -> "Purchase result unknown. Check your inventory and balance before buying again. Esc: close.";
            case DENIED, MAXED, FAILURE -> Rac1CommerceScreenText.failure(flow.outcome());
            case BROWSE -> drawnCatalog.selected().stock()==catalog.offer() && catalog.purchased()
                    ? Rac1CommerceScreenText.purchased("") : "";
            case CONFIRM -> {
                var row=drawnCatalog.selected();
                var quote=flow.quote();
                if (!quantity.matches(quote)) {
                    yield "Updating the quote. Backspace: browse. Esc: close.";
                }
                yield Rac1CommerceScreenText.terms(row.stock(),row.ammo(),quote);
            }
            default -> "";
        };
    }

    @Override public Component getNarrationMessage() {
        var message=getTitle().copy();
        var status=screenText();
        if (!status.isEmpty()) message.append(". ").append(status);
        // Keep the ammo limits available to the narrator without a permanent browse footer.
        if (compositionVisible() && switchable()) {
            var row=drawnCatalog.selected();
            var terms=Rac1CommerceScreenText.terms(row.stock(),row.ammo(),null);
            if (!terms.isEmpty()) message.append(status.isEmpty() ? ". " : " ").append(terms);
        }
        return message;
    }

    private void renderStockPulse(GuiGraphics graphics,int sceneX,int sceneY,double scaleX,double scaleY) {
        // Draw only the two-pixel edge at the same projected monitor-5 pixels as the icon RTT.
        var strip=scene.monitor(5);
        double cell=drawnCatalog.cellScale(strip);
        double x=strip.x()+drawnCatalog.frameX()*cell,y=strip.y();
        int left=sceneX+(int)(x*scaleX),right=sceneX+(int)((x+56*cell)*scaleX);
        int insetLeft=sceneX+(int)((x+2*cell)*scaleX),insetRight=sceneX+(int)((x+54*cell)*scaleX);
        int top=sceneY+(int)((y+2*cell)*scaleY),bottom=sceneY+(int)((y+58*cell)*scaleY);
        int insetTop=sceneY+(int)((y+4*cell)*scaleY),insetBottom=sceneY+(int)((y+56*cell)*scaleY);
        int color=Rac1ShopCatalogFrame.frameColor(presenterFrames);
        graphics.fill(left,top,right,insetTop,color);
        graphics.fill(left,insetBottom,right,bottom,color);
        graphics.fill(left,insetTop,insetLeft,insetBottom,color);
        graphics.fill(insetRight,insetTop,right,insetBottom,color);
    }
    public int walletBottom() { return walletBottom; }

    private Rac1BoltHudLayout.CommerceViewport viewport(int sourceHeight,int bottom) {
        return Rac1BoltHudLayout.commerceViewport(width,Rac1BoltHudLayout.commerceTop(bottom,font.lineHeight),bottom,sourceHeight);
    }
    private boolean switchable() {
        return flow.mode()==Rac1ShopClientFlow.Mode.BROWSE;
    }
    private void moveCatalog(int direction) {
        if (refreshCatalog()) return;
        if (!switchable() || !compositionVisible() || !commerce.move(direction)) return;
        selectionChanged();
    }
    private void selectionChanged() {
        catalogChanged();
        playCue(Role.CURSOR,source.cursorCue());
    }
    private boolean refreshCatalog() {
        var selected=catalog.offer();
        if (minecraft==null || minecraft.player==null
                || !commerce.refresh(key -> key.stock().owns(minecraft.player.getInventory()))) return false;
        if (selected!=catalog.offer()) catalogChanged();
        else {
            catalogPresented=false;
            mouseConfirmation.clear();
            dirty=true;
        }
        return true;
    }
    private void catalogChanged() {
        drawnQuantity=0;
        textureQuote=null; drawnUi=null; catalogPresented=false;
        held=heldFrames=0; mouseConfirmation.clear(); stopCue(Role.DENIED); presenterSession.select(catalog.blaster());
        pendingVoiceReceipt=false;
        dirty=true;
    }
    private void releaseTexture() {
        if (texture!=null) { minecraft.getTextureManager().release(texture); texture=null; }
    }
    @Override public void removed() {
        stopCues();
        if (presenter!=null) { presenter.close(); presenter=null; }
        pendingVoiceReceipt=false;
        voice.close();
        Rac1ShopClientPackets.send(flow.close()); Rac1ShopClientPackets.clear();
        releaseTexture(); source=null; drawnCatalog=null;
        if (scene!=null) { scene.close(); scene=null; }
        if (tickerTexture!=null) { minecraft.getTextureManager().release(tickerTexture); tickerTexture=null; }
        ticker=null;
        if (tickerTarget!=null) { tickerTarget.close(); tickerTarget=null; }
        if (presenterTarget!=null) { presenterTarget.close(); presenterTarget=null; }
        if (presenterTexture!=null) { minecraft.getTextureManager().release(presenterTexture); presenterTexture=null; }
        if (quantityTexture!=null) { minecraft.getTextureManager().release(quantityTexture); quantityTexture=null; }
        if (quantityTarget!=null) { quantityTarget.close(); quantityTarget=null; }
        quantity.clear(); drawnQuantity=0;
        loading=null; // Shared CPU preparation belongs to the selected generation, never this screen.
    }
    @Override public void onClose() {
        stopCues();
        voice.close();
        super.onClose();
    }
}
