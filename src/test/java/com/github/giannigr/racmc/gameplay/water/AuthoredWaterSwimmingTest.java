package com.github.giannigr.racmc.gameplay.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.clank.Rac1HydroWater;
import com.mojang.authlib.GameProfile;
import it.unimi.dsi.fastutil.objects.Object2DoubleArrayMap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.FluidTags;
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
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AuthoredWaterSwimmingTest {
    private static final AABB BASIN = new AABB(0, 0, 0, 4, 3, 4);
    private static final Vec3 DEEP = new Vec3(1.5, .25, 1.5);
    private static final Vec3 SHALLOW = new Vec3(1.5, 2.5, 1.5);
    private ProbeLevel level;
    private ProbePlayer player;
    private Method updateEyes;
    private boolean suppressed;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        level = allocate(ProbeLevel.class);
        level.footBlock = Blocks.AIR.defaultBlockState();
        level.border = new WorldBorder();
        player = allocate(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "fluidHeight").set(player, new Object2DoubleArrayMap<>());
        field(Entity.class, "forgeFluidTypeHeight").set(player, new Object2DoubleArrayMap<>());
        field(Entity.class, "fluidOnEyes").set(player, new HashSet<>());
        field(Entity.class, "forgeFluidTypeOnEyes").set(player, NeoForgeMod.EMPTY_TYPE.value());
        field(Entity.class, "eyeHeight").setFloat(player, 1.62f);
        field(Entity.class, "firstTick").setBoolean(player, true);
        field(Player.class, "abilities").set(player, new Abilities());
        player.setDeltaMovement(Vec3.ZERO);
        updateEyes = Entity.class.getDeclaredMethod("updateFluidOnEyes");
        updateEyes.setAccessible(true);

        AuthoredWater.attach(level, new AuthoredWater.Volume() {
            @Override
            public AuthoredWater.Contact contact(AABB body) {
                return BASIN.intersects(body) ? new AuthoredWater.Contact(BASIN.maxY - body.minY, Vec3.ZERO) : null;
            }

            @Override
            public boolean contains(Vec3 point) {
                return point.y > BASIN.minY && BASIN.contains(point);
            }
        }, actor -> suppressed);
    }

    @AfterEach
    void unload() {
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
    }

    @Test
    void authoredContactAdmitsSprintEntryAndVanillaControlsContinuationAndExit() throws ReflectiveOperationException {
        sample(DEEP);
        assertTrue(player.isInWater());
        assertTrue(player.isEyeInFluid(FluidTags.WATER));
        assertTrue(level.getFluidState(player.blockPosition()).isEmpty());
        assertFalse(player.isUnderWater(), "Exercise the fresh eye sample before the vanilla eye-history flag");
        assertTrue(player.canStartSwimming(), "LocalPlayer's shared sprint gate must accept the swimmable feet");

        player.updateSwimming();
        assertFalse(player.isSwimming(), "Submersion alone does not set the swimming flag");
        player.sprinting = true;
        player.updateSwimming();
        assertTrue(player.isSwimming());
        sample(new Vec3(DEEP.x, BASIN.minY, DEEP.z));
        assertTrue(player.canStartSwimming(), "Feet resting flush on the submerged bed still count");
        player.updateSwimming();
        assertTrue(player.isSwimming());
        sample(SHALLOW);
        assertFalse(player.canStartSwimming());
        player.updateSwimming();
        assertTrue(player.isSwimming(), "Vanilla permits an existing swimmer to stay at the surface");
        player.sprinting = false;
        player.updateSwimming();
        assertFalse(player.isSwimming());

        player.sprinting = true;
        sample(DEEP);
        player.updateSwimming();
        assertTrue(player.isSwimming());
        sample(DEEP.add(0, 4, 0));
        assertFalse(player.canStartSwimming());
        player.updateSwimming();
        assertFalse(player.isSwimming());
    }

    @Test
    void shallowShoreSuppressionsAndSolidOrNativeFeetKeepTheirOwnRules() throws ReflectiveOperationException {
        sample(SHALLOW);
        assertTrue(player.isInWater());
        assertFalse(player.canStartSwimming());
        sample(new Vec3(-.1, DEEP.y, DEEP.z));
        assertTrue(player.isInWater(), "Synthetic shore contact comes from the body edge");
        assertFalse(player.canStartSwimming());
        sample(new Vec3(DEEP.x, -.25, DEEP.z));
        assertTrue(player.isInWater() && player.isEyeInFluid(FluidTags.WATER));
        assertFalse(player.canStartSwimming(), "A wet body and eye cannot substitute for feet below the bed");
        sample(DEEP.add(0, -3, 0));
        assertFalse(player.isInWater());
        assertFalse(player.canStartSwimming());

        sample(DEEP);
        player.passenger = true;
        assertFalse(player.canStartSwimming());
        player.passenger = false;
        player.getAbilities().flying = true;
        assertFalse(player.canStartSwimming());
        player.getAbilities().flying = false;
        player.fallFlying = true;
        assertFalse(player.canStartSwimming());
        player.fallFlying = false;
        player.spectator = true;
        assertFalse(player.canStartSwimming());
        player.spectator = false;
        suppressed = true;
        assertFalse(player.canStartSwimming(), "A held wet sample must not bypass live slide suppression");
        suppressed = false;

        level.footBlock = Blocks.STONE.defaultBlockState();
        assertFalse(player.canStartSwimming());
        level.footBlock = Blocks.LAVA.defaultBlockState();
        assertFalse(player.canStartSwimming());

        suppressed = true;
        level.nativeWater = true;
        sample(DEEP);
        assertTrue(player.canStartSwimming(), "The native water predicate wins independently of authored contact");
        player.sprinting = true;
        player.updateSwimming();
        assertTrue(player.isSwimming());
        level.nativeWater = false;
        level.footBlock = Blocks.AIR.defaultBlockState();
        sample(DEEP);
        player.updateSwimming();
        assertFalse(player.isSwimming());
    }

    @Test
    void clientLevelHydroObservationRequiresActualImmersionAndPreservesNativeWater() throws ReflectiveOperationException {
        sample(DEEP);
        assertTrue(Rac1HydroWater.observe(player).propulsion());
        sample(new Vec3(DEEP.x, BASIN.minY - .25, DEEP.z));
        assertTrue(player.isInWater() && player.isEyeInFluid(FluidTags.WATER));
        assertEquals(Rac1HydroWater.Mode.WADING, Rac1HydroWater.observe(player).mode());
        assertFalse(Rac1HydroWater.observe(player).propulsion());

        suppressed = true;
        sample(DEEP);
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode());
        level.nativeWater = true;
        // The offline test loader has no world datapack tag reload; supply the vanilla tag for this probe.
        var holder = Fluids.WATER.builtInRegistryHolder();
        var originalTags = holder.tags().toList();
        var tags = new HashSet<>(originalTags);
        tags.add(FluidTags.WATER);
        var bindTags = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
        bindTags.setAccessible(true);
        try {
            bindTags.invoke(holder, tags);
            sample(DEEP);
            assertTrue(player.canStartSwimming());
            assertTrue(Rac1HydroWater.observe(player).propulsion());
        } finally {
            bindTags.invoke(holder, originalTags);
        }
    }

    private void sample(Vec3 feet) throws ReflectiveOperationException {
        field(Entity.class, "position").set(player, feet);
        field(Entity.class, "blockPosition").set(player, BlockPos.containing(feet));
        player.setBoundingBox(new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3));
        player.updateBodyWater();
        updateEyes.invoke(player);
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        return type.cast(unsafe.getMethod("allocateInstance", Class.class)
                .invoke(field(unsafe, "theUnsafe").get(null), type));
    }

    // Local stubs only: exercise the transformed fluid sampler and Player/Entity posture methods without a game.
    private static final class ProbeLevel extends ClientLevel {
        private BlockState footBlock;
        private boolean nativeWater;
        private WorldBorder border;

        private ProbeLevel() {
            super(null, null, null, null, 0, 0, null, null, false, 0);
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            return nativeWater ? Blocks.WATER.defaultBlockState()
                    : pos.equals(BlockPos.containing(DEEP)) ? footBlock : Blocks.AIR.defaultBlockState();
        }

        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB area) { return List.of(); }
        @Override public Iterable<VoxelShape> getBlockCollisions(Entity entity, AABB area) { return List.of(); }
    }

    private static final class ProbePlayer extends Player {
        private boolean sprinting;
        private boolean swimming;
        private boolean passenger;
        private boolean spectator;
        private boolean fallFlying;

        private ProbePlayer(Level level, GameProfile profile) {
            super(level, BlockPos.ZERO, 0, profile);
        }

        void updateBodyWater() { updateInWaterStateAndDoFluidPushing(); }
        @Override public boolean touchingUnloadedChunk() { return false; }
        @Override public boolean isSprinting() { return sprinting; }
        @Override public boolean isSwimming() { return swimming; }
        @Override public void setSwimming(boolean swimming) { this.swimming = swimming; }
        @Override public boolean isPassenger() { return passenger; }
        @Override public boolean isSpectator() { return spectator; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isFallFlying() { return fallFlying; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isAutoSpinAttack() { return false; }
        @Override public boolean onClimbable() { return false; }
        @Override public Pose getPose() { return Pose.STANDING; }
        @Override public boolean hasEffect(Holder<MobEffect> effect) { return false; }
        @Override public double getAttributeValue(Holder<Attribute> attribute) { return 0; }
        @Override public int getAirSupply() { return getMaxAirSupply(); }
    }
}
