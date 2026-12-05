package com.github.giannigr.racmc.gameplay.actions;

import net.minecraft.world.phys.Vec3;

/** Authored Minecraft anchors shared by grounded contact and client retargeting. */
public record WrenchGroundArc(ActionVector hand, ActionVector head) {
    public static final double TIP_RADIUS = 0.24;

    public static WrenchGroundArc sample(WrenchGroundSwing swing, double age, boolean left,
            Vec3 base, float yaw) {
        double progress = swing.contactProgress(age);
        double side = left ? -1 : 1;
        double turn = swing == WrenchGroundSwing.B ? -side : side;
        Vec3 forward = Vec3.directionFromRotation(0, yaw);
        Vec3 right = Vec3.directionFromRotation(0, yaw + 90);
        Vec3 hand = base.add(forward.scale(0.35)).add(right.scale(side * 0.28))
                .add(0, swing == WrenchGroundSwing.C ? 1.26 - progress * 0.46 : .97, 0);
        Vec3 heading = Vec3.directionFromRotation(0, yaw + (float) (turn * (65 - 130 * progress)));
        double reach = 1.36 + 0.22 * Math.sin(Math.PI * progress);
        Vec3 head = base.add(heading.scale(reach)).add(0,
                swing == WrenchGroundSwing.C ? 1.48 - 0.74 * progress
                        : 1.07 + turn * (progress - 0.5) * 0.20, 0);
        return new WrenchGroundArc(new ActionVector(hand.x, hand.y, hand.z),
                new ActionVector(head.x, head.y, head.z));
    }

    public WrenchGroundArc lerp(WrenchGroundArc to, double weight) {
        return new WrenchGroundArc(hand.lerp(to.hand, weight), head.lerp(to.head, weight));
    }
}
