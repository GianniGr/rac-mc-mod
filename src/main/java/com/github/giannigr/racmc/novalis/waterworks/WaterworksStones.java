package com.github.giannigr.racmc.novalis.waterworks;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.mechanism.MechanismBox;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** Level-owned script. Only completed falls survive a restart, as in the original save bits. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WaterworksStones extends SavedData {
    public static final List<Integer> ROWS = List.of(711, 712, 713);
    static final double DROP = 20 * NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
    private static final double RADIUS = 10 * NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
    private static final double GRAVITY = 30 * NovalisLevel.BLOCKS_PER_SOURCE_UNIT / (20.0 * 20.0);
    private static final AABB ZONE = new AABB(23, 68, 5, 34, 86, 15);
    private static final Map<Level, Script> SCRIPTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Factory<WaterworksStones> FACTORY = new Factory<>(WaterworksStones::new, WaterworksStones::load);

    public record Stone(int placement, Vec3 home, int delayAt60Hz) {
        int delayTicks() {
            return (int) Math.ceil(delayAt60Hz / 3.0);
        }
    }

    public record Script(Vec3 trigger, List<Stone> stones) {
        public Script {
            stones = List.copyOf(stones);
        }
    }

    // Both discs have a flat, unobstructed native collision patch at these corners on every row.
    static final double CAP_HALF = .75;
    static final double CAP_DEPTH = .16;
    private final Map<Integer, Fall> pending = new HashMap<>();
    private final Map<Integer, WaterworksStoneEntity> views = new HashMap<>();
    private int fallen;

    private record Fall(int delay, double drop, double speed) {
        Fall next() {
            if (delay > 0) return new Fall(delay - 1, drop, speed);
            double nextSpeed = speed + GRAVITY;
            return new Fall(0, Math.min(DROP, drop + nextSpeed), nextSpeed);
        }
    }

    private WaterworksStones() {}

    private static WaterworksStones load(CompoundTag tag, HolderLookup.Provider registries) {
        var state = new WaterworksStones();
        if (tag.getInt("Version") == 1) state.fallen = tag.getInt("Fallen") & 7;
        return state;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version", 1);
        tag.putInt("Fallen", fallen);
        return tag;
    }

    public static void attach(Level level, Script script) {
        SCRIPTS.put(level, script);
    }

    public static boolean attached(Level level) {
        return SCRIPTS.containsKey(level);
    }

    static @Nullable Script script(Level level) {
        return SCRIPTS.get(level);
    }

    static WaterworksStones get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "racmc_novalis_waterworks_stones");
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.tickRateManager().runsNormally()) {
            var script = SCRIPTS.get(level);
            if (script != null) get(level).advance(level, script, level.players());
        }
    }

    void advance(ServerLevel level, Script script, List<ServerPlayer> actors) {
        boolean triggered = fallen != 7 && actors.stream().anyMatch(actor -> atTrigger(actor, script.trigger));
        for (var stone : script.stones) {
            int row = stone.placement;
            int bit = 1 << ROWS.indexOf(row);
            boolean complete = (fallen & bit) != 0;
            Fall fall = pending.get(row);
            if (!complete && triggered && fall == null) pending.put(row, new Fall(stone.delayTicks(), 0, 0));
            double drop = complete ? DROP : fall == null ? 0 : fall.drop;
            Vec3 pose = stone.home.add(0, -drop, 0);
            var view = loadedView(level, row, pose);
            if (view == null || fall == null) continue;

            var next = fall.next();
            Vec3 target = stone.home.add(0, -next.drop, 0);
            if (next.drop > drop) {
                var sweep = view.getBoundingBox().expandTowards(target.subtract(pose));
                if (NovalisTerrainSupport.loadedBlocks(level, sweep) == null
                        || !level.noBlockCollision(view, sweep)
                        || !level.getEntities(view, sweep, entity -> entity.isAlive() && !entity.noPhysics
                                && !entity.isSpectator() && !(entity instanceof WaterworksStoneEntity)).isEmpty()) continue;
                view.setPos(target);
            }
            if (next.drop >= DROP) {
                pending.remove(row);
                fallen |= bit;
                setDirty();
            } else {
                pending.put(row, next);
            }
        }
    }

    static boolean atTrigger(ServerPlayer actor, Vec3 center) {
        if (!WaterworksSlide.onFoot(actor) || !actor.onGround() || actor.getY() < center.y
                || actor.position().subtract(center).horizontalDistanceSqr() >= RADIUS * RADIUS) return false;
        var slide = WaterworksSlide.get(actor.level());
        return (slide == null || slide.activePath(actor) < 0) && !WaterworksSlide.competing(actor);
    }

    private @Nullable WaterworksStoneEntity loadedView(ServerLevel level, int row, Vec3 pose) {
        var view = views.get(row);
        if (!loaded(level, pose)) {
            if (view != null) view.discard();
            views.remove(row);
            return null;
        }
        if (view != null && !view.isRemoved()) return view;
        view = WaterworksStoneEntity.create(level, row, pose);
        if (!level.addFreshEntity(view)) return null;
        views.put(row, view);
        return view;
    }

    private static boolean loaded(Level level, Vec3 pose) {
        int x = SectionPos.blockToSectionCoord(pose.x);
        int z = SectionPos.blockToSectionCoord(pose.z);
        return level instanceof ServerLevel server ? server.getChunkSource().getChunkNow(x, z) != null
                : level.hasChunk(x, z);
    }

    public static List<MechanismBox> pieces(Level level, AABB area) {
        if (!ZONE.intersects(area) || !attached(level)
                || level instanceof ServerLevel server && !server.getServer().isSameThread()) return List.of();
        var result = new ArrayList<MechanismBox>(ROWS.size());
        for (var view : level.getEntitiesOfClass(WaterworksStoneEntity.class, area,
                entity -> entity.placement() >= 0 && loaded(level, entity.position()))) {
            result.add(view.cap());
        }
        return result;
    }
}
