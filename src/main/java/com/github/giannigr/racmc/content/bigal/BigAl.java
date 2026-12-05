package com.github.giannigr.racmc.content.bigal;

import com.github.giannigr.racmc.content.item.RacMcItems;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;

/** Persistent, stationary Kerwan mechanic. Placement and conversation belong to the server. */
public final class BigAl extends Entity {
    private static final EntityDataAccessor<Float> IDLE_YAW =
            SynchedEntityData.defineId(BigAl.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> GREETING_YAW =
            SynchedEntityData.defineId(BigAl.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Long> TURN_STARTED =
            SynchedEntityData.defineId(BigAl.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> LOOK_YAW =
            SynchedEntityData.defineId(BigAl.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> LOOK_PITCH =
            SynchedEntityData.defineId(BigAl.class, EntityDataSerializers.FLOAT);
    private static final long UNTURNED = -1;
    private static final long TURNED = -2;
    private static final float TURN_TICKS = 10;
    private static final double WATCH_DISTANCE_SQUARED = 8 * 8;
    private static final int WATCH_TICKS = 40;
    // Retail .01 units per 60 Hz update, expressed per 20 Hz Minecraft tick.
    private static final double MOTION_SQUARED = .03 * .03;
    private static final Component GREETING = Component.translatable("message.racmc.big_al.greeting");

    private record Observer(Vec3 position, long sampledAt, long watchUntil) {}

    private final Map<UUID, Observer> observers = new HashMap<>();
    private float oldLookYaw, lookYaw, oldLookPitch, lookPitch;

    public BigAl(EntityType<? extends BigAl> type, Level level) {
        super(type, level);
        blocksBuilding = true;
        setNoGravity(true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(IDLE_YAW, -180f);
        builder.define(GREETING_YAW, 0f);
        builder.define(TURN_STARTED, UNTURNED);
        builder.define(LOOK_YAW, 0f);
        builder.define(LOOK_PITCH, 0f);
    }

    void placeAt(Vec3 feet, float authoredYaw) {
        entityData.set(IDLE_YAW, Mth.wrapDegrees(authoredYaw + 180));
        moveTo(feet.x, feet.y, feet.z, visualFacing(0), 0);
    }

    /** The one body turn is timed on the server clock, including for newly tracking clients. */
    public float visualFacing(float partialTick) {
        float idle = entityData.get(IDLE_YAW);
        long start = entityData.get(TURN_STARTED);
        if (start == UNTURNED) return idle;
        float greeting = entityData.get(GREETING_YAW);
        if (start == TURNED) return greeting;
        return turnFacing(idle, greeting, level().getGameTime() - start + partialTick);
    }

    static float turnFacing(float idle, float greeting, float elapsed) {
        return Mth.wrapDegrees(Mth.rotLerp(Mth.clamp(elapsed / TURN_TICKS, 0, 1), idle, greeting));
    }

    static float yawToward(Vec3 offset, float fallback) {
        return offset.horizontalDistanceSqr() == 0 ? fallback
                : Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-offset.x, offset.z)));
    }

    public float visualLookYaw(float partialTick) {
        return level().isClientSide ? Mth.lerp(partialTick, oldLookYaw, lookYaw) : entityData.get(LOOK_YAW);
    }

    public float visualLookPitch(float partialTick) {
        return level().isClientSide ? Mth.lerp(partialTick, oldLookPitch, lookPitch) : entityData.get(LOOK_PITCH);
    }

    @Override public void tick() {
        super.tick();
        if (level() instanceof ServerLevel level) {
            long start = entityData.get(TURN_STARTED);
            if (start >= 0 && level.getGameTime() - start >= TURN_TICKS) {
                entityData.set(TURN_STARTED, TURNED);
            }
            setYRot(visualFacing(0));
            setDeltaMovement(Vec3.ZERO);
            if (entityData.get(TURN_STARTED) < 0) watchNearbyPlayer(level);
        } else {
            oldLookYaw = lookYaw;
            oldLookPitch = lookPitch;
            lookYaw = entityData.get(LOOK_YAW);
            lookPitch = entityData.get(LOOK_PITCH);
        }
    }

    private void watchNearbyPlayer(ServerLevel level) {
        long now = level.getGameTime();
        UUID closest = null;
        double closestDistance = WATCH_DISTANCE_SQUARED;
        float targetYaw = 0;
        float targetPitch = 0;
        for (var player : level.players()) {
            Vec3 offset = player.position().subtract(position());
            double distance = offset.horizontalDistanceSqr();
            float relativeYaw = Mth.wrapDegrees(yawToward(offset, getYRot()) - getYRot());
            UUID id = player.getUUID();
            if (!player.isAlive() || player.isSpectator() || distance >= WATCH_DISTANCE_SQUARED
                    || distance == 0 || Math.abs(relativeYaw) >= 90) {
                continue;
            }
            var old = observers.get(id);
            long watchUntil = old == null ? now : old.watchUntil();
            if (old != null && old.position().distanceToSqr(player.position()) > MOTION_SQUARED) {
                watchUntil = now + WATCH_TICKS;
            }
            observers.put(id, new Observer(player.position(), now, watchUntil));
            if (watchUntil > now && (closest == null || distance < closestDistance
                    || (distance == closestDistance && id.compareTo(closest) < 0))) {
                closest = id;
                closestDistance = distance;
                targetYaw = relativeYaw;
                // Retail measures from actor position + 1 to the observer's body center.
                double height = player.getY(.5) - (getY() + 1);
                targetPitch = (float) Math.toDegrees(Math.atan2(-height, Math.sqrt(distance)));
            }
        }
        observers.values().removeIf(observer -> observer.sampledAt() != now);
        entityData.set(LOOK_YAW, Mth.approach(entityData.get(LOOK_YAW), Mth.clamp(targetYaw, -90, 90), 8));
        entityData.set(LOOK_PITCH, Mth.approach(entityData.get(LOOK_PITCH), Mth.clamp(targetPitch, -30, 30), 5));
    }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator()) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer visitor) || visitor.level() != level()
                || !isAlive() || !visitor.canInteractWithEntity(this, 0)) {
            return InteractionResult.FAIL;
        }
        if (entityData.get(TURN_STARTED) == UNTURNED) {
            entityData.set(GREETING_YAW, yawToward(visitor.position().subtract(position()), visualFacing(0)));
            entityData.set(TURN_STARTED, level().getGameTime());
            observers.clear();
            entityData.set(LOOK_YAW, 0f);
            entityData.set(LOOK_PITCH, 0f);
        }
        visitor.sendSystemMessage(GREETING);
        return InteractionResult.CONSUME;
    }

    @Override public boolean isPickable() { return isAlive(); }
    @Override public boolean canBeCollidedWith() { return isAlive(); }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean isIgnoringBlockTriggers() { return true; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public boolean startRiding(Entity vehicle, boolean force) { return false; }
    @Override public ItemStack getPickResult() { return new ItemStack(RacMcItems.BIG_AL_SPAWN_EGG.get()); }

    @Override public boolean skipAttackInteraction(Entity attacker) {
        if (attacker instanceof ServerPlayer player && player.isCreative()
                && player.canInteractWithEntity(this, 0) && player.serverLevel().mayInteract(player, blockPosition())) {
            discard();
            return true;
        }
        return super.skipAttackInteraction(attacker);
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        boolean turned = tag.getBoolean("Turned");
        float authored = tag.contains("AuthoredYaw", Tag.TAG_FLOAT) ? tag.getFloat("AuthoredYaw") : getYRot();
        if (!Float.isFinite(authored)) authored = 0f;
        float greeting = tag.getFloat("GreetingYaw");
        boolean hasGreeting = turned && tag.contains("GreetingYaw", Tag.TAG_FLOAT) && Float.isFinite(greeting);
        // Keep the last facing from older saves, and let their next greeting correct it.
        entityData.set(IDLE_YAW, Mth.wrapDegrees(turned && !hasGreeting ? authored : authored + 180));
        entityData.set(GREETING_YAW, hasGreeting ? Mth.wrapDegrees(greeting) : 0f);
        entityData.set(TURN_STARTED, hasGreeting ? TURNED : UNTURNED);
        setYRot(visualFacing(0));
        setNoGravity(true);
    }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("AuthoredYaw", Mth.wrapDegrees(entityData.get(IDLE_YAW) - 180));
        boolean turned = entityData.get(TURN_STARTED) != UNTURNED;
        tag.putBoolean("Turned", turned);
        if (turned) tag.putFloat("GreetingYaw", entityData.get(GREETING_YAW));
    }
}
