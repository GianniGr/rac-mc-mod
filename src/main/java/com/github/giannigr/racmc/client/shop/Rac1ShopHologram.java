package com.github.giannigr.racmc.client.shop;

import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import java.util.*;

/** Source hologram roles plus one cut-view fit correction; never player item/grip transforms. */
public final class Rac1ShopHologram {
    private Rac1ShopHologram() {}
    public record Transform(float[] rotation,float[] position) {}
    public static Transform placement(Rac1ShopPreviewSource source,Rac1ShopPreviewOffer offer) {
        if (offer.stock()==Rac1ShopOffer.DEVASTATOR) {
            var art=source.devastator().art();
            var placement=offer.ammo() ? art.ammoHolo():art.weaponHolo();
            return offer.ammo() ? placement(placement,0,-1):placement(placement,4,0);
        }
        float[] h=source.shop().sceneTables().blasterHolograms();
        boolean ammo=offer.ammo();
        var transform=placement(h,ammo ? 0:12,ammo ? -1:8);
        float[] rotation=transform.rotation(),position=transform.position();
        if (!ammo) {
            var actor=source.product();
            var mesh=Rac1ShopActorDrawing.pose(actor,Rac1ShopActorDrawing.initial(actor),0);
            var used=new BitSet();
            for (var t:mesh.triangles()) if (!Rac1ShopActorDrawing.degenerate(mesh,t)) {
                used.set(t.a()); used.set(t.b()); used.set(t.c());
            }
            float min=Float.POSITIVE_INFINITY,max=Float.NEGATIVE_INFINITY;
            for (int i=used.nextSetBit(0);i>=0;i=used.nextSetBit(i+1)) {
                var v=mesh.vertices().get(i);
                float y=Rac1ShopActorDrawing.rotate(rotation,v.x(),v.y(),v.z())[1]+position[1];
                min=Math.min(min,y); max=Math.max(max,y);
            }
            // The weapon mesh is asymmetric about its authored pivot. Fit its drawn horizontal
            // extent over the pad's Y=0 axis; preserve source height, depth, rotation and all ammo offsets.
            position=centerHorizontal(position,min,max,0);
        }
        return new Transform(rotation,position);
    }
    private static Transform placement(float[] record,int offset,int postOffset) {
        float[] rotation={record[offset],record[offset+1],0}; // First source spin frame.
        float[] position={-1+record[offset+4],.05f+record[offset+5],1.3f+record[offset+6]};
        if (postOffset>=0) {
            var shift=Rac1ShopActorDrawing.rotate(rotation,record[postOffset],record[postOffset+1],record[postOffset+2]);
            for (int i=0;i<3;i++) position[i]+=shift[i];
        }
        return new Transform(rotation,position);
    }
    public static float[] centerHorizontal(float[] position,float min,float max,float axis) {
        if (position.length!=3 || !Float.isFinite(min) || !Float.isFinite(max) || min>max || !Float.isFinite(axis))
            throw new IllegalArgumentException("Invalid hologram horizontal extent");
        float[] fitted=position.clone();
        fitted[1]+=axis-(min+max)*.5f;
        return fitted;
    }
}
