package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.function.Consumer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Optional S2C bridge for server-local accepted actions. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class DevastatorPresentationNetwork {
    private static Consumer<DevastatorPresentationSignal> receiver = ignored -> {};
    private DevastatorPresentationNetwork() {}

    public static void setClientReceiver(Consumer<DevastatorPresentationSignal> receive) {
        receiver = receive;
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
    @SuppressWarnings("removal")
    public static final class Registration {
        private Registration() {}

        @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("2").optional().playToClient(DevastatorPresentationSignal.TYPE,
                    DevastatorPresentationSignal.CODEC, (packet, context) ->
                            context.enqueueWork(() -> receiver.accept(packet)));
        }
    }

    @SubscribeEvent public static void accepted(DevastatorActionEvent event) {
        var kind = switch (event.kind()) {
            case EQUIP_START -> DevastatorPresentationSignal.Kind.EQUIP_START;
            case EQUIP_FIRST -> DevastatorPresentationSignal.Kind.EQUIP_FIRST;
            case EQUIP_SECOND -> DevastatorPresentationSignal.Kind.EQUIP_SECOND;
            case DRY -> DevastatorPresentationSignal.Kind.DRY;
            case LAUNCH -> DevastatorPresentationSignal.Kind.LAUNCH;
            case BLAST -> DevastatorPresentationSignal.Kind.BLAST;
            case UNEQUIP -> DevastatorPresentationSignal.Kind.UNEQUIP;
        };
        var level = event.level();
        var packet = new DevastatorPresentationSignal(kind, level.dimension().location(), event.ownerId(),
                event.equipId(), event.equipTick(), event.serverTick(), event.missileId(),
                event.position(), event.direction(), event.normal(), event.gold(), event.blastIndex(), event.continuing());
        for (var player : level.players()) {
            if (kind.ownerOnly() ? !player.getUUID().equals(packet.owner())
                    : player.distanceToSqr(packet.point()) > 64 * 64) continue;
            if (player.connection.hasChannel(DevastatorPresentationSignal.TYPE))
                PacketDistributor.sendToPlayer(player, packet);
        }
    }
}
