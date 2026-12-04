package com.github.giannigr.racmc.water;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/** Read-only water supplied by an admitted level, in Minecraft world coordinates. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class AuthoredWater {
    /** Depth offered to native water integration, with any profile-specific limit already applied. */
    public record Contact(double depth, Vec3 current) {}

    public interface Volume {
        @Nullable Contact contact(AABB body);
        boolean contains(Vec3 point);
    }

    private record Binding(Volume volume, Predicate<Entity> suppress) {}
    private static final Map<Level, Binding> LEVELS = new IdentityHashMap<>();

    private AuthoredWater() {}

    public static synchronized void attach(Level level, Volume volume, Predicate<Entity> suppress) {
        LEVELS.put(level, new Binding(volume, suppress));
    }

    @SubscribeEvent
    private static synchronized void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) LEVELS.remove(level);
    }

    private static synchronized @Nullable Binding binding(Level level) {
        return LEVELS.get(level);
    }

    /** Geometry before any actor-specific travel arbitration. */
    public static @Nullable Volume volume(Level level) {
        var binding = binding(level);
        return binding == null ? null : binding.volume();
    }

    public static @Nullable Volume volume(Entity entity) {
        return forActor(entity.level(), entity);
    }

    public static @Nullable Contact contact(Level level, AABB body) {
        var volume = volume(level);
        return volume == null ? null : volume.contact(body);
    }

    public static @Nullable Contact contact(Entity entity, AABB body) {
        var volume = volume(entity);
        return volume == null ? null : volume.contact(body);
    }

    public static boolean contains(Level level, @Nullable Entity actor, Vec3 point) {
        var volume = forActor(level, actor);
        return volume != null && volume.contains(point);
    }

    public static boolean containsFeetAndEyes(Entity entity) {
        var volume = volume(entity);
        // Match the native body inset so feet resting flush on a submerged bed still count.
        return volume != null && volume.contains(entity.position().add(0, .001, 0))
                && volume.contains(entity.getEyePosition());
    }

    private static @Nullable Volume forActor(Level level, @Nullable Entity actor) {
        var binding = binding(level);
        return binding == null || actor != null && binding.suppress().test(actor) ? null : binding.volume();
    }
}
