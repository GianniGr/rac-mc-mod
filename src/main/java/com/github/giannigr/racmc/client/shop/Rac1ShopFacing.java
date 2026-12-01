package com.github.giannigr.racmc.client.shop;

import com.github.giannigr.racmc.shop.Rac1ShopMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

/** Viewer-local yaw in block coordinates; the class-11 cut camera sees its +X face. */
record Rac1ShopFacing(float radians) {
    static final double ANCHOR=.5; // Grounded horizontal center of Rac1VendorFit.inWorld().
    private static final float TURN_SECONDS=8/60f;
    private static final float FOLD_SECONDS=40/60f;

    static Rac1ShopFacing toward(int blockX,int blockZ,double playerX,double playerZ) {
        double x=playerX-(blockX+ANCHOR),z=playerZ-(blockZ+ANCHOR);
        if (!Double.isFinite(x) || !Double.isFinite(z) || Math.hypot(x,z)<1e-4)
            return new Rac1ShopFacing(0);
        // The import's (x,z,-y) leaves +X as front; positive MC Y rotation sends +X toward -Z.
        return new Rac1ShopFacing((float)-Math.atan2(z,x));
    }

    float yaw(Rac1ShopMotion.Frame frame) {
        float progress=switch (frame.phase()) {
            case CLOSED -> 0;
            case UNFOLD -> frame.seconds()/TURN_SECONDS;
            case OPEN,POWER_OFF -> 1;
            case FOLD -> (FOLD_SECONDS-frame.seconds())/TURN_SECONDS;
        };
        float t=Math.clamp(progress,0,1);
        return radians*(t*t*(3-2*t)); // Blend at the closed end of each motion, never at the cut.
    }

    static void rotateAtAnchor(PoseStack stack,float yaw) {
        stack.translate(ANCHOR,0,ANCHOR);
        stack.mulPose(Axis.YP.rotation(yaw));
        stack.translate(-ANCHOR,0,-ANCHOR);
    }
}
