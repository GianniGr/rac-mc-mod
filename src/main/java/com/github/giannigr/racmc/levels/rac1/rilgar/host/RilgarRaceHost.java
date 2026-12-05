package com.github.giannigr.racmc.levels.rac1.rilgar.host;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Persistent Race Girl actor at the upper plaza. Menu and race state are transient. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class RilgarRaceHost extends Entity implements RilgarRaceLobby.Host {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(
            RacMcConstants.MOD_ID, "rilgar_race_host");
    public static final DeferredHolder<EntityType<?>, EntityType<RilgarRaceHost>> TYPE =
            DeferredHolder.create(Registries.ENTITY_TYPE, ID);

    public RilgarRaceHost(EntityType<? extends RilgarRaceHost> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    /** Loaded-only lookup for the server-side lobby controls. */
    public static Optional<RilgarRaceHost> find(ServerLevel level) {
        return level.getServer().isSameThread() ? Optional.ofNullable(RilgarHostSite.current(level)) : Optional.empty();
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ENTITY_TYPE, ID, () -> EntityType.Builder
                .<RilgarRaceHost>of(RilgarRaceHost::new, MobCategory.MISC)
                .sized(.6f, 1.5f).eyeHeight(1.30f).clientTrackingRange(8)
                .fireImmune().noSummon().build(ID.toString()));
    }

    /** Server authority for this exact actor, also used to recheck lobby participants. */
    @Override public boolean canInteract(ServerPlayer player) {
        var level = player.serverLevel();
        return level.getServer().isSameThread() && level() == level
                && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.isSleeping() && !player.getAbilities().flying && !player.isFallFlying()
                && !player.isPassenger() && !player.isVehicle() && !player.hasDisconnected()
                && player.connection != null && player.connection.isAcceptingMessages()
                && level.getServer().getPlayerList().getPlayer(player.getUUID()) == player
                && !isRemoved() && level.getEntity(getUUID()) == this && level.getEntity(getId()) == this
                && RilgarHostSite.current(level) == this
                && player.canInteractWithEntity(this, 0) && player.hasLineOfSight(this)
                && NovalisTerrainSupport.hasSafeSupport(level, this, getBoundingBox());
    }

    @Override public UUID id() { return getUUID(); }

    @Override public Optional<RilgarRaceLobby.ReturnSpot> returnSpot(ServerPlayer player) {
        return player.level() == level() ? RilgarHostSite.returnSpot(player) : Optional.empty();
    }

    public static Component label() {
        return Component.translatableWithFallback("entity.racmc.rilgar_race_host", "Race Girl");
    }

    @Override protected Component getTypeName() { return label(); }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator()) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        return player instanceof ServerPlayer visitor && RilgarHostMenu.open(visitor, this)
                ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }

    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public void push(double x, double y, double z) {}
    @Override public void move(MoverType type, Vec3 movement) {}
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
