package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Clientbound accepted facts only; the projectile's movement stays on vanilla entity tracking. */
public record DevastatorPresentationSignal(Kind kind, ResourceLocation dimension, UUID owner, UUID equip,
        long equipTick, long serverTick, @Nullable UUID missile, Vec3 point,
        @Nullable Vec3 direction, @Nullable Vec3 normal, boolean gold, int blastIndex, boolean continuing)
        implements CustomPacketPayload {
    public static final Type<DevastatorPresentationSignal> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "devastator_presentation"));

    public enum Kind {
        EQUIP_START(0, false), EQUIP_FIRST(1, true), EQUIP_SECOND(2, true), DRY(3, true),
        LAUNCH(4, false), BLAST(5, false), UNEQUIP(6, false);

        private final int id;
        private final boolean ownerOnly;
        Kind(int id, boolean ownerOnly) { this.id = id; this.ownerOnly = ownerOnly; }
        public boolean ownerOnly() { return ownerOnly; }
        boolean hasMissile() { return this == LAUNCH || this == BLAST; }

        private static Kind read(int id) {
            for (Kind kind : values()) if (kind.id == id) return kind;
            throw new IllegalArgumentException("Invalid Devastator presentation kind");
        }
    }

    public DevastatorPresentationSignal(Kind kind, ResourceLocation dimension, UUID owner, UUID equip,
            long equipTick, long serverTick, @Nullable UUID missile, Vec3 point,
            @Nullable Vec3 direction, @Nullable Vec3 normal) {
        this(kind, dimension, owner, equip, equipTick, serverTick, missile, point, direction, normal,
                false, kind == Kind.BLAST ? 1 : 0, false);
    }

    public DevastatorPresentationSignal {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(owner);
        Objects.requireNonNull(equip);
        if (dimension == null || dimension.toString().length() > 128 || equipTick < 0 || serverTick < equipTick
                || !validPoint(point) || kind.hasMissile() != (missile != null)
                || (kind.hasMissile() ? !unit(direction) : direction != null)
                || normal != null && (kind != Kind.BLAST || !unit(normal))
                || gold && !kind.hasMissile()
                || (kind == Kind.BLAST ? blastIndex < 1 || blastIndex > (gold ? 3 : 1) : blastIndex != 0)
                || continuing && (!gold || kind != Kind.BLAST || blastIndex >= 3))
            throw new IllegalArgumentException("Invalid Devastator presentation");
        long age = serverTick - equipTick;
        if ((kind == Kind.EQUIP_START && age != 0) || (kind == Kind.EQUIP_FIRST && age != 1)
                || (kind == Kind.EQUIP_SECOND && age != 6)
                || ((kind == Kind.DRY || kind.hasMissile()) && age < 8))
            throw new IllegalArgumentException("Invalid Devastator action timing");
    }

    private static boolean unit(Vec3 direction) {
        return direction != null && Math.abs(direction.lengthSqr() - 1) <= .0001;
    }

    private static boolean validPoint(Vec3 pos) {
        return pos != null && Math.abs(pos.x) <= 30_000_128 && Math.abs(pos.z) <= 30_000_128
                && Math.abs(pos.y) <= 30_000_128;
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, DevastatorPresentationSignal> CODEC =
            new StreamCodec<>() {
                @Override public DevastatorPresentationSignal decode(RegistryFriendlyByteBuf buffer) {
                    var kind = Kind.read(buffer.readUnsignedByte());
                    var dim = ResourceLocation.parse(buffer.readUtf(128));
                    var owner = buffer.readUUID();
                    var equip = buffer.readUUID();
                    long equipTick = buffer.readVarLong(), serverTick = buffer.readVarLong();
                    var point = readVec(buffer);
                    var missile = kind.hasMissile() ? buffer.readUUID() : null;
                    var direction = kind.hasMissile() ? readVec(buffer) : null;
                    var normal = kind == Kind.BLAST && buffer.readBoolean() ? readVec(buffer) : null;
                    boolean gold = kind.hasMissile() && buffer.readBoolean();
                    int blastIndex = kind == Kind.BLAST ? buffer.readUnsignedByte() : 0;
                    boolean continuing = kind == Kind.BLAST && buffer.readBoolean();
                    if (buffer.isReadable()) throw new IllegalArgumentException("Trailing Devastator presentation data");
                    return new DevastatorPresentationSignal(kind, dim, owner, equip, equipTick, serverTick,
                            missile, point, direction, normal, gold, blastIndex, continuing);
                }

                @Override public void encode(RegistryFriendlyByteBuf buffer, DevastatorPresentationSignal signal) {
                    buffer.writeByte(signal.kind.id);
                    buffer.writeUtf(signal.dimension.toString(), 128);
                    buffer.writeUUID(signal.owner);
                    buffer.writeUUID(signal.equip);
                    buffer.writeVarLong(signal.equipTick);
                    buffer.writeVarLong(signal.serverTick);
                    writeVec(buffer, signal.point);
                    if (signal.kind.hasMissile()) {
                        buffer.writeUUID(signal.missile);
                        writeVec(buffer, signal.direction);
                    }
                    if (signal.kind == Kind.BLAST) {
                        buffer.writeBoolean(signal.normal != null);
                        if (signal.normal != null) writeVec(buffer, signal.normal);
                    }
                    if (signal.kind.hasMissile()) buffer.writeBoolean(signal.gold);
                    if (signal.kind == Kind.BLAST) {
                        buffer.writeByte(signal.blastIndex);
                        buffer.writeBoolean(signal.continuing);
                    }
                }
            };

    private static Vec3 readVec(RegistryFriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }

    private static void writeVec(RegistryFriendlyByteBuf buffer, Vec3 vector) {
        buffer.writeDouble(vector.x);
        buffer.writeDouble(vector.y);
        buffer.writeDouble(vector.z);
    }

    @Override public Type<DevastatorPresentationSignal> type() { return TYPE; }
}
