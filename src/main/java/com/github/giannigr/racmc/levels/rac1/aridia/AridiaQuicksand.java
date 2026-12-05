package com.github.giannigr.racmc.levels.rac1.aridia;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Non-solid type-3 contact: lose momentum, attempt one jump, or sink. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class AridiaQuicksand {
    static final int ESCAPE_TICKS = 15;
    static final int SINK_TICKS = 31;
    private static final double MAX_SINK = 2.0;
    private static final Map<ServerPlayer, Exposure> EXPOSURES = new WeakHashMap<>();
    private static final Map<ServerPlayer, Vec3> LAST_FEET = new WeakHashMap<>();

    record Exposure(long entered, long jumpedAt) {
        boolean canJump(long tick) { return jumpedAt < 0 && tick - entered < ESCAPE_TICKS; }
        boolean sunk(long tick, double depth) { return tick - entered >= SINK_TICKS || depth > MAX_SINK; }
    }

    public record Jump() implements CustomPacketPayload {
        private static final Type<Jump> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "aridia_quicksand_jump"));
        private static final Jump INSTANCE = new Jump();
        @Override public Type<Jump> type() { return TYPE; }
    }

    private AridiaQuicksand() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("aridia-quicksand-1").playToServer(Jump.TYPE, StreamCodec.unit(Jump.INSTANCE), (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) jump(player);
        });
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var mud = activeMud(player);
        if (mud == null) {
            EXPOSURES.remove(player);
            LAST_FEET.remove(player);
            return;
        }
        Vec3 feet = player.position();
        Vec3 previous = LAST_FEET.put(player, feet);
        if (player.getY() < AridiaLevel.DEATH_Y) {
            fail(player);
            return;
        }
        var solid = LevelTriangleMeshes.get(player.level()).orElseThrow();
        if (player.onGround() || TriangleMovement.supported(solid, player.getBoundingBox(), .10)) {
            EXPOSURES.remove(player);
            return;
        }
        long tick = player.level().getGameTime();
        var exposure = EXPOSURES.get(player);
        if (exposure == null) {
            if (previous == null || previous.distanceToSqr(feet) > 36
                    || mud.clip(previous.add(0, .06, 0), feet.add(0, -.06, 0))
                            .filter(hit -> hit.normal().y > .5).isEmpty()) return;
            exposure = new Exposure(tick, -1);
            EXPOSURES.put(player, exposure);
        }
        var hit = belowQuicksand(player, mud);
        if (hit == null) return;
        if (exposure.sunk(tick, hit.point().y - player.getY())) {
            fail(player);
            return;
        }
        var movement = player.getDeltaMovement();
        if (exposure.jumpedAt() >= 0 && (tick - exposure.jumpedAt() < 5
                || previous != null && previous.y < feet.y)) return;
        player.setDeltaMovement(movement.x * .4, -.045, movement.z * .4);
        player.resetFallDistance();
        player.hurtMarked = true;
    }

    private static void jump(ServerPlayer player) {
        var mud = activeMud(player);
        var exposure = EXPOSURES.get(player);
        long tick = player.level().getGameTime();
        if (mud == null || exposure == null || !exposure.canJump(tick) || belowQuicksand(player, mud) == null) return;
        EXPOSURES.put(player, new Exposure(exposure.entered(), tick));
        var movement = player.getDeltaMovement();
        player.setDeltaMovement(movement.x, .48, movement.z);
        player.hurtMarked = true;
    }

    private static TriangleMesh activeMud(ServerPlayer player) {
        var level = player.serverLevel();
        if (!AridiaLevel.KEY.equals(level.dimension()) || !player.isAlive() || player.isSpectator()
                || player.getAbilities().flying || player.isPassenger()
                || LevelTriangleMeshes.get(level).isEmpty()) return null;
        return level.getChunkSource().getGenerator() instanceof AridiaTerrainGenerator generator
                ? generator.quicksand() : null;
    }

    private static TriangleMesh.RayHit belowQuicksand(ServerPlayer player, TriangleMesh mud) {
        var feet = player.position();
        return mud.clip(feet.add(0, 4, 0), feet.add(0, -.06, 0)).orElse(null);
    }

    private static void fail(ServerPlayer player) {
        EXPOSURES.remove(player);
        LAST_FEET.remove(player);
        player.hurt(player.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
    }
}
