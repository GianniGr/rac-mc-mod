package com.github.giannigr.racmc.rilgar.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** The public car and its server-owned passenger. Vanilla tracks position, rotation and the passenger list. */
@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class RilgarTaxiEntity extends Entity {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "rilgar_taxi");
    private static final EntityDataAccessor<Boolean> TRAVELLING =
            SynchedEntityData.defineId(RilgarTaxiEntity.class, EntityDataSerializers.BOOLEAN);
    private static EntityType<RilgarTaxiEntity> type;

    private ServerPlayer boarding;
    private Vec3 checkedExit;
    private Vec3 target;
    private float targetYaw;
    private int steps;

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ENTITY_TYPE, ID, () -> {
            type = EntityType.Builder.<RilgarTaxiEntity>of(RilgarTaxiEntity::new, MobCategory.MISC)
                    .sized(3F, 2.2F).clientTrackingRange(10).updateInterval(1)
                    .noSave().noSummon().build(ID.toString());
            return type;
        });
    }

    public static EntityType<RilgarTaxiEntity> registeredType() { return type; }

    private RilgarTaxiEntity(EntityType<RilgarTaxiEntity> type, Level level) {
        super(type, level);
        noPhysics = true; // Transport changes the pivot only after checking all swept native shapes.
        setNoGravity(true);
    }

    static RilgarTaxiEntity create(Level level, TaxiRoute.Pose dock) {
        var taxi = new RilgarTaxiEntity(type, level);
        taxi.apply(dock);
        taxi.setOldPosAndRot();
        return taxi;
    }

    void apply(TaxiRoute.Pose pose) {
        setPos(pose.pivot());
        setYRot(pose.yaw());
        if (getFirstPassenger() != null) positionRider(getFirstPassenger());
    }

    void travelling(boolean moving) { entityData.set(TRAVELLING, moving); }
    public boolean travelling() { return entityData.get(TRAVELLING); }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer rider) RilgarTaxis.interact(rider, this);
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override protected Component getTypeName() { return Component.literal("Rilgar Taxi"); }

    boolean board(ServerPlayer rider) {
        boarding = rider;
        try {
            return rider.startRiding(this, true);
        } finally {
            boarding = null;
        }
    }

    boolean accepts(Entity rider) { return rider == boarding && !isVehicle(); }

    @Override protected boolean canAddPassenger(Entity rider) { return accepts(rider); }

    boolean release(ServerPlayer rider, Vec3 feet) {
        if (rider.getVehicle() != this) return true;
        checkedExit = feet;
        try {
            rider.stopRiding();
            return rider.getVehicle() != this;
        } finally {
            checkedExit = null;
        }
    }

    boolean allowsRelease() { return checkedExit != null || isRemoved(); }

    @Override public Vec3 getDismountLocationForPassenger(LivingEntity rider) {
        return checkedExit == null ? rider.position() : checkedExit;
    }

    @Override protected void positionRider(Entity passenger, MoveFunction move) {
        var seat = TaxiSpace.seat(position());
        move.accept(passenger, seat.x, seat.y, seat.z);
        passenger.setDeltaMovement(Vec3.ZERO);
        passenger.resetFallDistance();
    }

    // A spectator can track the car; a passenger never controls its vehicle movement packets.
    @Override public boolean isPickable() { return !isRemoved() && !isInvisible(); }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public void push(Entity other) {}
    @Override public void move(MoverType type, Vec3 motion) {}
    @Override public void setAsInsidePortal(Portal portal, BlockPos pos) {}

    @Override protected AABB makeBoundingBox() {
        Vec3 center = position();
        return new AABB(center.add(-1.5, -.8, -1.5), center.add(1.5, 1.4, 1.5));
    }

    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(1.3, .5, 1.3); }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        target = new Vec3(x, y, z);
        targetYaw = yaw;
        this.steps = 2;
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide && steps > 0) {
            apply(new TaxiRoute.Pose(position().lerp(target, 1.0 / steps),
                    Mth.rotLerp(1.0F / steps, getYRot(), targetYaw)));
            steps--;
        }
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(TRAVELLING, false); }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
