package com.github.giannigr.racmc.gold;

import static com.github.giannigr.racmc.novalis.NovalisGoldBoltSites.SITES;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.TriangleRays;
import com.github.giannigr.racmc.novalis.NovalisGoldBoltSites.Site;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.worldgen.Rac1AuthoredObjects;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.ObjIntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server admission for the three non-colliding original pickups. No chunk or block mutations. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisGoldBolts {
    private static final double TRACK_DISTANCE_SQUARED = 48 * 48;
    private static final Map<ServerPlayer, Integer> SENT = new WeakHashMap<>();
    private static ObjIntConsumer<Player> client = (player, mask) -> {};

    private NovalisGoldBolts() {}

    public static void setClientSink(ObjIntConsumer<Player> sink) {
        client = sink;
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var level = player.serverLevel();
        if (!isOriginal(level) || !Rac1GoldBoltStage.present(player, level)
                || !player.connection.hasChannel(Visible.TYPE)) {
            SENT.remove(player);
            return;
        }
        int mask = update(player);
        var prior = SENT.get(player);
        if (prior == null || prior != mask) {
            PacketDistributor.sendToPlayer(player, new Visible(mask));
            SENT.put(player, mask);
        }
    }

    private static boolean isOriginal(ServerLevel level) {
        // The real server startup registers verified exterior collision on this level only.
        return level.dimension().equals(NovalisLevel.LEVEL) && LevelTriangleMeshes.get(level).isPresent();
    }

    /** Returns the admitted, uncollected bitset for this recipient after checking local pickup. */
    static int update(ServerPlayer player) {
        var level = player.serverLevel();
        if (!isOriginal(level) || !Rac1GoldBoltStage.present(player, level)) return 0;
        var progress = Rac1GoldBoltProgress.get(level);
        int visible = 0;
        for (int i = 0; i < SITES.size(); i++) {
            var site = SITES.get(i);
            if (player.distanceToSqr(site.pickupPoint()) > TRACK_DISTANCE_SQUARED
                    || progress.owns(player.getUUID(), site.receipt())
                    || !Rac1AuthoredObjects.clearOriginal(level, site.clearance())) continue;
            if (!collect(player, level, site, progress)) visible |= 1 << i;
        }
        return visible;
    }

    private static boolean collect(ServerPlayer player, ServerLevel level, Site site, Rac1GoldBoltProgress progress) {
        var point = site.pickupPoint();
        var eyes = player.getEyePosition();
        if (!Rac1GoldBoltPlacement.eligible(player.isAlive(), player.isSpectator(), false, point, player.position())
                || player.isChangingDimension() || Rac1GoldBoltStage.defersPickup(player)
                || !level.mayInteract(player, BlockPos.containing(point))
                || !Rac1AuthoredObjects.loadedArea(level, new AABB(eyes, point))
                || !TriangleRays.misses(TriangleRays.clip(level, new ClipContext(eyes, point,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.of(player))))) return false;
        try (var collector = progress.reserveCollector(player.getUUID());
             var reservation = progress.reserve(site.receipt())) {
            if (collector == null || reservation == null || !reservation.commitPersonal(player.getUUID())) return false;
            // The existing block cinematic quantizes the anchor and requires native block support.
            Rac1GoldBoltNetwork.pickup(player, progress.count(player.getUUID()), level.dimension().location(), null);
            return true;
        }
    }

    private record Visible(int mask) implements CustomPacketPayload {
        private static final Type<Visible> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_gold_bolt_sites"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Visible> CODEC =
                StreamCodec.ofMember((packet, buf) -> buf.writeByte(packet.mask), buf -> new Visible(buf.readUnsignedByte()));

        private Visible {
            if (mask < 0 || mask >= 1 << SITES.size()) throw new IllegalArgumentException("Invalid pickup visibility");
        }

        @Override public Type<Visible> type() { return TYPE; }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Network {
        private Network() {}

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("novalis-gold-bolt-sites-1").optional()
                    .playToClient(Visible.TYPE, Visible.CODEC, (packet, context) -> {
                        if (context.connection().isConnected()) client.accept(context.player(), packet.mask());
                    });
        }
    }
}
