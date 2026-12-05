package com.github.giannigr.racmc.gameplay.weapons.morph;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;

/** Replacement transaction on the server thread. Admission never damages or removes the source. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
final class MorphORayConversion {
    // The originals require ordinary creature records. Explicit types avoid guessing modded or
    // script-owned creatures from a broad category such as Monster (which includes bosses).
    private static final Set<EntityType<?>> CREATURES = Set.of(EntityType.ZOMBIE, EntityType.HUSK,
            EntityType.CREEPER, EntityType.SPIDER, EntityType.CAVE_SPIDER, EntityType.SILVERFISH, EntityType.ENDERMITE);
    private static final Set<EntityType<?>> QUICK = Set.of(EntityType.SILVERFISH, EntityType.ENDERMITE);
    private static final int NEARBY_LIMIT = 20;
    private static final Map<MinecraftServer, Attempt> ACTIVE = new IdentityHashMap<>();

    private static final class Attempt {
        Chicken replacement;
        ServerLevel level;
        boolean joining;
        boolean firstJoin;
        boolean accepted;
    }

    private MorphORayConversion() {}

    static boolean eligible(ServerPlayer owner, Mob mob) {
        if (mob.level() != owner.level() || !CREATURES.contains(mob.getType()) || !mob.isAlive()
                || !mob.isPickable() || mob.isInvulnerableTo(owner.damageSources().playerAttack(owner))
                || mob.isInvisibleTo(owner) || mob.getTeam() != null || mob.hasCustomName()
                || mob.isPersistenceRequired() || mob.isLeashed() || mob.isPassenger() || mob.isVehicle()
                || !mob.getPersistentData().isEmpty()) return false;
        for (var slot : EquipmentSlot.values()) {
            if (!mob.getItemBySlot(slot).isEmpty()) return false;
        }
        return true;
    }

    static int contactTicks(Mob target, boolean gold) {
        double drain = .75 * (gold ? 1.33 : 1);
        return QUICK.contains(target.getType()) ? 1 : Math.clamp((int) Math.ceil(target.getHealth() / drain), 1, 60);
    }

    static boolean staged(ServerLevel level, Entity entity) {
        var attempt = ACTIVE.get(level.getServer());
        return attempt != null && entity == attempt.replacement && !attempt.accepted;
    }

    static boolean replace(ServerPlayer owner, Mob source, boolean gold, BooleanSupplier stillInContact) {
        ServerLevel level = owner.serverLevel();
        MinecraftServer server = level.getServer();
        if (!server.isSameThread() || ACTIVE.containsKey(server)) return false;
        Vec3 position = source.position();
        var attempt = new Attempt();
        attempt.level = level;
        ACTIVE.put(server, attempt);
        try {
            if (!sourceCurrent(owner, level, source, position, stillInContact)) return false;
            if (level.getEntitiesOfClass(MorphORayChicken.class, source.getBoundingBox().inflate(16),
                    Chicken::isAlive).size() >= NEARBY_LIMIT) return false;
            var type = MorphORayChicken.registeredType();
            if (type == null) return false;
            var pre = new LivingConversionEvent.Pre(source, type, ticks -> {});
            if (NeoForge.EVENT_BUS.post(pre).isCanceled()
                    || !sourceCurrent(owner, level, source, position, stillInContact)) return false;
            var chicken = type.create(level);
            if (chicken == null) return false;
            attempt.replacement = chicken;
            if (gold) chicken.prepareGold(owner.getUUID());
            Vec3 away = position.subtract(owner.position());
            float yaw = (float) Math.toDegrees(Math.atan2(-away.x, away.z));
            chicken.moveTo(position.x, position.y, position.z, yaw, 0);
            chicken.setPersistenceRequired();
            if (!replacementCurrent(level, chicken, position)) return false;

            // addFreshEntity reports the native join veto. Callbacks may also change the
            // player, source or replacement without vetoing, so recheck before discarding.
            attempt.joining = true;
            boolean added = level.addFreshEntity(chicken);
            attempt.joining = false;
            if (!added || level.getEntity(chicken.getUUID()) != chicken
                    || !replacementCurrent(level, chicken, position)
                    || !sourceCurrent(owner, level, source, position, stillInContact)) return false;
            source.discard();
            attempt.accepted = true;
            EventHooks.onLivingConvert(source, chicken);
            return true;
        } finally {
            if (!attempt.accepted && attempt.replacement != null) attempt.replacement.discard();
            ACTIVE.remove(server);
        }
    }

    private static boolean sourceCurrent(ServerPlayer owner, ServerLevel level, Mob source, Vec3 position,
                                         BooleanSupplier stillInContact) {
        return owner.level() == level && level.getEntity(source.getUUID()) == source && eligible(owner, source)
                && source.position().equals(position) && stillInContact.getAsBoolean();
    }

    private static boolean replacementCurrent(ServerLevel level, Chicken chicken, Vec3 position) {
        return chicken.level() == level && chicken.isAlive() && chicken.position().equals(position)
                && !chicken.isPassenger() && !chicken.isVehicle() && !chicken.isLeashed()
                && level.getWorldBorder().isWithinBounds(chicken.getBoundingBox())
                && !level.getBlockCollisions(chicken, chicken.getBoundingBox()).iterator().hasNext()
                && !level.containsAnyLiquid(chicken.getBoundingBox());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var attempt = ACTIVE.get(level.getServer());
        if (attempt == null || event.getEntity() != attempt.replacement) return;
        if (level != attempt.level || !attempt.joining || attempt.firstJoin) event.setCanceled(true);
        else attempt.firstJoin = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void travel(EntityTravelToDimensionEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        var attempt = ACTIVE.get(level.getServer());
        if (attempt != null && event.getEntity() == attempt.replacement) event.setCanceled(true);
    }
}
