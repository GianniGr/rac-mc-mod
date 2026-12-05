package com.github.giannigr.racmc.gameplay.movers.platform;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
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
    private static final EntityDataAccessor<CompoundTag> ACCEPTED_TOP =
            SynchedEntityData.defineId(NovalisPlatformEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static EntityType<NovalisPlatformEntity> type;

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
        return createTracked(level, route.placement(), top);
    }

    public static NovalisPlatformEntity createTracked(Level level, int placement, Vec3 top) {
        var entity = new NovalisPlatformEntity(type, level);
        entity.getEntityData().set(PLACEMENT, placement);
        entity.setAcceptedTop(top);
        return entity;
    }

    public int placement() {
        return getEntityData().get(PLACEMENT);
    }

    public boolean hasAcceptedTop() {
        return !getEntityData().get(ACCEPTED_TOP).isEmpty();
    }

    /** Kerwan's revision belongs to the exact pivot in the same tracked item. */
    public void stampLedgePose(long revision) {
        var top = getEntityData().get(ACCEPTED_TOP).copy();
        top.putLong("LedgeRevision", revision);
        getEntityData().set(ACCEPTED_TOP, top);
    }

    public long trackedLedgeRevision() {
        var top = getEntityData().get(ACCEPTED_TOP);
        return top.contains("LedgeRevision", Tag.TAG_LONG)
                && position().equals(new Vec3(top.getDouble("X"), top.getDouble("Y"), top.getDouble("Z")))
                ? top.getLong("LedgeRevision") : -1;
    }

    /** The owner may need the dirty item before the next vanilla entity tracking tick. */
    public ClientboundSetEntityDataPacket acceptedTopPacket() {
        return new ClientboundSetEntityDataPacket(getId(),
                List.of(SynchedEntityData.DataValue.create(ACCEPTED_TOP, getEntityData().get(ACCEPTED_TOP).copy())));
    }

    public @Nullable PlatformRoute route() {
        return NovalisPlatforms.route(level(), placement());
    }

    @Override
    protected AABB makeBoundingBox() {
        var platform = route();
        return platform == null ? super.makeBoundingBox() : platform.deck(position());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(PLACEMENT, 0);
        builder.define(ACCEPTED_TOP, new CompoundTag());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (PLACEMENT.equals(key)) reapplyPosition();
        if (ACCEPTED_TOP.equals(key) && level().isClientSide) {
            var coordinates = getEntityData().get(ACCEPTED_TOP);
            applyClientTop(new Vec3(coordinates.getDouble("X"), coordinates.getDouble("Y"),
                    coordinates.getDouble("Z")), position());
        }
    }

    @Override public boolean canBeCollidedWith() { return route() != null && !isRemoved(); }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        // Tracking still supplies the spawn position. Relative updates round to 1/4096 block
        // and must not overwrite the exact solid cap used by carriage and packet replay.
    }

    @Override
    public void tick() {} // The level's accepted steps own all simulation.

    private void setAcceptedTop(Vec3 top) {
        setPos(top);
        var coordinates = new CompoundTag();
        coordinates.putDouble("X", top.x);
        coordinates.putDouble("Y", top.y);
        coordinates.putDouble("Z", top.z);
        getEntityData().set(ACCEPTED_TOP, coordinates);
    }

    public void publishAcceptedPose(Vec3 top, Vec3 step, List<Entity> riders) {
        publishAcceptedPose(top, step, riders, List.of());
    }

    /** Publish the admitted deck and translate all checked bodies in the same server tick. */
    public void publishAcceptedPose(Vec3 top, Vec3 step, List<Entity> riders, List<ServerPlayer> pushed) {
        setAcceptedTop(top);
        for (var rider : riders) translate(rider, step, true);
        for (var actor : pushed) translate(actor, step, false);
    }

    private void translate(Entity actor, Vec3 step, boolean supported) {
        actor.setPos(actor.position().add(step));
        if (supported) {
            actor.setOnGround(true);
            actor.resetFallDistance();
        }
        if (actor instanceof ServerPlayer player) PlatformCarryNetwork.send(player, this, step);
    }

    /** A local rider sees the exact collision pose associated with the accepted carriage frame. */
    public void alignLocalRider(Vec3 top, Vec3 displacement) {
        if (!level().isClientSide) return;
        applyClientTop(top, top.subtract(displacement));
    }

    private void applyClientTop(Vec3 top, Vec3 previous) {
        if (top.equals(position())) return;
        xo = previous.x;
        yo = previous.y;
        zo = previous.z;
        setPos(top);
    }
}
