package com.github.giannigr.racmc.levels.rac1.kerwan;

import net.minecraft.world.entity.player.Player;

/** Source animation slots carried by vanilla entity tracking. */
public interface KerwanCablePose {
    int IDLE = 0;
    int GRAB = 0x73;
    int SLIDE = 0x66;

    int racmc$cablePose();
    void racmc$cablePose(int phase);

    /** Downhill visual grip heading, or NaN once the body leaves the rail. */
    float racmc$cableHeading();
    void racmc$cableHeading(float heading);

    static int of(Player player) {
        return player instanceof KerwanCablePose pose ? pose.racmc$cablePose() : IDLE;
    }
}
