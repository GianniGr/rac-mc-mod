package com.github.giannigr.racmc.gameplay.gold.weapon;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponNetwork.Hands;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponNetwork.Self;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

class Rac1GoldWeaponNetworkTest {
    private static final ResourceLocation WORLD = ResourceLocation.withDefaultNamespace("overworld");

    @Test
    void roundTripsPaidMaskAndHandDisplayOnSeparatePayloads() {
        int mask = 0;
        UUID actor = UUID.randomUUID();
        for (var weapon : Rac1GoldWeapon.values()) {
            mask |= 1 << weapon.index();
            var hands = new Hands(WORLD, 13, actor, weapon, null);
            assertEquals(hands, roundTrip(Hands.CODEC, hands));
            var offhand = new Hands(WORLD, 13, actor, null, weapon);
            assertEquals(offhand, roundTrip(Hands.CODEC, offhand));
        }
        var all = new Self(mask);
        assertEquals(all, roundTrip(Self.CODEC, all));
        var cleared = new Hands(WORLD, 13, actor, null, null);
        assertEquals(cleared, roundTrip(Hands.CODEC, cleared));
    }

    @Test
    void rejectsUnknownPaidBitsAndInvalidDisplayedFamily() {
        assertThrows(IllegalArgumentException.class, () -> new Self(-1));
        assertThrows(IllegalArgumentException.class, () -> new Self(1 << 20));
        assertThrows(IllegalArgumentException.class, () -> new Hands(WORLD, -1, UUID.randomUUID(), null, null));
        var buf = buffer();
        try {
            buf.writeResourceLocation(WORLD);
            buf.writeVarInt(13);
            buf.writeUUID(UUID.randomUUID());
            buf.writeByte(255);
            buf.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> Hands.CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
    }

    private static <T> T roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T packet) {
        var buf = buffer();
        try {
            codec.encode(buf, packet);
            var decoded = codec.decode(buf);
            assertEquals(0, buf.readableBytes());
            return decoded;
        } finally {
            buf.release();
        }
    }
}
