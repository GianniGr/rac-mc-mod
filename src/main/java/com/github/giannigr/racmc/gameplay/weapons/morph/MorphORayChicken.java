package com.github.giannigr.racmc.gameplay.weapons.morph;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.weapons.Rac1ActorBurst;
import com.github.giannigr.racmc.gameplay.weapons.decoy.DecoyRules;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;

/** Native chicken lifecycle and save data; a separate type selects the imported retail model. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class MorphORayChicken extends Chicken {
    public static final String KEY = "morph_o_ray_chicken";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, KEY);
    private static final EntityDataAccessor<Boolean> GOLD =
            SynchedEntityData.defineId(MorphORayChicken.class, EntityDataSerializers.BOOLEAN);

    private final Set<UUID> redirected = new HashSet<>();
    private UUID goldOwner;
    private boolean burst;

    public MorphORayChicken(EntityType<? extends Chicken> type, Level level) {
        super(type, level);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(GOLD, false);
    }

    public boolean isGold() { return entityData.get(GOLD); }

    void prepareGold(UUID owner) {
        if (goldOwner != null) throw new IllegalStateException("Morph chicken already has a Gold owner");
        goldOwner = owner;
        entityData.set(GOLD, true);
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(getMaxHealth() * 4);
        setHealth(getMaxHealth());
    }

    @Override public void tick() {
        super.tick();
        if (!isGold() || !isAlive() || !(level() instanceof ServerLevel level)
                || MorphORayConversion.staged(level, this)) return;
        grow(level);
        if ((tickCount + getId()) % 4 == 0) lure(level);
    }

    private void grow(ServerLevel level) {
        var scale = getAttribute(Attributes.SCALE);
        double before = scale.getBaseValue();
        if (before >= 4) return;
        // The source closes 10% of the remaining gap per 60 Hz update.
        float next = (float) (before > 3.99 ? 4 : before + (4 - before) * (1 - .9 * .9 * .9));
        var bounds = getDefaultDimensions(getPose()).scale(next).makeBoundingBox(position());
        if (DecoyRules.loaded(level, bounds) && level.noCollision(this, bounds)) scale.setBaseValue(next);
    }

    private void lure(ServerLevel level) {
        var owner = activeOwner(level);
        if (owner == null) {
            releaseTargets(level);
            return;
        }
        for (var id : new ArrayList<>(redirected)) {
            if (!(level.getEntity(id) instanceof Mob mob) || mob.getTarget() != this) {
                redirected.remove(id);
            } else if (!DecoyRules.canLure(level, owner, this, mob)) {
                mob.setTarget(null);
                if (mob.getTarget() != this) redirected.remove(id);
            }
        }
        for (var mob : level.getEntitiesOfClass(Mob.class, getBoundingBox().inflate(DecoyRules.LURE_RADIUS),
                candidate -> prefersThis(owner, candidate))) {
            if (!isAlive() || activeOwner(level) != owner) return;
            if (!DecoyRules.canLure(level, owner, this, mob)) continue;
            mob.setTarget(this);
            if (mob.getTarget() == this) {
                if (isAlive() && activeOwner(level) == owner) redirected.add(mob.getUUID());
                else mob.setTarget(null);
            }
        }
    }

    private boolean prefersThis(ServerPlayer owner, Mob mob) {
        var target = mob.getTarget();
        return target == null || target == owner
                || target instanceof MorphORayChicken other && other != this && goldOwner.equals(other.goldOwner)
                && (distanceToSqr(mob) < other.distanceToSqr(mob) || !other.isAlive());
    }

    private ServerPlayer activeOwner(ServerLevel level) {
        var owner = goldOwner == null ? null : level.getServer().getPlayerList().getPlayer(goldOwner);
        return owner != null && owner.level() == level && owner.isAlive() && !owner.isRemoved()
                && !owner.hasDisconnected() && !owner.isSpectator() ? owner : null;
    }

    @Override public void die(DamageSource source) {
        super.die(source);
        if (!isGold() || !dead || burst || isRemoved() || !(level() instanceof ServerLevel level)
                || MorphORayConversion.staged(level, this)) return;
        burst = true;
        var at = position();
        var origin = at.add(0, .35, 0);
        try {
            var owner = activeOwner(level);
            if (owner != null) {
                Rac1ActorBurst.hurt(level, this, owner, origin, 3, 7.5f,
                        () -> !isRemoved() && activeOwner(level) == owner && position().equals(at));
            }
            if (!isRemoved() && level() == level) MorphORayAction.sendBurst(level, this, goldOwner, origin);
        } finally {
            releaseTargets(level);
        }
    }

    private void releaseTargets(ServerLevel level) {
        var ids = new ArrayList<>(redirected);
        redirected.clear();
        for (var id : ids) {
            if (level.getEntity(id) instanceof Mob mob && mob.getTarget() == this) mob.setTarget(null);
        }
    }

    @Override public void remove(RemovalReason reason) {
        super.remove(reason);
        if (!redirected.isEmpty() && level() instanceof ServerLevel level) releaseTargets(level);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (goldOwner != null) {
            tag.putUUID("GoldOwner", goldOwner);
            tag.putBoolean("GoldBurst", burst);
        }
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        goldOwner = tag.hasUUID("GoldOwner") ? tag.getUUID("GoldOwner") : null;
        entityData.set(GOLD, goldOwner != null);
        burst = tag.getBoolean("GoldBurst");
    }

    @Override public boolean isFood(ItemStack stack) {
        return false;
    }

    @Override public boolean canMate(Animal other) {
        return false;
    }

    @Override public void aiStep() {
        // Native locomotion, fall and goals are retained; the original morph cannot lay eggs.
        eggTime = 6000;
        super.aiStep();
    }

    public static EntityType<MorphORayChicken> createType() {
        return EntityType.Builder.<MorphORayChicken>of(MorphORayChicken::new, MobCategory.CREATURE)
                .sized(.4f, .7f).eyeHeight(.644f).passengerAttachments(new Vec3(0, .7, -.1))
                .clientTrackingRange(10).build(ID.toString());
    }

    @SuppressWarnings("unchecked")
    public static EntityType<MorphORayChicken> registeredType() {
        return (EntityType<MorphORayChicken>) BuiltInRegistries.ENTITY_TYPE.getOptional(ID).orElse(null);
    }

    @SubscribeEvent public static void registerAttributes(EntityAttributeCreationEvent event) {
        var type = registeredType();
        if (type != null) event.put(type, Chicken.createAttributes().build());
    }
}
