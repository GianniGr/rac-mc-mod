package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.presentation.client.crank.CrankOperatingCamera;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.presentation.client.swingshot.mixin.SwingshotCameraCorrectionMixin.CrankReturn;
import com.github.giannigr.racmc.presentation.client.visibomb.VisibombClient;
import java.util.function.Predicate;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.Nullable;

/** A bounded render pivot for steady local checkpoints. It never writes to the player. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class SwingshotCamera {
    private static final long TICK_NS = 50_000_000;
    private static final long MIN_INTERVAL_NS = 45_000_000;
    private static final long MAX_INTERVAL_NS = 65_000_000;
    private static final double MAX_STEP = .75;
    private static final double VELOCITY_TOLERANCE = .125;
    private static final double MAX_BOOM = 6;
    // At least the vanilla zoom probe margin, plus headroom for float rotation.
    private static final double PROBE_MARGIN = .101;
    private static final History HISTORY = new History();
    private static LocalPlayer owner;
    private static ClientLevel world;
    private static boolean rendering;

    private SwingshotCamera() {}

    public static void beforeOwnerCheckpoint() {
        // Catch a local relocation even if this checkpoint would overwrite it before the next render.
        if (owner != null && !owner.position().equals(HISTORY.latest.frame.feet())) clear();
    }

    public static void accepted(SwingshotFrame frame) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || player.getId() != frame.entity() || !player.getUUID().equals(frame.actor())) return;
        if (!frame.controlsTravel() || !usable(client, frame)) {
            clear();
            return;
        }
        if (owner != player || world != client.level) clear();
        owner = player;
        world = client.level;
        HISTORY.accept(frame, client.options.getCameraType(), System.nanoTime());
    }

    public static Vec3 pivot(Camera camera, float zoom) {
        Vec3 stock = camera.getPosition();
        if (!rendering || owner == null) return stock;
        var client = Minecraft.getInstance();
        if (camera != client.gameRenderer.getMainCamera()) return stock;
        if (!current(client) || camera.getEntity() != owner || !Float.isFinite(zoom) || zoom < 0 || zoom > MAX_BOOM) {
            clear();
            return stock;
        }
        if (HISTORY.blend == null) return stock;
        float partial = camera.getPartialTickTime();
        Vec3 oldFeet = new Vec3(owner.xo, owner.yo, owner.zo);
        Vec3 boom = new Vec3(camera.getLookVector()).scale(-zoom);
        double margin = Math.max(PROBE_MARGIN, camera.getNearPlane().getTopLeft().length() + .001);
        Vec3 result = HISTORY.pivot(stock, oldFeet, partial, System.nanoTime(), boom, margin,
                area -> clearVolume(world, owner, area));
        if (HISTORY.latest == null) clear();
        return result;
    }

    private static boolean current(Minecraft client) {
        return owner == client.player && world == client.level
                && HISTORY.perspective == client.options.getCameraType()
                && usable(client, HISTORY.latest.frame) && owner.position().equals(HISTORY.latest.frame.feet());
    }

    private static boolean usable(Minecraft client, SwingshotFrame frame) {
        var player = client.player;
        // latest also gates world/owner identity, expiry, held use, focus, screens (including story) and camera entity.
        return player != null && SwingshotView.latest(player) == frame && !player.isSleeping()
                && !VisibombClient.following() && !Rac1GoldBoltClient.movementLocked(player)
                && !CrankOperatingCamera.ownsLook() && CrankReturn.racmc$pendingReturn() == null;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterTick(ClientTickEvent.Post event) {
        if (owner != null && !current(Minecraft.getInstance())) clear();
    }

    @SubscribeEvent
    public static void beforeRender(RenderFrameEvent.Pre event) {
        rendering = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterRender(RenderFrameEvent.Post event) {
        rendering = false;
        // runTick snapshots the listener from the main camera before the next render.
        if (Minecraft.getInstance().gameRenderer.getMainCamera() instanceof FramePosition position) {
            position.racmc$restoreStockPosition();
        }
    }

    public interface FramePosition {
        void racmc$restoreStockPosition();
    }

    @SubscribeEvent
    public static void respawn(ClientPlayerNetworkEvent.Clone event) {
        clear();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    public static void clear() {
        HISTORY.clear();
        owner = null;
        world = null;
    }

    private record Checkpoint(SwingshotFrame frame, long receipt) {}

    private record Blend(Vec3 from, Vec3 previousFeet, @Nullable Vec3 carriedOldFeet) {}

    static final class History {
        private Checkpoint latest;
        private Blend blend;
        private CameraType perspective;

        void accept(SwingshotFrame frame, CameraType type, long now) {
            if (!frame.controlsTravel()) {
                clear();
                return;
            }
            long interval = latest == null ? 0 : now - latest.receipt;
            if (type == perspective && interval >= MIN_INTERVAL_NS && interval <= MAX_INTERVAL_NS
                    && continuous(latest.frame, frame)) {
                Vec3 previousFeet = latest.frame.feet();
                // Continue from the old blend's position at receipt, without queuing an extra checkpoint.
                // At most the last tenth of the old blend carries into the next 50 ms span.
                blend = blend != null && interval < TICK_NS
                        ? new Blend(blend.from.lerp(previousFeet, (double) interval / TICK_NS), previousFeet,
                                blend.previousFeet)
                        : new Blend(previousFeet, previousFeet, null);
            } else {
                blend = null;
            }
            latest = new Checkpoint(frame, now);
            perspective = type;
        }

        Vec3 pivot(Vec3 stock, Vec3 oldFeet, float partial, long now, Vec3 boom, double margin,
                   Predicate<AABB> clearVolume) {
            if (blend == null) return stock;
            long age = now - latest.receipt;
            if (age >= TICK_NS) {
                if (age > MAX_INTERVAL_NS) clear();
                return stock;
            }
            Vec3 to = latest.frame.feet();
            if (age < 0 || !(partial >= 0 && partial <= 1) || !(margin > 0 && margin <= .5)
                    || !(boom.lengthSqr() <= MAX_BOOM * MAX_BOOM + 1e-4)
                    || !oldFeet.equals(to) && !oldFeet.equals(blend.previousFeet)
                        && !oldFeet.equals(blend.carriedOldFeet)) {
                clear();
                return stock;
            }
            // Preserve Camera's interpolated eye height, even when it differs from Entity's eye height.
            double eyeHeight = stock.y - oldFeet.lerp(to, partial).y;
            Vec3 olderEye = blend.from.add(0, eyeHeight, 0);
            Vec3 previousEye = blend.previousFeet.add(0, eyeHeight, 0);
            Vec3 latestEye = to.add(0, eyeHeight, 0);
            // Check the whole translated boom/probe envelope, including the newest accepted eye.
            // Clear endpoints or a few connecting rays alone can miss a wall between probes.
            AABB area = new AABB(olderEye, latestEye).minmax(new AABB(stock, stock))
                    .minmax(new AABB(previousEye, previousEye))
                    .expandTowards(boom).inflate(margin);
            if (!clearVolume.test(area)) {
                clear();
                return stock;
            }
            return olderEye.lerp(latestEye, (double) age / TICK_NS);
        }

        void clear() {
            blend = null;
            latest = null;
            perspective = null;
        }

        private static boolean continuous(SwingshotFrame old, SwingshotFrame next) {
            if (old.serial() != next.serial() || next.serverTick() - old.serverTick() != 1
                    || old.phase() != next.phase() || old.hand() != next.hand() || old.kind() != next.kind()
                    || old.grounded() != next.grounded()) return false;
            Vec3 step = next.feet().subtract(old.feet());
            Vec3 expected = old.velocity().lerp(next.velocity(), .5);
            return step.lengthSqr() <= MAX_STEP * MAX_STEP
                    && step.distanceToSqr(expected) <= VELOCITY_TOLERANCE * VELOCITY_TOLERANCE;
        }
    }

    private static boolean clearVolume(ClientLevel level, LocalPlayer player, AABB area) {
        if (area.minY < level.getMinBuildHeight() || area.maxY >= level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(area)) return false;
        // Include neighboring cells whose shapes may overhang, then their shape lookup neighbors.
        AABB cells = area.inflate(1);
        AABB halo = cells.inflate(1);
        BlockPos first = BlockPos.containing(halo.minX, halo.minY, halo.minZ);
        BlockPos last = BlockPos.containing(halo.maxX, halo.maxY, halo.maxZ);
        for (int x = SectionPos.blockToSectionCoord(first.getX()); x <= SectionPos.blockToSectionCoord(last.getX()); x++) {
            for (int z = SectionPos.blockToSectionCoord(first.getZ()); z <= SectionPos.blockToSectionCoord(last.getZ()); z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        CollisionContext context = CollisionContext.of(player);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(cells.minX, cells.minY, cells.minZ),
                BlockPos.containing(cells.maxX, cells.maxY, cells.maxZ))) {
            var state = level.getBlockState(pos);
            if (intersects(state.getVisualShape(level, pos, context), pos, area)
                    || intersects(state.getCollisionShape(level, pos, context), pos, area)) return false;
        }
        var terrain = MovingTriangleViews.movement(level, area);
        return terrain.ready() && (terrain.mesh() == null || !terrain.mesh().overlaps(area))
                && NovalisMechanismCollision.pieces(level, area).isEmpty();
    }

    private static boolean intersects(VoxelShape shape, BlockPos pos, AABB area) {
        for (AABB part : shape.toAabbs()) {
            if (part.move(pos).intersects(area)) return true;
        }
        return false;
    }
}
