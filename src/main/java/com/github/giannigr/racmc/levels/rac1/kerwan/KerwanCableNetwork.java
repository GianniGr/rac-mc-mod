package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Optional server-to-owner snapshots of already accepted motion. No client motion is supplied here. */
@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class KerwanCableNetwork {
    public interface Receiver {
        void racmc$cableUpdate(Update update);
    }

    public record Update(int actorId, UUID actor, long epoch, int entryTeleport, long step,
                         Vec3 feet, Vec3 velocity, boolean grounded, int phase) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                RacMcConstants.MOD_ID, "kerwan_cable_owner"));
        private static final StreamCodec<FriendlyByteBuf, Update> CODEC = StreamCodec.of((buf, frame) -> {
            buf.writeVarInt(frame.actorId());
            buf.writeUUID(frame.actor());
            buf.writeVarLong(frame.epoch());
            buf.writeVarInt(frame.entryTeleport());
            buf.writeVarLong(frame.step());
            buf.writeVec3(frame.feet());
            buf.writeVec3(frame.velocity());
            buf.writeBoolean(frame.grounded());
            buf.writeByte(frame.phase());
        }, buf -> new Update(buf.readVarInt(), buf.readUUID(), buf.readVarLong(), buf.readVarInt(),
                buf.readVarLong(), buf.readVec3(), buf.readVec3(), buf.readBoolean(), buf.readUnsignedByte()));

        @Override public Type<Update> type() { return TYPE; }
    }

    private KerwanCableNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        // MAIN: NeoForge queues on the very same client event loop as vanilla position packets.
        event.registrar("1").optional().playToClient(Update.TYPE, Update.CODEC, (update, context) -> {
            if (context.listener() instanceof Receiver receiver) receiver.racmc$cableUpdate(update);
        });
    }
}
