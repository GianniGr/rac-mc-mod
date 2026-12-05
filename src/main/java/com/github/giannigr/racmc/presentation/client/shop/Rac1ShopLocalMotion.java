package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.gameplay.shop.Rac1ShopMotion;

/** Shopper-local 20Hz tick clock. World time is server-correctable, not animation time. */
final class Rac1ShopLocalMotion {
    private final Rac1ShopMotion motion=new Rac1ShopMotion();
    private long frame;
    private Rac1ShopMotion.Stamp stamp;
    private Rac1ShopFacing requested,facing;

    Rac1ShopMotion.Stamp tick(Rac1ShopFacing active) {
        if (active!=null) requested=active;
        frame+=3;
        // Each admitted screen has its own facing snapshot. Even a close/reopen between two
        // client ticks must complete the old fold before handing off to the new screen.
        boolean replacing=stamp!=null && active!=facing
                && (stamp.phase()==Rac1ShopMotion.Phase.UNFOLD || stamp.phase()==Rac1ShopMotion.Phase.OPEN);
        var next=motion.update(active!=null && !replacing,frame);
        if (next.phase()==Rac1ShopMotion.Phase.UNFOLD && (stamp==null || stamp.changes()!=next.changes()))
            facing=requested;
        stamp=next;
        return stamp;
    }

    Rac1ShopMotion.Frame display(float partialTick) {
        if (stamp==null) throw new IllegalStateException("Physical motion has not ticked");
        return Rac1ShopMotion.display(stamp.phase(),stamp.startFrame(),frame+partialTick*3.0);
    }
    float yaw(Rac1ShopMotion.Frame sample) { return facing.yaw(sample); }
    boolean openedFor(Rac1ShopFacing active) {
        return active==facing && stamp!=null && stamp.phase()==Rac1ShopMotion.Phase.OPEN;
    }
}
