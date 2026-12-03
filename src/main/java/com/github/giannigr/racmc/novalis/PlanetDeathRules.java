package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.aridia.AridiaLevel;
import com.github.giannigr.racmc.kerwan.KerwanLevel;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import net.minecraft.server.level.ServerPlayer;

public final class PlanetDeathRules {
    public static final String GET_BOOLEAN = "Lnet/minecraft/world/level/GameRules;getBoolean(Lnet/minecraft/world/level/GameRules$Key;)Z";

    private PlanetDeathRules() {}

    public static boolean keepsInventory(ServerPlayer player) {
        var deathLevel = player.serverLevel().dimension();
        return NovalisLevel.LEVEL.equals(deathLevel) || NovalisGoldRoom.LEVEL.equals(deathLevel)
                || KerwanLevel.LEVEL.equals(deathLevel) || RilgarRaceCourse.LEVEL.equals(deathLevel)
                || AridiaLevel.KEY.equals(deathLevel);
    }
}
