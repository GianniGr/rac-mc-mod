package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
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

/** Loaded-only view; authored art and the mechanism query read this same tracked pivot. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class WaterworksStoneEntity extends Entity {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "waterworks_stone");
    private static final EntityDataAccessor<Integer> ROW =
            SynchedEntityData.defineId(WaterworksStoneEntity.class, EntityDataSerializers.INT);
    private static EntityType<WaterworksStoneEntity> type;

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ENTITY_TYPE, ID, () -> {
            type = EntityType.Builder.<WaterworksStoneEntity>of(WaterworksStoneEntity::new, MobCategory.MISC)
                    .sized((float) (2 * WaterworksStones.CAP_HALF), (float) WaterworksStones.CAP_DEPTH)
                    .clientTrackingRange(10).updateInterval(1)
                    .noSave().noSummon().build(ID.toString());
            return type;
        });
    }

    public static EntityType<WaterworksStoneEntity> registeredType() { return type; }

    private WaterworksStoneEntity(EntityType<WaterworksStoneEntity> type, Level level) {
        super(type, level);
        noPhysics = true; // Mechanism query uses the exact cap instead of the vanilla entity collision proxy.
    }

    static WaterworksStoneEntity create(Level level, int row, Vec3 position) {
        var view = new WaterworksStoneEntity(type, level);
        view.getEntityData().set(ROW, row);
        view.setPos(position);
        return view;
    }

    public int placement() {
        int row = getEntityData().get(ROW);
        return WaterworksStones.ROWS.contains(row) ? row : -1;
    }

    public MechanismBox cap() {
        var half = new Vec3(WaterworksStones.CAP_HALF, WaterworksStones.CAP_DEPTH * .5, WaterworksStones.CAP_HALF);
        return new MechanismBox(position().add(0, -half.y, 0), new Vec3(1, 0, 0), new Vec3(0, 1, 0),
                new Vec3(0, 0, 1), half);
    }

    @Override protected AABB makeBoundingBox() { return cap().bounds(); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(ROW, -1); }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        setPos(x, y, z);
    }
}
