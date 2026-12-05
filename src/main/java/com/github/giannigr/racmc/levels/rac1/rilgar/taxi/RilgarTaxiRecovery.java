package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.TaxiRoute.Stop;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/** A taxi origin is independent of the player's ship and operator return anchors. */
final class RilgarTaxiRecovery {
    private static final String ORIGIN = RacMcConstants.MOD_ID + ":rilgar_taxi_origin";
    private static final String STANDING = RacMcConstants.MOD_ID + ":rilgar_taxi_standing";

    private RilgarTaxiRecovery() {}

    static void remember(CompoundTag data, int stop, boolean standing) {
        if (stop != 2 && stop != 4) throw new IllegalArgumentException("Invalid Rilgar taxi stop");
        data.putInt(ORIGIN, stop);
        if (standing) data.putBoolean(STANDING, true);
        else data.remove(STANDING);
    }

    static @Nullable Stop origin(CompoundTag data) {
        return switch (data.getInt(ORIGIN)) {
            case 2 -> Stop.LANDING;
            case 4 -> Stop.PLAZA;
            default -> null;
        };
    }

    static boolean standing(CompoundTag data) {
        return data.getBoolean(STANDING) && origin(data) != null;
    }

    static void clear(CompoundTag data) {
        data.remove(ORIGIN);
        data.remove(STANDING);
    }
}
