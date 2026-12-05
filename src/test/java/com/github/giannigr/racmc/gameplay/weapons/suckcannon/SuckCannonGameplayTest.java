package com.github.giannigr.racmc.gameplay.weapons.suckcannon;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonMagazine.Creature.*;
import static org.junit.jupiter.api.Assertions.*;

class SuckCannonGameplayTest {
    @Test void boundedSnapshotsAreImmutableAndSpendOldest() {
        var source = new ArrayList<>(List.of(CHICKEN, SMALL_SLIME));
        var bin = new SuckCannonMagazine(source);
        source.clear();
        assertEquals(List.of(CHICKEN, SMALL_SLIME), bin.creatures());
        var loaded = bin.capture(BAT, false).capture(RABBIT, false).capture(SILVERFISH, false);
        assertFalse(loaded.canCapture(false));
        assertTrue(loaded.canCapture(true));
        assertThrows(IllegalStateException.class, () -> loaded.capture(ENDERMITE, false));
        var overNormalCapacity = loaded.capture(ENDERMITE, true).capture(RABBIT, true);
        assertFalse(overNormalCapacity.canCapture(false));
        assertThrows(IllegalStateException.class, () -> overNormalCapacity.capture(ENDERMITE, false));
        assertEquals(List.of(SMALL_SLIME, BAT, RABBIT, SILVERFISH, ENDERMITE, RABBIT),
                overNormalCapacity.spendFirst().creatures());
        assertEquals(List.of(SMALL_SLIME, BAT, RABBIT, SILVERFISH), loaded.spendFirst().creatures());
        assertEquals(2, bin.size());
    }

    @Test void persistentAndWireCodecsRejectOverCapacityAndUnknownTypes() {
        var legacy = new SuckCannonMagazine(List.of(CHICKEN, ENDERMITE, CHICKEN, SMALL_SLIME, SILVERFISH));
        var gold = legacy.capture(BAT, true).capture(CHICKEN, true).capture(RABBIT, true)
                .capture(SMALL_SLIME, true).capture(BAT, true);
        assertFalse(gold.canCapture(true));
        assertThrows(IllegalStateException.class, () -> gold.capture(CHICKEN, true));
        for (var magazine : List.of(legacy, gold)) {
            var json = SuckCannonMagazine.CODEC.encodeStart(JsonOps.INSTANCE, magazine).getOrThrow();
            assertEquals(magazine, SuckCannonMagazine.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        }
        String overflow = "[" + String.join(",", Collections.nCopies(11, "\"bat\"")) + "]";
        for (String invalid : List.of("[\"player\"]", overflow,
                "[{\"type\":\"chicken\",\"UUID\":\"invented\"}]")) {
            assertTrue(SuckCannonMagazine.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(invalid)).error().isPresent());
        }
        var bytebuf = Unpooled.buffer();
        try {
            for (var magazine : List.of(legacy, gold)) {
                bytebuf.clear();
                SuckCannonMagazine.STREAM_CODEC.encode(bytebuf, magazine);
                assertEquals(1 + magazine.size(), bytebuf.readableBytes());
                assertEquals(magazine, SuckCannonMagazine.STREAM_CODEC.decode(bytebuf));
            }
            bytebuf.clear().writeByte(11);
            assertThrows(DecoderException.class, () -> SuckCannonMagazine.STREAM_CODEC.decode(bytebuf));
            bytebuf.clear().writeByte(1).writeByte(255);
            assertThrows(DecoderException.class, () -> SuckCannonMagazine.STREAM_CODEC.decode(bytebuf));
        } finally {
            bytebuf.release();
        }
    }

    @Test void presentationHasNoUnboundedCoordinatesOrCreatureData() {
        var dim = ResourceLocation.withDefaultNamespace("overworld");
        var player = UUID.fromString("65aaebfc-17e5-4afe-b62c-d4724878d231");
        var start = new Vec3(12, 72, -40);
        var end = start.add(0, 0, 17);
        var packet = new SuckCannonNetwork.Frame(4, player, dim, SuckCannonNetwork.Kind.SUCTION, start, end, true);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            SuckCannonNetwork.CODEC.encode(buffer, packet);
            assertEquals(packet, SuckCannonNetwork.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
        for (var bad : List.of(end.add(0, 0, .1), new Vec3(Double.NaN, 0, 0))) {
            assertThrows(IllegalArgumentException.class,
                    () -> new SuckCannonNetwork.Frame(4, player, dim, SuckCannonNetwork.Kind.SUCTION, start, bad));
        }
    }

    @Test void nearAndFarPullConesAndBoundedHomingFollowSourceIntent() throws Exception {
        Vec3 forward = new Vec3(0, 0, 1);
        assertTrue(SuckCannonAim.inPullCone(forward, angle(11, 12)));
        assertFalse(SuckCannonAim.inPullCone(forward, angle(13, 12)));
        assertTrue(SuckCannonAim.inPullCone(forward, angle(109, 2)));
        assertFalse(SuckCannonAim.inPullCone(forward, angle(111, 2)));
        var speed = forward.scale(SuckCannonShot.SPEED);
        var turned = SuckCannonShot.turn(speed, angle(40, 4));
        assertEquals(SuckCannonShot.SPEED, turned.length(), 1e-8);
        assertEquals(angle(10, SuckCannonShot.SPEED).x, turned.x, 1e-8);
        assertEquals(speed, SuckCannonShot.turn(speed, Vec3.ZERO));
        assertEquals(15, SuckCannonShot.DAMAGE);
        assertNotNull(SuckCannonItem.class.getConstructor(Item.Properties.class, Supplier.class, Supplier.class));
    }

    private static Vec3 angle(double degrees, double length) {
        double radians = Math.toRadians(degrees);
        return new Vec3(Math.sin(radians) * length, 0, Math.cos(radians) * length);
    }
}
