package com.github.giannigr.racmc.novalis.terrain;

import com.github.giannigr.racmc.novalis.NovalisLevel;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Publishes a prepared liquid volume to the admitted server/client level instance. */
public final class NovalisExteriorWater {
    private static final Map<Level, NovalisWaterVolume> VOLUMES = Collections.synchronizedMap(new WeakHashMap<>());

    private NovalisExteriorWater() {}

    public static void attach(Level level, NovalisWaterVolume volume) {
        if (!level.dimension().equals(NovalisLevel.LEVEL)) throw new IllegalArgumentException("Expected Novalis exterior");
        VOLUMES.put(level, volume);
    }

    public static boolean contains(Level level, Vec3 point) {
        var volume = volume(level);
        return volume != null && volume.contains(point);
    }

    public static @Nullable NovalisWaterVolume.Contact contact(Level level, AABB body) {
        var volume = volume(level);
        return volume == null ? null : volume.contact(body);
    }

    public static @Nullable NovalisWaterVolume volume(Level level) {
        return level.dimension().equals(NovalisLevel.LEVEL) ? VOLUMES.get(level) : null;
    }
}
