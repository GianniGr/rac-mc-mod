package com.github.giannigr.racmc.novalis.platform;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/** Network-tracked native collision body. The level's platform save owns its lifecycle and position. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class NovalisPlatformEntity extends Entity {
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_platform");
    private static final EntityDataAccessor<Integer> PLACEMENT =
            SynchedEntityData.defineId(NovalisPlatformEntity.class, EntityDataSerializers.INT);
    private static EntityType<NovalisPlatformEntity> type;
    private Vec3 target;
    private int steps;

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ENTITY_TYPE, ID, () -> {
            type = EntityType.Builder.<NovalisPlatformEntity>of(NovalisPlatformEntity::new, MobCategory.MISC)
                    .sized(2.75F, .375F).clientTrackingRange(10).updateInterval(1)
                    .noSave().noSummon().build(ID.toString());
            return type;
        });
    }

    public static EntityType<NovalisPlatformEntity> registeredType() {
        return type;
    }

    private NovalisPlatformEntity(EntityType<NovalisPlatformEntity> type, Level level) {
        super(type, level);
        noPhysics = true; // motion is committed only after the deck and every rider pass their sweeps
    }

    static NovalisPlatformEntity create(Level level, PlatformRoute route, Vec3 top) {
        var entity = new NovalisPlatformEntity(type, level);
        entity.getEntityData().set(PLACEMENT, route.placement());
        entity.setPos(top);
        return entity;
    }

    public @Nullable PlatformRoute route() {
        return NovalisPlatforms.route(level(), getEntityData().get(PLACEMENT));
    }

    @Override
    protected AABB makeBoundingBox() {
        var platform = route();
        return platform == null ? super.makeBoundingBox() : platform.deck(position());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(PLACEMENT, 0);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (PLACEMENT.equals(key)) reapplyPosition();
    }

    @Override public boolean canBeCollidedWith() { return route() != null && !isRemoved(); }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        target = new Vec3(x, y, z);
        this.steps = 2;
    }

    @Override
    public void tick() {
        if (level().isClientSide && steps > 0) {
            setPos(position().lerp(target, 1.0 / steps));
            steps--;
        }
    }

    /** Publish the admitted deck and carry each accepted rider in the same server tick. */
    void publishAcceptedPose(Vec3 top, Vec3 step, List<Entity> riders) {
        setPos(top);
        for (var rider : riders) {
            rider.setPos(rider.position().add(step));
            rider.setOnGround(true);
            rider.resetFallDistance();
            if (rider instanceof ServerPlayer player) PlatformCarryNetwork.send(player, this, step);
        }
    }

    /** A local rider sees the exact collision pose associated with the accepted carriage frame. */
    public void alignLocalRider(Vec3 top, Vec3 displacement) {
        if (!level().isClientSide) return;
        Vec3 previous = top.subtract(displacement);
        xo = previous.x;
        yo = previous.y;
        zo = previous.z;
        setPos(top);
        steps = 0;
    }
}
