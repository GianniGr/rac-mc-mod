package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.asset.*;
import com.github.giannigr.racmc.games.rac1.asset.decoy.DecoyGloveArt;
import com.github.giannigr.racmc.games.rac1.asset.doom.DoomMedia;
import com.github.giannigr.racmc.games.rac1.asset.drone.DroneArt;
import com.github.giannigr.racmc.games.rac1.asset.hud.*;
import com.github.giannigr.racmc.games.rac1.asset.mine.MineGloveArt;
import com.github.giannigr.racmc.games.rac1.asset.pyrocitor.PyrocitorMedia;
import com.github.giannigr.racmc.games.rac1.asset.ryno.RynoArt;
import com.github.giannigr.racmc.games.rac1.asset.shop.*;
import com.github.giannigr.racmc.games.rac1.asset.taunter.TaunterMedia;
import com.github.giannigr.racmc.games.rac1.asset.tesla.TeslaClawArt;
import com.github.giannigr.racmc.games.rac1.asset.visibomb.VisibombMedia;
import com.github.giannigr.racmc.games.rac1.asset.walloper.WalloperArt;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.presentation.client.devastator.Rac1DevastatorShopArt;
import com.github.giannigr.racmc.games.rac1.disc.*;
import com.github.giannigr.racmc.games.rac1.iso.*;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.file.Path;
import java.util.*;
import com.github.giannigr.racmc.games.rac1.cache.shop.Rac1ShopCacheStore;
import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.*;

/** Selected-disc preview data; optional reuse of existing RACSHOP payload, never a schema extension or voice cache. */
public record Rac1ShopPreviewSource(boolean pal,Rac1ShopAssets shop,Rac1AnimatedAsset body,
        Rac1ShopNormalGeometry normal,byte[] font,List<Pixels> textures,List<Pixels> icons,
        Rac1ShopSceneLightSource light,Rac1ShopPrototypeTextIds ids,Rac1ShopText text,
        Rac1ShopPreviewOffer.Facts facts,Rac1ShopUiSource ui,Rac1ShopNormalGeometry popup,Pixels led,
        Actor product,Actor presenter,Actor ammo,Rac1ShopPresentationSource presentation,Rac1ShopVoiceData voice,
        Rac1AudioCatalog.Clip cursorCue,Rac1AudioCatalog.Clip deniedCue,Rac1AudioCatalog.Clip purchaseCue,
        Map<Rac1ShopOffer,Showcase> showcases) {
    public record Actor(int id,Rac1AnimatedAsset animated,Rac1ShopNormalGeometry normal,List<Pixels> textures) {
        public Actor { textures=List.copyOf(textures); }
    }
    public record Pixels(int width,int height,byte[] rgba) {}
    record Showcase(Actor product,Actor ammo,List<Pixels> icons,byte[] name,float[] panel,float[] holograms) {}

    public Rac1ShopPreviewSource { showcases=Map.copyOf(showcases); }
    Showcase showcase(Rac1ShopOffer offer) {
        return Objects.requireNonNull(showcases.get(offer),"Missing Gadgetron source for " + offer);
    }
    private static final org.slf4j.Logger LOGGER=org.slf4j.LoggerFactory.getLogger(Rac1ShopPreviewSource.class);
    /** Runtime fast path: only a manager-issued capability, not cache metadata, replaces repeat verification. */
    public static Rac1ShopPreviewSource load(Rac1MediaLease lease,String expectedDiscKey,Rac1AnimatedAsset mainProduct,
                                             Path cacheRoot,Rac1ShopImportProfile profileTimes) throws Exception {
        lease.checkValid();
        if (!lease.discKey().equals(expectedDiscKey)) throw new AssetFormatException("Shop lease/main cache mismatch");
        var source=readValidated(lease,expectedDiscKey,mainProduct,profileTimes,cacheRoot);
        lease.checkValid();
        return source;
    }
    /** PDA remote graphics only. Its independently verified cue importer owns sound; no spoken data read. */
    public static Rac1ShopPreviewSource loadRemoteGraphics(Rac1MediaLease lease,String expectedDiscKey,
                                                          Rac1AnimatedAsset mainProduct,Path cacheRoot) throws Exception {
        lease.checkValid();
        if (!lease.discKey().equals(expectedDiscKey)) throw new AssetFormatException("PDA graphics lease/main cache mismatch");
        var source=readValidated(lease,expectedDiscKey,mainProduct,Rac1ShopImportProfile.disabled(),cacheRoot,false);
        lease.checkValid(); return source;
    }
    public static Rac1ShopPreviewSource load(Path path,String expectedDiscKey) throws Exception {
        return load(path,expectedDiscKey,null);
    }
    /** Runtime reuses the main-cache weapon; the source fixture may import it in memory. */
    public static Rac1ShopPreviewSource load(Path path,String expectedDiscKey,Rac1AnimatedAsset mainProduct) throws Exception {
        return load(path,expectedDiscKey,mainProduct,Rac1ShopImportProfile.disabled());
    }
    public static Rac1ShopPreviewSource load(Path path,String expectedDiscKey,Rac1AnimatedAsset mainProduct,
                                             Rac1ShopImportProfile profileTimes) throws Exception {
        var validator=new Rac1DiscValidator();
        try (var outcome=profileTimes.measure("disc-validation",() -> validator.inspect(path))) {
            if (!outcome.isSupported()) throw new AssetFormatException("Unsupported selected preview disc");
            return readValidated(outcome.image(),expectedDiscKey,mainProduct,profileTimes);
        }
    }
    /** Measurement seam only. Runtime still validates through load(Path,...), with no lease/bypass installed. */
    static Rac1ShopPreviewSource readValidated(Rac1DiscImage validated,String expectedDiscKey,
                                               Rac1AnimatedAsset mainProduct,Rac1ShopImportProfile profileTimes) throws Exception {
        return readValidated(validated,expectedDiscKey,mainProduct,profileTimes,null);
    }
    private static Rac1ShopPreviewSource readValidated(Rac1DiscImage validated,String expectedDiscKey,
                                                Rac1AnimatedAsset mainProduct,Rac1ShopImportProfile profileTimes,Path cacheRoot) throws Exception {
        return readValidated(validated,expectedDiscKey,mainProduct,profileTimes,cacheRoot,true);
    }
    private static Rac1ShopPreviewSource readValidated(Rac1DiscImage validated,String expectedDiscKey,
                                                Rac1AnimatedAsset mainProduct,Rac1ShopImportProfile profileTimes,Path cacheRoot,
                                                boolean spokenVendor) throws Exception {
            var validator=new Rac1DiscValidator();
            var image=profileTimes.image(validated);
            var profile=validator.catalog().profiles().stream().filter(p -> p.revision()==image.revision()).findFirst().orElseThrow();
            if (!Rac1DiscIdentity.key(image.revision(),profile).equals(expectedDiscKey))
                throw new AssetFormatException("Preview selected disc/main cache mismatch");
            boolean pal=image.revision()==Rac1DiscRevision.PAL_V2_00;
            var level=profileTimes.measure("level-read-decode",() -> Rac1LevelAssets.load(image,1));
            var shop=shop(validated,image,level,profile.imageSha1(),cacheRoot,profileTimes);
            var body=profileTimes.measure("body-conversion",() -> Rac1AssetExtractor.readAnimatedAsset(level,11));
            byte[] toc=Rac1DiscTables.read(image).bytes();
            byte[] header=image.readBytes(Rac1DiscTables.of(toc).levelSector(1)*2048,0x2434);
            long base=word(header,8)*2048L;
            byte[] container=image.readBytes(base,0x58);
            int offset=word(container,0),size=word(container,4);
            if (offset<0 || size<=0 || size>4*1024*1024) throw new AssetFormatException("Preview overlay bounds");
            byte[] overlay=image.readBytes(base+offset,size);
            if (WadDecoder.isWad(overlay)) overlay=WadDecoder.decode(overlay,-1);
            int field=pal ? 0x18:0x10;
            byte[] gameplay=WadDecoder.decode(sectors(image,header,field,8*1024*1024),-1);
            var ids=Rac1ShopPrototypeTextIds.read(overlay,pal);
            var ui=Rac1ShopUiSource.read(overlay,pal);
            Rac1ShopPreviewOffer.verifyOriginalAmmoPrograms(overlay,pal);
            int strip=pal ? 0x2b2e28:0x2b1c10;
            int[] offsets={0x70,0x138,0x13c,0x140};
            int[] expected={0x2413000c,0x24060006,0x24070030,0x24080030};
            for (int i=0;i<offsets.length;i++)
                if (word(Rac1HudImporter.overlayRange(overlay,strip+offsets[i],4),0)!=expected[i])
                    throw new AssetFormatException("Original one-offer icon-strip placement mismatch");
            byte[] allText=sectors(image,toc,0x1528,8*1024*1024);
            if (WadDecoder.isWad(allText)) allText=WadDecoder.decode(allText,-1);
            List<Pixels> textures=new ArrayList<>();
            var entry=level.coreIndex().mobyClass(11);
            var metadata=MobyClassReader.of(level.classBlob(entry.offset())).readMaterialMetadata();
            for (var packet:metadata.packets()) if (!packet.metal())
                for (var material:packet.materials()) if (material.clamp()!=0)
                    throw new AssetFormatException("Preview normal texture address mismatch");
            for (int slot:entry.textureSlots()) {
                if (textures.size()==body.textures().length) break;
                var t=level.coreIndex().mobyTextures().get(slot&255);
                textures.add(new Pixels(t.width(),t.height(),raw(level.coreData(),
                        Math.addExact(level.coreIndex().texturesBase(),t.pixelOffset()),t.width(),t.height(),level.gsRam(),t.paletteOffset())));
            }
            byte[] index=level.coreIndex().bytes(),core=level.coreData();
            int table=word(index,0x5c),fxbase=word(index,0x68),at=table+2*16;
            if (word(index,0x58)<=2) throw new AssetFormatException("Preview font absent");
            int w=word(index,at+8),h=word(index,at+12);
            if (w!=256 || h!=128) throw new AssetFormatException("Preview font dimensions");
            byte[] font=raw(core,Math.addExact(fxbase,word(index,at+4)),w,h,core,Math.addExact(fxbase,word(index,at)));
            var required=new HashSet<>(ids.required()); required.addAll(ui.required()); required.addAll(Set.of(20039,20317));
            var sprites=profileTimes.measure("hud-icons-read-decode-convert",() -> Hud.read(image,toc));
            var blasterIcons=sprites.frames(60015,5,32,32);
            var led=sprites.frames(59701,1,64,64).getFirst();
            var showcases=new EnumMap<>(Map.ofEntries(
                    Map.entry(Rac1ShopOffer.BOMB_AMMO,bomb(level,overlay,pal,sprites,allText,spokenVendor)),
                    Map.entry(Rac1ShopOffer.DEVASTATOR,devastator(level,overlay,pal,sprites,allText)),
                    Map.entry(Rac1ShopOffer.PYROCITOR,arsenal(Rac1ShopOffer.PYROCITOR,PyrocitorMedia.ITEM_ID,
                            PyrocitorMedia.AMMO_CLASS,level,overlay,pal,sprites,allText,PyrocitorMedia.readWeapon(level))),
                    Map.entry(Rac1ShopOffer.TESLA_CLAW,arsenal(Rac1ShopOffer.TESLA_CLAW,19,TeslaClawArt.AMMO_CLASS,
                            level,overlay,pal,sprites,allText,TeslaClawArt.held(level))),
                    Map.entry(Rac1ShopOffer.MINE_GLOVE,arsenal(Rac1ShopOffer.MINE_GLOVE,MineGloveArt.ITEM_ID,
                            MineGloveArt.AMMO_CLASS,level,overlay,pal,sprites,allText,
                            Rac1AssetExtractor.readGadgetAsset(level,MineGloveArt.GLOVE_CLASS))),
                    Map.entry(Rac1ShopOffer.GLOVE_OF_DOOM,arsenal(Rac1ShopOffer.GLOVE_OF_DOOM,DoomMedia.ITEM_ID,
                            DoomMedia.AMMO_CLASS,level,overlay,pal,sprites,allText,DoomMedia.readGlove(level))),
                    Map.entry(Rac1ShopOffer.DECOY_GLOVE,arsenal(Rac1ShopOffer.DECOY_GLOVE,DecoyGloveArt.ITEM_ID,
                            DecoyGloveArt.AMMO_CLASS,level,overlay,pal,sprites,allText,DecoyGloveArt.glove(level))),
                    Map.entry(Rac1ShopOffer.DRONE_DEVICE,drone(level,overlay,pal,sprites,allText)),
                    Map.entry(Rac1ShopOffer.VISIBOMB_GUN,arsenal(Rac1ShopOffer.VISIBOMB_GUN,VisibombMedia.ITEM_ID,
                            VisibombMedia.AMMO_CLASS,level,overlay,pal,sprites,allText,VisibombMedia.readWeapon(level))),
                    Map.entry(Rac1ShopOffer.RYNO_AMMO,arsenal(Rac1ShopOffer.RYNO_AMMO,RynoArt.ITEM_ID,
                            RynoArt.AMMO_CLASS,level,overlay,pal,sprites,allText,
                            Rac1AssetExtractor.readGadgetAsset(level,RynoArt.LAUNCHER_CLASS)))));
            if (spokenVendor) {
                showcases.put(Rac1ShopOffer.WALLOPER,weaponOnly(Rac1ShopOffer.WALLOPER,WalloperArt.ITEM,
                        WalloperArt.held(level),level,overlay,pal,sprites,allText));
                showcases.put(Rac1ShopOffer.TAUNTER,weaponOnly(Rac1ShopOffer.TAUNTER,TaunterMedia.ITEM,
                        TaunterMedia.held(level),level,overlay,pal,sprites,allText));
            }
            var cues=spokenVendor ? Rac1ShopKioskCues.optional(image,level):new Rac1ShopKioskCues.Clips(null,null,null);
            return new Rac1ShopPreviewSource(pal,shop,body,profileTimes.measure("normal-body",() -> Rac1ShopNormalGeometry.read(level,11)),font,
                    List.copyOf(textures),blasterIcons,Rac1ShopSceneLightSource.read(overlay,pal,gameplay,profile.imageSha1()),
                    ids,Rac1ShopText.read(allText,0,required),Rac1ShopPreviewOffer.Facts.read(overlay,pal),ui,Rac1ShopNormalGeometry.read(level,1137),
                    led,
                    profileTimes.measure("product-conversion",() -> actor(level,168,mainProduct==null ? Rac1AssetExtractor.readGadgetAsset(level,168):mainProduct)),
                    profileTimes.measure("presenter-conversion",() -> actor(level,12,shop.models().salesman())),
                    profileTimes.measure("ammo-conversion",() -> actor(level,1006,null)),Rac1ShopPresentationSource.read(overlay,pal),
                      spokenVendor ? Rac1ShopVoiceData.read(image,toc,overlay,pal):null,
                      cues.cursor(),cues.denied(),cues.purchased(),showcases);
    }
    private static Rac1ShopAssets shop(Rac1DiscImage validated,Rac1DiscImage image,Rac1LevelAssets level,
                                       String sha1,Path root,Rac1ShopImportProfile profile) throws Exception {
        Rac1ShopCacheStore store=root==null ? null:new Rac1ShopCacheStore(root);
        boolean corrupt=false;
        if (store!=null) try {
            var cached=profile.measure("shop-sidecar-read",() -> store.read(sha1,0));
            if (cached.isPresent()) return cached.get();
        } catch (java.io.IOException unavailable) {
            corrupt=true;
            LOGGER.warn("Optional shop sidecar unavailable; preserving it and importing in memory: {}",unavailable.toString());
        }
        var imported=profile.measure("shop-import",() -> Rac1ShopImporter.read(image,level,sha1,0));
        if (store!=null && !corrupt) {
            if (validated instanceof Rac1MediaLease lease) lease.checkValid();
            try {
                profile.measure("shop-sidecar-write",() -> { store.write(imported); return null; });
            } catch (java.io.IOException unavailable) {
                LOGGER.warn("Optional shop sidecar write failed; retaining usable in-memory assets: {}",unavailable.toString());
            }
        }
        return imported;
    }
    private static Actor actor(Rac1LevelAssets level,int id,Rac1AnimatedAsset animated) throws Exception {
        return actor(level,id,animated,Rac1ShopNormalGeometry.read(level,id));
    }
    /** Shares the verified kiosk texture path with the Devastator art producer. */
    public static Actor actor(Rac1LevelAssets level,int id,Rac1AnimatedAsset animated,Rac1ShopNormalGeometry normal)
            throws Exception {
        if (animated!=null && animated.classNumber()!=id) throw new AssetFormatException("Shop actor/main cache identity mismatch");
        var entry=level.coreIndex().mobyClass(id);
        List<Pixels> textures=new ArrayList<>();
        for (int slot:entry.textureSlots()) {
            if (textures.size()==entry.textureCount()) break;
            var t=level.coreIndex().mobyTextures().get(slot&255);
            if ((id==BombGloveArt.GLOVE_CLASS || id==BombGloveArt.AMMO_CLASS)
                    && (entry.textureCount()!=1 || t.width()!=64 || t.height()!=64))
                throw new AssetFormatException("Unexpected Novalis item-10 showcase texture: class "+id);
            textures.add(new Pixels(t.width(),t.height(),raw(level.coreData(),
                    Math.addExact(level.coreIndex().texturesBase(),t.pixelOffset()),t.width(),t.height(),level.gsRam(),t.paletteOffset())));
        }
        return new Actor(id,animated,normal,textures);
    }
    private static Showcase devastator(Rac1LevelAssets level,byte[] overlay,boolean pal,Hud sprites,byte[] text)
            throws Exception {
        var art=Rac1DevastatorShopArt.read(level,overlay,pal);
        float[] holograms=new float[20];
        System.arraycopy(art.ammoHolo(),0,holograms,0,8);
        System.arraycopy(art.weaponHolo(),0,holograms,8,12);
        return new Showcase(art.launcher(),art.ammo(),sprites.frames(Rac1DevastatorShopArt.ICON,5,32,32),
                Rac1ShopText.read(text,0,Set.of(art.nameId())).get(art.nameId()),art.panel(),holograms);
    }
    private static Showcase bomb(Rac1LevelAssets level,byte[] overlay,boolean pal,Hud sprites,byte[] text,
                                 boolean placed) throws Exception {
        int item=10,delta=pal ? 0x280:0;
        int definition=(pal ? 0x179fc0:0x179f40)+item*0x4c;
        byte[] entry=Rac1HudImporter.overlayRange(overlay,definition,0x4c);
        int name=shortAt(entry,0),icon=shortAt(entry,0x38);
        if (name!=20040 || shortAt(entry,0x10)!=BombGloveArt.GLOVE_CLASS || icon!=60010)
            throw new AssetFormatException("Gadgetron item-10 definition differs from verified source");
        float[] panel=new float[8],holograms=new float[20];
        vectors(Rac1HudImporter.overlayRange(overlay,0x1c8d90+delta+item*0x30,32),panel,0,8);
        Actor ammoActor=null;
        if (placed) {
            byte[] ammo=Rac1HudImporter.overlayRange(overlay,0x1c9480+delta+item*0x40,36);
            if (word(ammo,32)!=BombGloveArt.AMMO_CLASS)
                throw new AssetFormatException("Gadgetron item-10 ammo display class mismatch");
            vectors(ammo,holograms,0,8);
            // Weapon placement has a 0x30 stride, independent of the 0x40 ammo table.
            vectors(Rac1HudImporter.overlayRange(overlay,0x1c9db0+delta+item*0x30,48),holograms,8,12);
            ammoActor=actor(level,BombGloveArt.AMMO_CLASS,null);
        }
        var glove=Rac1AssetExtractor.readGadgetAsset(level,BombGloveArt.GLOVE_CLASS);
        if (glove.skeleton().jointCount()!=17 || Arrays.stream(glove.animations())
                .noneMatch(clip -> clip.name().equals("sequence_1") && clip.keyCount()==1))
            throw new AssetFormatException("Gadgetron item-10 frozen class-192 pose unavailable");
        return new Showcase(actor(level,BombGloveArt.GLOVE_CLASS,glove),ammoActor,
                sprites.frames(icon,5,32,32),Rac1ShopText.read(text,0,Set.of(name)).get(name),panel,holograms);
    }

    private static Showcase arsenal(Rac1ShopOffer offer,int item,int ammoClass,Rac1LevelAssets level,byte[] overlay,
                                     boolean pal,Hud sprites,byte[] text,Rac1AnimatedAsset weapon) throws Exception {
        int weaponClass=weapon.classNumber();
        int delta=pal ? 0x280:0;
        var entry=Rac1HudImporter.overlayRange(overlay,(pal ? 0x179fc0:0x179f40)+item*0x4c,0x4c);
        var price=Rac1HudImporter.overlayRange(overlay,0x1c4530+delta+item*24,24);
        var ammo=Rac1HudImporter.overlayRange(overlay,0x1c9480+delta+item*0x40,36);
        int name=shortAt(entry,0),icon=shortAt(entry,0x38);
        var stock=offer.stock();
        if (name==0 || word(entry,0x10)!=weaponClass || icon!=60000+item
                || shortAt(entry,0x3a)!=ammoClass || word(ammo,32)!=ammoClass
                || !offer.ammoOnly() && (word(price,0)!=stock.weaponPrice() || shortAt(price,18)!=stock.weaponFill())
                || shortAt(price,8)!=stock.unitPrice(false)
                || shortAt(price,10)!=stock.unitPrice(true) || shortAt(price,12)!=stock.pickupUnits()
                || shortAt(price,14)!=stock.cap())
            throw new AssetFormatException("Original Gadgetron item "+item+" actor or stock mismatch");
        float[] panel=new float[8],holograms=new float[20];
        vectors(Rac1HudImporter.overlayRange(overlay,0x1c8d90+delta+item*0x30,32),panel,0,8);
        vectors(ammo,holograms,0,8);
        vectors(Rac1HudImporter.overlayRange(overlay,0x1c9db0+delta+item*0x30,48),holograms,8,12);
        boolean visibomb=item==VisibombMedia.ITEM_ID;
        if (Arrays.stream(weapon.animations()).noneMatch(clip -> clip.name().equals("sequence_1")
                && clip.keyCount()==(visibomb ? 31 : 1)))
            throw new AssetFormatException("Missing original Gadgetron pose for item "+item);
        var posedAmmo=offer.ammoOnly() ? Rac1AssetExtractor.readAnimatedAsset(level,ammoClass) : null;
        return new Showcase(actor(level,weaponClass,weapon),actor(level,ammoClass,posedAmmo),
                sprites.frames(icon,visibomb || offer.ammoOnly() ? 4:5,32,32),
                Rac1ShopText.read(text,0,Set.of(name)).get(name),panel,holograms);
    }

    private static Showcase drone(Rac1LevelAssets level,byte[] overlay,boolean pal,Hud sprites,byte[] text) throws Exception {
        int item=DroneArt.ITEM_ID,delta=pal ? 0x280:0;
        var entry=Rac1HudImporter.overlayRange(overlay,(pal ? 0x179fc0:0x179f40)+item*0x4c,0x4c);
        var price=Rac1HudImporter.overlayRange(overlay,0x1c4530+delta+item*24,24);
        var ammo=Rac1HudImporter.overlayRange(overlay,0x1c9480+delta+item*0x40,36);
        int name=shortAt(entry,0);
        var stock=Rac1ShopOffer.DRONE_DEVICE.stock();
        if (name!=20034 || word(entry,0x10)!=DroneArt.HELD_CLASS || shortAt(entry,0x38)!=DroneArt.ICON
                || shortAt(entry,0x3a)!=DroneArt.AMMO_CLASS || word(ammo,32)!=DroneArt.AMMO_CLASS
                || word(price,0)!=stock.weaponPrice() || shortAt(price,8)!=stock.unitPrice(false)
                || shortAt(price,10)!=stock.unitPrice(true) || shortAt(price,12)!=stock.pickupUnits()
                || shortAt(price,14)!=stock.cap() || shortAt(price,18)!=stock.weaponFill())
            throw new AssetFormatException("Original Gadgetron Drone Device actor or stock mismatch");
        float[] panel=new float[8],holograms=new float[20];
        vectors(Rac1HudImporter.overlayRange(overlay,0x1c8d90+delta+item*0x30,32),panel,0,8);
        vectors(ammo,holograms,0,8);
        vectors(Rac1HudImporter.overlayRange(overlay,0x1c9db0+delta+item*0x30,48),holograms,8,12);
        return new Showcase(actor(level,DroneArt.DRONE_CLASS,DroneArt.readDrone(level)),
                actor(level,DroneArt.AMMO_CLASS,DroneArt.readAmmo(level)),
                sprites.frames(DroneArt.ICON,DroneArt.ICON_FRAMES,32,32),
                Rac1ShopText.read(text,0,Set.of(name)).get(name),panel,holograms);
    }

    private static Showcase weaponOnly(Rac1ShopOffer offer,int item,Rac1AnimatedAsset weapon,Rac1LevelAssets level,
                                       byte[] overlay,boolean pal,Hud sprites,byte[] text) throws Exception {
        int delta=pal ? 0x280:0;
        var entry=Rac1HudImporter.overlayRange(overlay,(pal ? 0x179fc0:0x179f40)+item*0x4c,0x4c);
        var price=Rac1HudImporter.overlayRange(overlay,0x1c4530+delta+item*24,24);
        int name=shortAt(entry,0),icon=shortAt(entry,0x38);
        if (name==0 || word(entry,0x10)!=weapon.classNumber() || icon!=60000+item
                || word(price,0)!=offer.stock().weaponPrice())
            throw new AssetFormatException("Original Gadgetron weapon-only item "+item+" actor or stock mismatch");
        float[] panel=new float[8],holograms=new float[20];
        vectors(Rac1HudImporter.overlayRange(overlay,0x1c8d90+delta+item*0x30,32),panel,0,8);
        vectors(Rac1HudImporter.overlayRange(overlay,0x1c9db0+delta+item*0x30,48),holograms,8,12);
        return new Showcase(actor(level,weapon.classNumber(),weapon),null,sprites.frames(icon,2,32,32),
                Rac1ShopText.read(text,0,Set.of(name)).get(name),panel,holograms);
    }
    private static void vectors(byte[] source,float[] destination,int start,int count) throws Exception {
        for (int i=0;i<count;i++) {
            float v=Float.intBitsToFloat(word(source,i*4));
            if (!Float.isFinite(v) || Math.abs(v)>100) throw new AssetFormatException("Invalid vendor placement");
            destination[start+i]=v;
        }
    }
    private record Hud(byte[] header,byte[][] banks,Rac1HudBankDecoder decoder) {
        static Hud read(Rac1DiscImage image,byte[] toc) throws Exception {
            byte[] header=sectors(image,toc,0x14f8,64*1024);
            byte[][] banks=new byte[5][];
            for (int i=0;i<5;i++)
                banks[i]=WadDecoder.decode(sectors(image,toc,0x1500+i*8,4*1024*1024),word(header,0x54+i*4));
            return new Hud(header,banks,new Rac1HudBankDecoder(header,banks));
        }
        List<Pixels> frames(int id,int count,int width,int height) throws Exception {
            // Validate all table/page references with the established reader before the raw-alpha path.
            var decoded=decoder.decode(id);
            if (decoded.size()!=count) throw new AssetFormatException("Preview original HUD "+id+" frame count: "+decoded.size());
            int definitions=word(header,4),frames=word(header,8),palettes=word(header,12),images=word(header,16);
            for (int at=definitions;at<frames;at+=8) if (shortAt(header,at)==id) {
                int first=shortAt(header,at+4);
                List<Pixels> result=new ArrayList<>();
                for (int i=0;i<count;i++) {
                    int p=shortAt(header,frames+(first+i)*4),t=shortAt(header,frames+(first+i)*4+2);
                    int pb=bank(header,0x14,p),tb=bank(header,0x34,t);
                    int pp=word(header,palettes+p*8)&0x7fffffff,tp=word(header,images+t*8)&0x7fffffff;
                    int w=decoded.get(i).width(),h=decoded.get(i).height();
                    if (w!=width || h!=height) throw new AssetFormatException("Preview original HUD dimensions");
                    result.add(new Pixels(w,h,raw(banks[tb],tp,w,h,banks[pb],pp)));
                }
                return List.copyOf(result);
            }
            throw new AssetFormatException("Preview original icons absent");
        }
    }
    private static int bank(byte[] header,int ends,int page) throws Exception {
        for (int i=0;i<5;i++) if (page<word(header,ends+i*4)) return i;
        throw new AssetFormatException("Preview HUD page bank");
    }
    private static int shortAt(byte[] b,int at) throws Exception { range(b,at,2); return (b[at]&255)|((b[at+1]&255)<<8); }
    private static byte[] sectors(Rac1DiscImage image,byte[] table,int at,int limit) throws Exception {
        int sector=word(table,at),count=word(table,at+4);
        if (sector<=0 || count<=0 || count>limit/2048) throw new AssetFormatException("Preview sector bounds");
        return image.readSectors(sector,count);
    }
    private static byte[] raw(byte[] pixels,int offset,int w,int h,byte[] palette,int paletteOffset) throws Exception {
        var decoded=Rac1HudBankDecoder.indexed(pixels,offset,w,h,palette,paletteOffset);
        byte[] argb=decoded.pixels(),rgba=new byte[argb.length];
        for (int i=0;i<argb.length;i+=4) {
            int index=pixels[offset+i/4]&255,slot=(index&~24)|((index&8)<<1)|((index&16)>>1);
            rgba[i]=argb[i+1]; rgba[i+1]=argb[i+2]; rgba[i+2]=argb[i+3]; rgba[i+3]=palette[paletteOffset+slot*4+3];
        }
        return rgba;
    }
}
