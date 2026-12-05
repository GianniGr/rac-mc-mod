package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.gameplay.water.AuthoredWater;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** Publishes a prepared liquid volume to the admitted server/client level instance. */
public final class NovalisExteriorWater {
    private NovalisExteriorWater() {}

    public static void attach(Level level, NovalisWaterVolume volume) {
        if (!level.dimension().equals(NovalisLevel.LEVEL)) throw new IllegalArgumentException("Expected Novalis exterior");
        AuthoredWater.attach(level, volume,
                actor -> actor instanceof Player player && WaterworksSlide.suppressBasinContact(player));
    }

    public static @Nullable AuthoredWater.Contact contact(Level level, AABB body) {
        return level.dimension().equals(NovalisLevel.LEVEL) ? AuthoredWater.contact(level, body) : null;
    }

    public static @Nullable NovalisWaterVolume volume(Level level) {
        if (!level.dimension().equals(NovalisLevel.LEVEL)) return null;
        return AuthoredWater.volume(level) instanceof NovalisWaterVolume basin ? basin : null;
    }
}
