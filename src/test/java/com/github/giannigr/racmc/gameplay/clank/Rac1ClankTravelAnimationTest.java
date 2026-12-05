package com.github.giannigr.racmc.gameplay.clank;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.WalkAnimationState;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1ClankTravelAnimationTest {
    @Test
    void acceptedLocalTravelAdvancesNativeAnimationOnceAndFallbackResumesIt() throws Exception {
        var level = allocate(ClientLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        var player = allocate(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "entityData").set(player, player.initialSynchedData());
        field(Player.class, "abilities").set(player, new Abilities());
        field(LivingEntity.class, "walkAnimation").set(player, new WalkAnimationState());
        var position = field(Entity.class, "position");
        position.set(player, Vec3.ZERO);
        player.replacementMovement = new Vec3(0.125, 0.5, 0);
        var prediction = field(Rac1ClankTravel.class, "prediction");
        @SuppressWarnings("unchecked")
        var previous = (Predicate<Player>) prediction.get(null);
        try {
            Rac1ClankTravel.prediction(actor -> {
                if (actor != player || player.replacementMovement == null) return false;
                if (player.movedTick != player.tickCount) {
                    player.movedTick = player.tickCount;
                    setPosition(position, player, player.position().add(player.replacementMovement));
                }
                return true;
            });

            var expected = new WalkAnimationState();
            player.nextTick();
            player.travel(Vec3.ZERO);
            assertEquals(new Vec3(0.125, 0.5, 0), player.position());
            expected.update(0.5F, 0.4F); // Vanilla uses only horizontal distance for players.
            assertAnimation(expected, player);
            player.travel(Vec3.ZERO);
            assertAnimation(expected, player);

            // A packet correction and its replay are position writes outside Player.travel.
            position.set(player, new Vec3(2, 1, 0));
            position.set(player, new Vec3(3, 2, 0));
            assertAnimation(expected, player);
            player.nextTick();
            player.travel(Vec3.ZERO);
            expected.update(0.5F, 0.4F);
            assertAnimation(expected, player);

            player.replacementMovement = null;
            player.nextTick();
            player.travel(Vec3.ZERO);
            expected.update(0, 0.4F);
            assertAnimation(expected, player);

            player.nextTick();
            position.set(player, player.position().add(0, 0, 0.1875));
            player.travel(Vec3.ZERO);
            expected.update(0.75F, 0.4F);
            assertAnimation(expected, player);

            player.replacementMovement = new Vec3(0, 0.5, 0);
            player.nextTick();
            player.travel(Vec3.ZERO);
            expected.update(0, 0.4F);
            assertAnimation(expected, player);
        } finally {
            Rac1ClankTravel.prediction(previous);
        }
    }

    private static void assertAnimation(WalkAnimationState expected, Player player) {
        assertEquals(expected.position(), player.walkAnimation.position(), 1e-6F);
        assertEquals(expected.position(0.5F), player.walkAnimation.position(0.5F), 1e-6F);
        assertEquals(expected.speed(0), player.walkAnimation.speed(0), 1e-6F);
        assertEquals(expected.speed(0.5F), player.walkAnimation.speed(0.5F), 1e-6F);
        assertEquals(expected.speed(1), player.walkAnimation.speed(1), 1e-6F);
    }

    private static void setPosition(Field position, Player player, Vec3 value) {
        try {
            position.set(player, value);
        } catch (IllegalAccessException error) {
            throw new AssertionError(error);
        }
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

    // Exercise transformed Player.travel and native WalkAnimationState without starting a client.
    private static final class ProbePlayer extends LocalPlayer {
        int movedTick;
        Vec3 replacementMovement;

        private ProbePlayer() {
            super(null, null, null, null, null, false, false);
        }

        SynchedEntityData initialSynchedData() throws ReflectiveOperationException {
            var builder = new SynchedEntityData.Builder(this);
            // Entity's constructor seeds these entries before the virtual definition hook.
            builder.define(baseData("DATA_SHARED_FLAGS_ID"), (byte) 0);
            builder.define(baseData("DATA_AIR_SUPPLY_ID"), getMaxAirSupply());
            builder.define(baseData("DATA_CUSTOM_NAME_VISIBLE"), false);
            builder.define(baseData("DATA_CUSTOM_NAME"), Optional.empty());
            builder.define(baseData("DATA_SILENT"), false);
            builder.define(baseData("DATA_NO_GRAVITY"), false);
            builder.define(baseData("DATA_POSE"), Pose.STANDING);
            builder.define(baseData("DATA_TICKS_FROZEN"), 0);
            defineSynchedData(builder);
            return builder.build();
        }

        @SuppressWarnings("unchecked")
        private static <T> EntityDataAccessor<T> baseData(String name) throws ReflectiveOperationException {
            return (EntityDataAccessor<T>) field(Entity.class, name).get(null);
        }

        void nextTick() {
            setOldPosAndRot();
            tickCount++;
        }

        @Override public boolean isSwimming() { return false; }
        @Override public boolean isControlledByLocalInstance() { return false; }
    }
}
