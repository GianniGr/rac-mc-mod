package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.block.Rac1VendorVisualState;
import com.github.giannigr.racmc.item.RacMcEntities;
import com.github.giannigr.racmc.shop.Rac1ShopNetwork;
import com.github.giannigr.racmc.shop.Rac1ShopTransactionServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;

/** Stationary native use target. The level owns its view; the player's receipts outlive it. */
public final class NovalisNpc extends Entity {
    private static final NovalisNpcSite[] SITES = NovalisNpcSite.values();
    private static final EntityDataAccessor<Integer> SITE =
            SynchedEntityData.defineId(NovalisNpc.class, EntityDataSerializers.INT);
    private final Rac1VendorVisualState vendorVisual;

    public NovalisNpc(EntityType<? extends NovalisNpc> type, Level level) {
        super(type, level);
        vendorVisual = level.isClientSide ? new Rac1VendorVisualState() : null;
        setNoGravity(true);
    }

    static NovalisNpc create(ServerLevel level, NovalisNpcSite site) {
        var npc = new NovalisNpc(RacMcEntities.NOVALIS_NPC.get(), level);
        npc.entityData.set(SITE, site.ordinal());
        return npc;
    }

    void standAt(Vec3 feet) {
        moveTo(feet.x, feet.y, feet.z, site().facing(), 0);
    }

    public NovalisNpcSite site() {
        return SITES[entityData.get(SITE)];
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SITE, NovalisNpcSite.GADGETRON.ordinal());
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override protected Component getTypeName() { return Component.literal(site().label()); }
    @Override public boolean isPickable() { return isAlive(); }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE; }

    @Override public void tick() {
        super.tick();
        if (vendorVisual == null || site() != NovalisNpcSite.GADGETRON) return;
        // The vendor animation measures distances in the source level, rather than the
        // fitted placeable kiosk's coordinate scale used by Rac1VendorVisualState.
        double scale = Rac1VendorVisualState.REFERENCE_SCALE / NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
        double nearest = Double.POSITIVE_INFINITY;
        for (Player player : level().players()) {
            Vec3 offset = player.position().subtract(position()).scale(scale);
            nearest = Math.min(nearest, vendorVisual.playerDistanceSquared(player.isAlive(),
                    player.isSpectator(), offset.x, offset.y, offset.z));
        }
        vendorVisual.tick(vendorVisual.contains(nearest, 0));
    }

    public float vendorLogoGrowth(float partialTick) {
        return vendorVisual == null ? 0 : vendorVisual.growth(partialTick);
    }

    public boolean canUse(Player player) {
        return isAlive() && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && level().dimension().equals(NovalisLevel.LEVEL) && player.level() == level()
                && level().hasChunkAt(blockPosition()) && player.canInteractWithEntity(this, 0)
                && player.hasLineOfSight(this) && (site() != NovalisNpcSite.GADGETRON || vendorReach(player));
    }

    private boolean vendorReach(Player player) {
        var delta = position().subtract(player.position());
        double scale = NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
        return delta.horizontalDistanceSqr() <= 16 * scale * scale && Math.abs(delta.y) <= 2 * scale;
    }

    public boolean available(ServerPlayer player) {
        return player.server.isSameThread() && canUse(player) && player.containerMenu == player.inventoryMenu
                && player.serverLevel().mayInteract(player, blockPosition())
                && NovalisNpcWorld.isCurrent(player.serverLevel(), this);
    }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer visitor) || !available(visitor)) return InteractionResult.FAIL;

        switch (site()) {
            case GADGETRON -> Rac1ShopTransactionServer.get(visitor.server).open(visitor, this)
                    .ifPresent(opened -> Rac1ShopNetwork.opened(visitor, opened));
            case PLUMBER -> NovalisNpcProgress.talkToPlumber(visitor, this);
            case CHAIRMAN -> NovalisNpcProgress.talkToChairman(visitor, this);
        }
        return InteractionResult.CONSUME;
    }
}
