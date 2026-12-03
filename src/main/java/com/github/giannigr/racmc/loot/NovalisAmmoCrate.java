package com.github.giannigr.racmc.loot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.collision.TriangleRays;
import com.github.giannigr.racmc.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.worldgen.Rac1AuthoredObjects;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Level 01 class 511 row 550. The entity is an expendable view of one saved reward identity. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisAmmoCrate extends Entity {
    public static final int ROW = 550;
    public static final Vec3 ORIGIN = NovalisLevel.sourceToWorld(169.1108856201172, 88.57377624511719,
            62.01508331298828);
    public static final float SIZE = .75F;
    static final UUID RECEIPT = UUID.nameUUIDFromBytes("racmc:novalis/1/moby/550".getBytes(StandardCharsets.UTF_8));
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID,
            "novalis_ammo_crate");
    private static final AABB BODY = new AABB(ORIGIN.add(-SIZE / 2, 0, -SIZE / 2),
            ORIGIN.add(SIZE / 2, SIZE, SIZE / 2));
    private static final BlockPos SITE = BlockPos.containing(ORIGIN);
    private static final long CHUNK = new ChunkPos(SITE).toLong();
    private static EntityType<NovalisAmmoCrate> type;
    private boolean breaking;

    private NovalisAmmoCrate(EntityType<NovalisAmmoCrate> type, Level level) {
        super(type, level);
        noPhysics = true; // anchored; other actors still see the native collision box
    }

    public static EntityType<NovalisAmmoCrate> registeredType() { return type; }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        private Registration() {}

        @SubscribeEvent
        public static void register(RegisterEvent event) {
            event.register(Registries.ENTITY_TYPE, ID, () -> {
                type = EntityType.Builder.<NovalisAmmoCrate>of(NovalisAmmoCrate::new, MobCategory.MISC)
                        .sized(SIZE, SIZE).clientTrackingRange(6).noSave().noSummon().build(ID.toString());
                return type;
            });
        }
    }

    @SubscribeEvent
    public static void enroll(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(NovalisLevel.LEVEL)) return;
        if (!level.isPositionEntityTicking(SITE) || !level.areEntitiesLoaded(CHUNK)) return;
        var existing = level.getEntity(RECEIPT);
        var clear = supportedClearSite(level) && !Rac1BoltLedger.get(level).rewarded(RECEIPT);
        if (existing instanceof NovalisAmmoCrate crate) {
            if (!clear || !crate.position().equals(ORIGIN)) crate.discard();
            return;
        }
        if (!clear || existing != null || occupied(level, null)) return;
        var crate = new NovalisAmmoCrate(type, level);
        crate.setUUID(RECEIPT);
        crate.setPos(ORIGIN);
        if (level.addFreshEntity(crate) && (!crate.position().equals(ORIGIN)
                || !supportedClearSite(level) || occupied(level, crate))) {
            crate.discard();
        }
    }

    private static boolean occupied(ServerLevel level, Entity admitted) {
        return level.players().stream().anyMatch(player -> !player.isSpectator()
                        && player.getBoundingBox().intersects(BODY))
                || !level.getEntitiesOfClass(Entity.class, BODY,
                        entity -> entity != admitted && !entity.isSpectator()).isEmpty();
    }

    private static boolean supportedClearSite(ServerLevel level) {
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        return mesh != null && Rac1AuthoredObjects.clearOriginal(level, BODY)
                // Allow the measured 0.0144 block pivot-to-floor separation without moving the placement.
                && TriangleMovement.supported(mesh, BODY, .04);
    }

    @Override public boolean canBeCollidedWith() { return !breaking && !isRemoved(); }
    @Override public boolean isPickable() { return !breaking && !isRemoved(); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!(level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !(amount > 0) || !source.is(DamageTypes.PLAYER_ATTACK)
                || !(source.getEntity() instanceof ServerPlayer player) || source.getDirectEntity() != player
                || player.level() != level || !player.isAlive() || player.isSpectator()
                || Rac1GoldBoltStage.blocks(player) || !player.canInteractWithEntity(this, 0)
                || !level.mayInteract(player, blockPosition())
                || player.blockActionRestricted(level, blockPosition(), player.gameMode.getGameModeForPlayer())
                || !isPickable() || level.getEntity(RECEIPT) != this || !position().equals(ORIGIN)
                || !supportedClearSite(level)) return false;
        var eyes = player.getEyePosition();
        var target = getBoundingBox().getCenter();
        if (!Rac1AuthoredObjects.loadedArea(level, new AABB(eyes, target))
                || !TriangleRays.misses(TriangleRays.clip(level, new ClipContext(eyes, target,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.of(player))))) return false;
        breaking = true;
        try {
            // The ledger seals the reward before either the item spawn or entity-removal callback.
            return Rac1CrateRewards.releaseAuthoredAmmo(level, ORIGIN, RECEIPT, player);
        } finally {
            discard();
        }
    }
}
