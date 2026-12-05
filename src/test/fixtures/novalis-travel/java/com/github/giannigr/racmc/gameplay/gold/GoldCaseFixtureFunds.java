package com.github.giannigr.racmc.gameplay.gold;

import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** Seeds the native pickup record in the isolated travel fixture without starting pickup ceremonies. */
public final class GoldCaseFixtureFunds {
    private GoldCaseFixtureFunds() {}

    public static void collect(ServerPlayer player, int gold) {
        var progress = Rac1GoldBoltProgress.get(player.serverLevel());
        for (int i = 0; i < gold; i++) {
            try (var pickup = progress.reserve(UUID.randomUUID())) {
                if (!pickup.commit(player.getUUID())) throw new IllegalStateException("Could not seed a Gold Bolt");
            }
        }
    }
}
