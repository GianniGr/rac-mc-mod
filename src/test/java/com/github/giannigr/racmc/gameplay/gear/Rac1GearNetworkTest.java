package com.github.giannigr.racmc.gameplay.gear;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment.Module;
import com.github.giannigr.racmc.gameplay.gear.Rac1GearState.ReturnOutcome;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

class Rac1GearNetworkTest {
    @Test void distinctCapabilityDoesNotChangeTheLegacyCarriedBitOrItsMeaning() {
        var state = new Rac1GearState(2, 4, Rac1ClankEquipment.EMPTY, true, false, false, Module.NONE,
                true, true, ReturnOutcome.NONE);
        var packet = new Rac1GearNetwork.DetailedSnapshot(state);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            Rac1GearNetwork.DetailedSnapshot.CODEC.encode(buf, packet);
            assertEquals(25, buf.readableBytes());
            assertEquals(packet, Rac1GearNetwork.DetailedSnapshot.CODEC.decode(buf));
            assertFalse(buf.isReadable());

            Rac1GearNetwork.Snapshot.CODEC.encode(buf, new Rac1GearNetwork.Snapshot(state));
            var old = Rac1GearNetwork.Snapshot.CODEC.decode(buf).state();
            assertTrue(old.clankInInventory());
            assertFalse(old.canEquipClank());
            assertFalse(old.menuCursorOccupied());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test void detailedWireSeparatesReturnDispositions() {
        var back = new Rac1ClankEquipment(true, true, false, false, Module.HELI);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var outcome : ReturnOutcome.values()) {
                var packet = new Rac1GearNetwork.DetailedSnapshot(new Rac1GearState(2, 4, back, false,
                        false, false, Module.NONE, false, false, outcome));
                Rac1GearNetwork.DetailedSnapshot.CODEC.encode(buf, packet);
                assertEquals(packet, Rac1GearNetwork.DetailedSnapshot.CODEC.decode(buf));
                assertFalse(buf.isReadable());
                buf.clear();
            }
        } finally {
            buf.release();
        }
    }

    @Test void selfSnapshotAndConditionalBackRequestRoundTripWithoutPlayerIdentity() {
        var back = new Rac1ClankEquipment(true, true, false, true, Rac1ClankEquipment.Module.HELI);
        var snapshot = new Rac1GearNetwork.Snapshot(new Rac1GearState(3, 2, back, false, false, false));
        var request = new Rac1GearNetwork.EquipBack(3, 2, false);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            Rac1GearNetwork.Snapshot.CODEC.encode(buf, snapshot);
            assertEquals(24, buf.readableBytes());
            assertEquals(snapshot, Rac1GearNetwork.Snapshot.CODEC.decode(buf));
            assertFalse(buf.isReadable());
            Rac1GearNetwork.EquipBack.CODEC.encode(buf, request);
            assertEquals(17, buf.readableBytes());
            assertEquals(request, Rac1GearNetwork.EquipBack.CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test void wrongEpochOrRevisionFailsAtDecodeAndMalformedBackBytesAreRejected() {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            buf.writeLong(0).writeLong(0).writeBoolean(true);
            assertThrows(IllegalArgumentException.class, () -> Rac1GearNetwork.EquipBack.CODEC.decode(buf));
            buf.clear().writeLong(1).writeLong(-1).writeBoolean(true);
            assertThrows(IllegalArgumentException.class, () -> Rac1GearNetwork.EquipBack.CODEC.decode(buf));
            buf.clear().writeLong(1).writeLong(0).writeByte(2);
            assertThrows(IllegalArgumentException.class, () -> Rac1GearNetwork.EquipBack.CODEC.decode(buf));
            buf.clear().writeLong(1).writeLong(1).writeBytes(new byte[7]).writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> Rac1GearNetwork.Snapshot.CODEC.decode(buf));
            buf.clear().writeLong(1).writeLong(1).writeBytes(Rac1ClankEquipment.EMPTY.save()).writeByte(24);
            assertThrows(IllegalArgumentException.class, () -> Rac1GearNetwork.Snapshot.CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }

    @Test void fixtureRoundTripDoesNotProjectANonexistentPhysicalClank() {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var module : new Rac1ClankEquipment.Module[]{
                    Rac1ClankEquipment.Module.HELI, Rac1ClankEquipment.Module.THRUSTER}) {
                var snapshot = new Rac1GearNetwork.Snapshot(new Rac1GearState(
                        2, 10, Rac1ClankEquipment.EMPTY, false, false, false, module));
                Rac1GearNetwork.Snapshot.CODEC.encode(buf, snapshot);
                assertEquals(24, buf.readableBytes());
                var received = Rac1GearNetwork.Snapshot.CODEC.decode(buf);
                assertEquals(snapshot, received);
                assertFalse(received.state().clankUnlocked());
                assertFalse(received.state().allowsBackRequest(true));
                assertTrue(received.state().allowsBackRequest(false));
                buf.clear();
            }
        } finally {
            buf.release();
        }
    }
}
