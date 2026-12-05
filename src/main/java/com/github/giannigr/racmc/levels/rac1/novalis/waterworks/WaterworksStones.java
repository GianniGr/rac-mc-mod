package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.trigger.AuthoredGroundedInput;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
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
    private static final Map<Level, Binding> SCRIPTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Factory<WaterworksStones> FACTORY = new Factory<>(WaterworksStones::new, WaterworksStones::load);

    private record Binding(Script script, Map<Integer, WaterworksStoneSupport> nativeTops) {}

    public record Stone(int placement, Vec3 home, int delayAt60Hz) {
        int delayTicks() {
            return (int) Math.ceil(delayAt60Hz / 3.0);
        }

        Vec3 atDrop(double drop) {
            return home.add(0, -drop, 0);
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

    record Fall(int delay, double drop, double speed) {
        Fall next() {
            if (delay > 0) return new Fall(delay - 1, drop, speed);
            double nextSpeed = speed + GRAVITY;
            return new Fall(0, Math.min(DROP, drop + nextSpeed), nextSpeed);
        }
    }

    private WaterworksStones() {}

    static WaterworksStones load(CompoundTag tag, HolderLookup.Provider registries) {
        var state = new WaterworksStones();
        if (tag.getInt("Version") == 1) state.fallen = tag.getInt("Fallen") & 7;
        return state;
    }

    boolean hasFallen(int row) {
        return (fallen & 1 << ROWS.indexOf(row)) != 0;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version", 1);
        tag.putInt("Fallen", fallen);
        return tag;
    }

    public static void attach(Level level, Script script, Map<Integer, WaterworksStoneSupport> nativeTops) {
        SCRIPTS.put(level, new Binding(script, Map.copyOf(nativeTops)));
    }

    public static boolean attached(Level level) {
        return SCRIPTS.containsKey(level);
    }

    static @Nullable Script script(Level level) {
        var binding = SCRIPTS.get(level);
        return binding == null ? null : binding.script;
    }

    static WaterworksStones get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "racmc_novalis_waterworks_stones");
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.tickRateManager().runsNormally()) {
            var script = script(level);
            if (script != null) get(level).advance(level, script, level.players());
        }
    }

    void advance(ServerLevel level, Script script, List<ServerPlayer> actors) {
        var input = approach(script.trigger);
        boolean triggered = fallen != 7 && actors.stream().anyMatch(actor -> input.matches(level, actor));
        for (var stone : script.stones) {
            int row = stone.placement;
            int bit = 1 << ROWS.indexOf(row);
            boolean complete = hasFallen(row);
            Fall fall = pending.get(row);
            if (!complete && triggered && fall == null) pending.put(row, new Fall(stone.delayTicks(), 0, 0));
            double drop = complete ? DROP : fall == null ? 0 : fall.drop;
            Vec3 pose = stone.atDrop(drop);
            var view = loadedView(level, row, pose);
            if (view == null || fall == null) continue;

            var next = fall.next();
            Vec3 target = stone.atDrop(next.drop);
            if (next.drop > drop) {
                Vec3 step = target.subtract(pose);
                var sweep = view.getBoundingBox().expandTowards(step);
                var binding = SCRIPTS.get(level);
                var top = binding == null ? null : binding.nativeTops.get(row);
                if (NovalisTerrainSupport.loadedBlocks(level, sweep) == null
                        || !level.noBlockCollision(view, sweep)
                        || !level.getEntities(view, sweep, WaterworksStones::blocksFall).isEmpty()
                        || top != null && !clearFall(level, view, top.at(view.position()), step)) continue;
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
        return approach(center).matches(actor.serverLevel(), actor);
    }

    private static AuthoredGroundedInput approach(Vec3 center) {
        return new AuthoredGroundedInput(actor -> actor.getY() >= center.y
                && actor.position().subtract(center).horizontalDistanceSqr() < RADIUS * RADIUS,
                WaterworksStones::canTrigger);
    }

    private static boolean canTrigger(ServerPlayer actor) {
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
        return loaded(level, x, z);
    }

    private static boolean loaded(Level level, int x, int z) {
        return level instanceof ServerLevel server ? server.getChunkSource().getChunkNow(x, z) != null : level.hasChunk(x, z);
    }

    private static boolean blocksFall(Entity entity) {
        return entity.isAlive() && !entity.noPhysics && !entity.isSpectator() && !(entity instanceof WaterworksStoneEntity);
    }

    private static boolean clearFall(ServerLevel level, WaterworksStoneEntity view, TriangleMesh.Placed top, Vec3 step) {
        AABB area = top.bounds().expandTowards(step).inflate(1e-5);
        var blocks = NovalisTerrainSupport.loadedBlocks(level, area);
        if (blocks == null) return false;
        for (var shape : blocks.getBlockCollisions(view, area)) {
            if (shape.toAabbs().stream().anyMatch(box -> blocksNativeFall(top, box, step))) return false;
        }
        return level.getEntities(view, area, WaterworksStones::blocksFall).stream()
                .noneMatch(actor -> blocksNativeFall(top, actor.getBoundingBox(), step));
    }

    static boolean blocksNativeFall(TriangleMesh.Placed top, AABB obstacle, Vec3 step) {
        if (!TriangleMovement.hasVolume(obstacle)) return false;
        var sweep = top.sweep(obstacle, step.reverse());
        return sweep.embedded() || sweep.contact().filter(hit -> hit.fraction() < 1).isPresent();
    }

    /** Search each enrolled anchor independently of the view's small legacy entity box. */
    public static List<TriangleMesh.Placed> nativeTops(Level level, AABB area) {
        var binding = SCRIPTS.get(level);
        if (binding == null || binding.nativeTops.isEmpty()
                || level instanceof ServerLevel server && !server.getServer().isSameThread()) return List.of();
        var result = new ArrayList<TriangleMesh.Placed>(ROWS.size());
        for (var stone : binding.script.stones) {
            var support = binding.nativeTops.get(stone.placement);
            if (support == null || !support.boundsAt(stone.home).expandTowards(0, -DROP, 0)
                    .inflate(.01).intersects(area) || !loaded(level, stone.home)) continue;
            var trackingColumn = new AABB(stone.atDrop(DROP), stone.home).inflate(.01);
            var views = level.getEntitiesOfClass(WaterworksStoneEntity.class, trackingColumn,
                    view -> view.placement() == stone.placement && !view.isRemoved());
            if (views.size() != 1) continue;
            support.loadedAt(views.getFirst().position(), area, key -> loaded(level, ChunkPos.getX(key), ChunkPos.getZ(key)))
                    .ifPresent(result::add);
        }
        return result;
    }

    public static List<MechanismBox> pieces(Level level, AABB area) {
        var binding = SCRIPTS.get(level);
        if (!ZONE.intersects(area) || binding == null || !binding.nativeTops.isEmpty()
                || level instanceof ServerLevel server && !server.getServer().isSameThread()) return List.of();
        var result = new ArrayList<MechanismBox>(ROWS.size());
        for (var view : level.getEntitiesOfClass(WaterworksStoneEntity.class, area,
                entity -> entity.placement() >= 0 && loaded(level, entity.position()))) {
            result.add(view.cap());
        }
        return result;
    }
}
