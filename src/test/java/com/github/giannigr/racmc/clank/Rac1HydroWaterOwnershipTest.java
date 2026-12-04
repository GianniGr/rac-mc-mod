package com.github.giannigr.racmc.clank;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.novalis.terrain.NovalisWaterVolume;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksRoute;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.water.AuthoredWater;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Offline observations of the real slide and Hydro ownership paths; no constructed world or network. */
class Rac1HydroWaterOwnershipTest {
    private static final Vec3 FEET = new Vec3(1, 0, 1);
    private static final long TICK = 21;
    private ProbeLevel level;
    private ProbePlayer player;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        level = allocate(ProbeLevel.class);
        level.border = new WorldBorder();
        field(Level.class, "dimension").set(level, Level.OVERWORLD);
        player = allocate(ProbePlayer.class);
        player.connection = allocate(ProbeConnection.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "uuid").set(player, UUID.randomUUID());
        field(Entity.class, "eyeHeight").setFloat(player, 1.62f);
        field(Player.class, "abilities").set(player, new Abilities());
        position(FEET);
    }

    @AfterEach
    void unload() throws ReflectiveOperationException {
        ((Map<?, ?>) field(Rac1HydroRuntime.class, "CONTROLS").get(null)).remove(player.getUUID());
        ((Map<?, ?>) field(Rac1ClankServer.class, "SESSIONS").get(null)).remove(player.getUUID());
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
    }

    @Test
    void slideYieldsToActiveHydroWithoutRecursingAndKeepsItsOwnContactSuppression() throws Exception {
        var mesh = new TriangleMesh(List.of(plane(0)));
        var collision = new Rac1StaticCollision.Result(mesh, List.of(4),
                List.of(new Rac1StaticCollision.WaterFace(plane(3), 0)), List.of(), Optional.empty(), "",
                new Rac1StaticCollision.Census(0, 0, 1, 0, 0, 0, Map.of(4, 1)), 1, 1);
        WaterworksSlide.attach(level, collision, new WaterworksRoute(List.of(List.of(FEET, FEET.add(2, 0, 0)))));
        // Use the same actor predicate as Novalis with a synthetic level and no platform storage.
        AuthoredWater.attach(level, new NovalisWaterVolume(collision),
                actor -> actor instanceof Player p && WaterworksSlide.suppressBasinContact(p));
        field(Entity.class, "onGround").setBoolean(player, true);
        var body = player.getBoundingBox().deflate(.001);

        assertTrue(WaterworksSlide.suppressBasinContact(player));
        assertNull(AuthoredWater.contact(player, body));
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode());

        Rac1ClankServer.session(player).testEquipment(Rac1ClankEquipment.Module.HELI);
        var controlFactory = Rac1HydroRuntime.class.getDeclaredMethod("control", ServerPlayer.class);
        controlFactory.setAccessible(true);
        // Seed the state immediately after a collision-checked Hydro substep, without moving a player.
        var control = controlFactory.invoke(null, player);
        field(control.getClass(), "tick").setLong(control, TICK);
        field(control.getClass(), "controlled").setBoolean(control, true);

        assertNotNull(AuthoredWater.contact(player, body));
        assertTrue(Rac1ClankRuntime.ownsTravel(player));
        assertTrue(Rac1HydroWater.observe(player).propulsion());

        position(FEET.add(0, 4, 0));
        assertFalse(Rac1ClankRuntime.ownsTravel(player), "Already controlled this tick, but no longer in water");
        field(control.getClass(), "handoff").setBoolean(control, true);
        assertTrue(Rac1ClankRuntime.ownsTravel(player), "A collision-checked handoff still consumes this tick");
        position(FEET);
        field(control.getClass(), "tick").setLong(control, TICK - 1);
        assertTrue(WaterworksSlide.suppressBasinContact(player), "Past Hydro ownership cannot keep the slide off");
        assertNull(AuthoredWater.contact(player, body));
    }

    @Test
    void anyAdmittedWaterVolumeCanPowerHydroWithinTheExistingLimits() throws Exception {
        var volume = new Basin(new AABB(0, 0, 0, 4, 3, 4));
        AuthoredWater.attach(level, volume, actor -> volume.suppressed);
        assertEquals(Rac1HydroWater.Mode.SUBMERGED, Rac1HydroWater.observe(player).mode());
        assertTrue(Rac1HydroWater.observe(player).propulsion());

        volume.current = new Vec3(.01, 0, 0);
        assertFalse(Rac1HydroWater.observe(player).propulsion());
        volume.current = Vec3.ZERO;
        player.waterEfficiency = .5;
        assertFalse(Rac1HydroWater.observe(player).propulsion());
        player.waterEfficiency = 0;

        position(FEET.add(0, 2.5, 0));
        assertEquals(Rac1HydroWater.Mode.WADING, Rac1HydroWater.observe(player).mode());
        assertFalse(Rac1HydroWater.observe(player).propulsion());
        position(FEET.add(5, 0, 0));
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode());
        position(FEET);
        volume.suppressed = true;
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode());
    }

    private void position(Vec3 feet) throws ReflectiveOperationException {
        field(Entity.class, "position").set(player, feet);
        player.setBoundingBox(new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3));
    }

    private static TriangleMesh.Triangle plane(double y) {
        return new TriangleMesh.Triangle(new Vec3(0, y, 0), new Vec3(0, y, 4), new Vec3(4, y, 0));
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        return type.cast(unsafe.getMethod("allocateInstance", Class.class)
                .invoke(field(unsafe, "theUnsafe").get(null), type));
    }

    private static final class Basin implements AuthoredWater.Volume {
        private final AABB bounds;
        Vec3 current = Vec3.ZERO;
        boolean suppressed;

        private Basin(AABB bounds) { this.bounds = bounds; }

        @Override public AuthoredWater.Contact contact(AABB body) {
            return bounds.intersects(body) ? new AuthoredWater.Contact(bounds.maxY - body.minY, current) : null;
        }

        @Override public boolean contains(Vec3 point) { return bounds.contains(point); }
    }

    private static final class ProbeLevel extends ServerLevel {
        WorldBorder border;

        private ProbeLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false, null);
        }

        @Override public long getGameTime() { return TICK; }
        @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.defaultBlockState(); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB area) { return List.of(); }
        @Override public Iterable<VoxelShape> getBlockCollisions(Entity entity, AABB area) { return List.of(); }
    }

    private static final class ProbePlayer extends ServerPlayer {
        double waterEfficiency;

        private ProbePlayer() { super(null, null, null, null); }

        @Override public boolean isAlive() { return true; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isVehicle() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean isAutoSpinAttack() { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public Pose getPose() { return Pose.STANDING; }
        @Override public boolean onClimbable() { return false; }
        @Override public boolean hasEffect(Holder<MobEffect> effect) { return false; }
        @Override public double getAttributeValue(Holder<Attribute> attribute) { return waterEfficiency; }
        @Override public int getAirSupply() { return getMaxAirSupply(); }
    }

    private static final class ProbeConnection extends ServerGamePacketListenerImpl
            implements Rac1ClankConnectionAccess {
        private ProbeConnection() { super(null, null, null, null); }

        @Override public boolean isAcceptingMessages() { return true; }
        @Override public boolean racmc$clankAwaitingTeleport() { return false; }
    }
}
