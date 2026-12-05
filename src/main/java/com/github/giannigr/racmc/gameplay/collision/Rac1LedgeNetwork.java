package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/** Optional input and accepted local pose. Clients cannot propose an anchor, position or motion. */
@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class Rac1LedgeNetwork {
    public static final int TIMEOUT = 4;
    public enum Phase { IDLE, HOLD, RELEASE }

    public enum Channel {
        BASE, SHIMMY;

        public static @Nullable Channel negotiate(boolean allowShimmy, Predicate<CustomPacketPayload.Type<?>> supported) {
            if (!supported.test(Input.TYPE) || !supported.test(Frame.TYPE)) return null;
            return allowShimmy && supported.test(ShimmyInput.TYPE) && supported.test(ShimmyFrame.TYPE) ? SHIMMY : BASE;
        }

        CustomPacketPayload encode(Frame frame) {
            return this == SHIMMY ? new ShimmyFrame(frame) : frame;
        }

        public CustomPacketPayload encode(Input base, long holdTick, boolean forward, boolean left, boolean right) {
            return this == SHIMMY && holdTick >= 0 ? new ShimmyInput(base, holdTick, forward, left, right) : base;
        }
    }

    public record Input(long epoch, long serial, boolean jump, boolean crouch, boolean back)
            implements CustomPacketPayload {
        public static final Type<Input> TYPE = new Type<>(id("ledge_input"));
        static final StreamCodec<FriendlyByteBuf, Input> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.epoch);
            buf.writeVarLong(value.serial);
            buf.writeBoolean(value.jump);
            buf.writeBoolean(value.crouch);
            buf.writeBoolean(value.back);
        }, buf -> new Input(buf.readVarLong(), buf.readVarLong(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean()));

        @Override public Type<Input> type() { return TYPE; }
    }

    /** Separate optional payload so existing ledge input and the Kerwan channel stay compatible. */
    public record ShimmyInput(Input base, long holdTick, boolean forward, boolean left, boolean right) implements CustomPacketPayload {
        public static final Type<ShimmyInput> TYPE = new Type<>(id("ledge_shimmy_input"));
        static final StreamCodec<FriendlyByteBuf, ShimmyInput> CODEC = StreamCodec.of((buf, value) -> {
            Input.CODEC.encode(buf, value.base());
            buf.writeVarLong(value.holdTick());
            buf.writeBoolean(value.forward());
            buf.writeBoolean(value.left());
            buf.writeBoolean(value.right());
        }, buf -> new ShimmyInput(Input.CODEC.decode(buf), buf.readVarLong(),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean()));

        @Override public Type<ShimmyInput> type() { return TYPE; }
    }

    public record Frame(int actorId, UUID actor, ResourceLocation dimension, NovalisCollisionIdentity geometry,
                        long epoch, long tick, long acknowledged, Phase phase, Vec3 feet, boolean onGround)
            implements CustomPacketPayload {
        public static final Type<Frame> TYPE = new Type<>(id("ledge_frame"));
        static final StreamCodec<FriendlyByteBuf, Frame> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.actorId);
            buf.writeUUID(value.actor);
            buf.writeResourceLocation(value.dimension);
            buf.writeVarInt(value.geometry.profile());
            buf.writeUtf(value.geometry.digest(), 64);
            buf.writeVarLong(value.epoch);
            buf.writeVarLong(value.tick);
            buf.writeVarLong(value.acknowledged);
            buf.writeEnum(value.phase);
            buf.writeDouble(value.feet.x);
            buf.writeDouble(value.feet.y);
            buf.writeDouble(value.feet.z);
            buf.writeBoolean(value.onGround);
        }, buf -> new Frame(buf.readVarInt(), buf.readUUID(), buf.readResourceLocation(),
                new NovalisCollisionIdentity(buf.readVarInt(), buf.readUtf(64)), buf.readVarLong(), buf.readVarLong(),
                buf.readVarLong(), buf.readEnum(Phase.class), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                buf.readBoolean()));

        public boolean valid() {
            return geometry.original() && epoch > 0 && tick >= 0 && acknowledged >= -1
                    && Double.isFinite(feet.lengthSqr()) && (phase != Phase.HOLD || !onGround)
                    && (phase == Phase.IDLE || acknowledged >= 0);
        }

        public boolean follows(Frame prior) {
            return epoch > prior.epoch || epoch == prior.epoch && tick > prior.tick
                    && acknowledged >= prior.acknowledged;
        }

        @Override public Type<Frame> type() { return TYPE; }
    }

    /** The server advertises lateral input for this admitted session without altering the ordinary frame. */
    public record ShimmyFrame(Frame base) implements CustomPacketPayload {
        public static final Type<ShimmyFrame> TYPE = new Type<>(id("ledge_shimmy_frame"));
        static final StreamCodec<FriendlyByteBuf, ShimmyFrame> CODEC = Frame.CODEC.map(ShimmyFrame::new, ShimmyFrame::base);

        @Override public Type<ShimmyFrame> type() { return TYPE; }
    }

    /** Owner only. One follow leg followed by the accepted source-step endpoints, in order. */
    public record MovingFrame(Frame base, Rac1MovingLedge.Stamp pose, Vec3 priorPivot, Vec3 start, List<Vec3> ends)
            implements CustomPacketPayload {
        public static final Type<MovingFrame> TYPE = new Type<>(id("ledge_moving_frame"));
        static final StreamCodec<FriendlyByteBuf, MovingFrame> CODEC = StreamCodec.of((buf, frame) -> {
            Frame.CODEC.encode(buf, frame.base);
            writeStamp(buf, frame.pose);
            writeVec(buf, frame.priorPivot);
            writeVec(buf, frame.start);
            buf.writeByte(frame.ends.size());
            frame.ends.forEach(end -> writeVec(buf, end));
        }, buf -> {
            var base = Frame.CODEC.decode(buf);
            var pose = readStamp(buf);
            var prior = readVec(buf);
            var start = readVec(buf);
            int count = buf.readUnsignedByte();
            if (count < 1 || count > 4) throw new IllegalArgumentException("Invalid moving ledge path length");
            var ends = new ArrayList<Vec3>(count);
            for (int i = 0; i < count; i++) ends.add(readVec(buf));
            return new MovingFrame(base, pose, prior, start, ends);
        });

        public MovingFrame {
            ends = List.copyOf(ends);
        }

        public boolean valid() {
            if (!base.valid() || base.phase() == Phase.IDLE || base.onGround() || !pose.valid()
                    || !Double.isFinite(priorPivot.lengthSqr()) || !Double.isFinite(start.lengthSqr())
                    || ends.isEmpty() || ends.size() > 4 || !base.feet().equals(ends.getLast())) return false;
            var hullDelta = pose.pivot().subtract(priorPivot);
            if (hullDelta.lengthSqr() > 2.25
                    || !TriangleMovement.reaches(ends.getFirst().subtract(start), hullDelta)) return false;
            var previous = start;
            for (var end : ends) {
                if (!Double.isFinite(end.lengthSqr()) || end.distanceToSqr(previous) > 2.25) return false;
                previous = end;
            }
            return true;
        }

        @Override public Type<MovingFrame> type() { return TYPE; }
    }

    /** Optional owner-only view of a HOLD. The lip is relative to the exact pivot for moving frames. */
    public record Grip(Frame base, Channel channel, @Nullable Rac1MovingLedge.Stamp pose,
                       long sourceStep, int sequence, int key, Vec3 lip, Vec3 outward)
            implements CustomPacketPayload {
        public static final Type<Grip> TYPE = new Type<>(id("ledge_owner_grip"));
        static final StreamCodec<FriendlyByteBuf, Grip> CODEC = StreamCodec.of((buf, value) -> {
            Frame.CODEC.encode(buf, value.base());
            buf.writeEnum(value.channel());
            buf.writeBoolean(value.pose() != null);
            if (value.pose() != null) writeStamp(buf, value.pose());
            buf.writeVarLong(value.sourceStep());
            buf.writeByte(value.sequence());
            buf.writeByte(value.key());
            writeVec(buf, value.lip());
            writeVec(buf, value.outward());
        }, buf -> new Grip(Frame.CODEC.decode(buf), buf.readEnum(Channel.class),
                buf.readBoolean() ? readStamp(buf) : null, buf.readVarLong(), buf.readUnsignedByte(),
                buf.readUnsignedByte(), readVec(buf), readVec(buf)));

        public Vec3 worldLip() {
            return pose == null ? lip : lip.add(pose.pivot());
        }

        public boolean valid() {
            if (!base.valid() || base.phase() != Phase.HOLD || sourceStep < 0 || sourceStep / 3 != base.tick()
                    || pose != null && (channel != Channel.SHIMMY || !pose.valid())
                    || !Double.isFinite(lip.lengthSqr()) || !(worldLip().distanceToSqr(base.feet()) <= 6.25)
                    || outward.y != 0 || !(Math.abs(outward.lengthSqr() - 1) < 1e-4)) return false;
            return switch (sequence) {
                case 0x20 -> key >= 0 && key <= 13;
                case 0x21 -> key == 0;
                case 0x24, 0x25 -> channel == Channel.SHIMMY && key >= 2 && key <= 14;
                default -> false;
            };
        }

        @Override public Type<Grip> type() { return TYPE; }
    }

    private static Rac1MovingLedge.Stamp readStamp(FriendlyByteBuf buf) {
        var key = new Rac1MovingLedge.Key(buf.readResourceLocation(), buf.readVarInt(), buf.readUUID());
        return new Rac1MovingLedge.Stamp(key, buf.readVarLong(), readVec(buf));
    }

    private static void writeStamp(FriendlyByteBuf buf, Rac1MovingLedge.Stamp stamp) {
        buf.writeResourceLocation(stamp.key().provider());
        buf.writeVarInt(stamp.key().placement());
        buf.writeUUID(stamp.key().incarnation());
        buf.writeVarLong(stamp.revision());
        writeVec(buf, stamp.pivot());
    }

    private static Vec3 readVec(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private static void writeVec(FriendlyByteBuf buf, Vec3 vec) {
        buf.writeDouble(vec.x);
        buf.writeDouble(vec.y);
        buf.writeDouble(vec.z);
    }

    static final class Controls {
        private final long epoch;
        private final Set<Long> heldFrames = new HashSet<>();
        private long afterHangSerial = Long.MAX_VALUE;
        private long received = -1;
        private long holdTick = -1;
        private long lastAppliedHold = -1;
        private Input latest;
        private boolean forward;
        private boolean left;
        private boolean right;

        Controls(long epoch) {
            this.epoch = epoch;
        }

        long acknowledged() {
            return latest == null ? -1 : latest.serial();
        }

        void offer(Input input, long tick) {
            offer(input, -1, false, false, false, tick);
        }

        void offer(ShimmyInput input, long tick) {
            long frame = input.holdTick();
            if (heldFrames.contains(frame) && frame <= tick && tick - frame <= TIMEOUT) {
                offer(input.base(), frame, input.forward(), input.left(), input.right(), tick);
            } else {
                offer(input.base(), tick);
            }
        }

        void recordHeldFrame(long tick) {
            if (heldFrames.isEmpty()) afterHangSerial = acknowledged();
            heldFrames.removeIf(held -> tick - held > TIMEOUT);
            heldFrames.add(tick);
        }

        void cutShimmy() {
            afterHangSerial = Long.MAX_VALUE;
            heldFrames.clear();
            lastAppliedHold = -1;
        }

        private void offer(Input input, long heldFrame, boolean forwardDown, boolean leftDown, boolean rightDown, long tick) {
            long distance = input.serial() - acknowledged();
            if (input.epoch() != epoch || input.serial() < 0 || distance <= 0 || distance > 32 || tick < received) return;
            latest = input;
            received = tick;
            holdTick = heldFrame;
            if (heldFrame >= 0) lastAppliedHold = Math.max(lastAppliedHold, heldFrame);
            forward = forwardDown;
            left = leftDown;
            right = rightDown;
        }

        Rac1LedgeHang.Controls at(long tick) {
            return at(tick, false);
        }

        Rac1LedgeHang.Controls at(long tick, boolean allowShimmy) {
            boolean postHang = allowShimmy && acknowledged() > afterHangSerial && heldFrames.contains(holdTick)
                    && tick >= holdTick && tick - holdTick <= TIMEOUT;
            return latest != null && tick >= received && tick - received <= TIMEOUT
                    ? new Rac1LedgeHang.Controls(latest.jump(), latest.crouch(), latest.back(),
                            postHang && forward, postHang && left, postHang && right) : null;
        }

        boolean appliedHold(long tick) {
            return lastAppliedHold >= 0 && lastAppliedHold <= tick && tick - lastAppliedHold <= TIMEOUT;
        }
    }

    @FunctionalInterface
    public interface ClientReceiver {
        void receive(Connection source, Frame frame, Channel channel);
    }

    private static ClientReceiver receiver = (source, frame, channel) -> {};
    private static java.util.function.BiConsumer<Connection, MovingFrame> movingReceiver = (source, frame) -> {};
    private static java.util.function.BiConsumer<Connection, Grip> gripReceiver = (source, grip) -> {};

    private Rac1LedgeNetwork() {}

    public static void receiveOnClient(ClientReceiver listener) {
        receiver = listener;
    }

    public static void receiveMovingOnClient(java.util.function.BiConsumer<Connection, MovingFrame> listener) {
        movingReceiver = listener;
    }

    public static void receiveGripOnClient(java.util.function.BiConsumer<Connection, Grip> listener) {
        gripReceiver = listener;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var channel = event.registrar("ledge-1").optional();
        channel.playToServer(Input.TYPE, Input.CODEC, (input, context) -> {
            if (context.player() instanceof ServerPlayer player) Rac1LedgeTraversal.accept(player, input);
        });
        channel.playToClient(Frame.TYPE, Frame.CODEC,
                (frame, context) -> receiver.receive(context.connection(), frame, Channel.BASE));
        var shimmy = event.registrar("ledge-shimmy-1").optional();
        shimmy.playToServer(ShimmyInput.TYPE, ShimmyInput.CODEC, (input, context) -> {
            if (context.player() instanceof ServerPlayer player) Rac1LedgeTraversal.accept(player, input);
        });
        shimmy.playToClient(ShimmyFrame.TYPE, ShimmyFrame.CODEC,
                (frame, context) -> receiver.receive(context.connection(), frame.base(), Channel.SHIMMY));
        event.registrar("ledge-moving-1").optional().playToClient(MovingFrame.TYPE, MovingFrame.CODEC,
                (frame, context) -> movingReceiver.accept(context.connection(), frame));
        event.registrar("ledge-grip-1").optional().playToClient(Grip.TYPE, Grip.CODEC,
                (grip, context) -> gripReceiver.accept(context.connection(), grip));
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }
}
