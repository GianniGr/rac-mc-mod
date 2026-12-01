package com.github.giannigr.racmc.client.devastator;

import static com.github.giannigr.racmc.item.weapon.devastator.DevastatorPresentationSignal.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.item.weapon.devastator.DevastatorPresentationSignal;
import com.github.giannigr.racmc.item.weapon.devastator.DevastatorPresentationSignal.Kind;
import com.github.giannigr.racmc.sound.Rac1DevastatorAudio.Cue;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class DevastatorPresentationTest {
    private static final ResourceLocation WORLD = ResourceLocation.withDefaultNamespace("overworld");
    private static final ResourceLocation OTHER = ResourceLocation.withDefaultNamespace("the_nether");
    private static final UUID OWNER = new UUID(0, 1), VIEWER = new UUID(0, 2),
            EQUIP = new UUID(0, 3), MISSILE = new UUID(0, 4);
    private static final Vec3 ORIGIN = new Vec3(-2, 64, 32);
    private static final Vec3 HEADING = new Vec3(0, 0, 1);
    private static final Vec3 NORMAL = new Vec3(0, 1, 0);

    @Test void onlyAcceptedAudibleRolesHaveCues() {
        assertNull(DevastatorClient.cue(EQUIP_START));
        assertNull(DevastatorClient.cue(UNEQUIP));
        assertEquals(Cue.EQUIP_FIRST, DevastatorClient.cue(EQUIP_FIRST));
        assertEquals(Cue.EQUIP_SECOND, DevastatorClient.cue(EQUIP_SECOND));
        assertEquals(Cue.DRY, DevastatorClient.cue(DRY));
        assertEquals(Cue.LAUNCH, DevastatorClient.cue(LAUNCH));
        assertEquals(Cue.BLAST, DevastatorClient.cue(BLAST));
    }

    @Test void wirePreservesTheAcceptedIdentityAndRejectsTrailingData() {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var event : new DevastatorPresentationSignal[]{
                    held(EQUIP_START, 100), held(EQUIP_FIRST, 101), held(EQUIP_SECOND, 106),
                    held(DRY, 108), held(UNEQUIP, 122), missile(LAUNCH, 108, null),
                    missile(BLAST, 109, null), missile(BLAST, 109, NORMAL)}) {
                DevastatorPresentationSignal.CODEC.encode(buffer, event);
                assertEquals(event, DevastatorPresentationSignal.CODEC.decode(buffer));
                buffer.clear();
            }
            DevastatorPresentationSignal.CODEC.encode(buffer, held(EQUIP_START, 100));
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> DevastatorPresentationSignal.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test void rejectsInvalidRoleTimingsAndNonunitVectors() {
        assertThrows(IllegalArgumentException.class, () -> held(EQUIP_FIRST, 100));
        assertThrows(IllegalArgumentException.class, () -> held(EQUIP_SECOND, 108));
        assertThrows(IllegalArgumentException.class, () -> held(DRY, 107));
        assertThrows(IllegalArgumentException.class, () -> missile(LAUNCH, 108, NORMAL));
        assertThrows(IllegalArgumentException.class, () -> missile(BLAST, 109, NORMAL.scale(2)));
        assertThrows(IllegalArgumentException.class, () -> new DevastatorPresentationSignal(
                LAUNCH, WORLD, OWNER, EQUIP, 100, 110, MISSILE, ORIGIN, new Vec3(Double.NaN, 0, 0), null));
    }

    @Test void gatesOwnerOnlyEdgesAndRejectsReplayForeignWorldAndClosedEquip() {
        var gate = new DevastatorPresentationGate();
        assertFalse(gate.accept(held(EQUIP_FIRST, 101), WORLD, VIEWER, 101));
        assertFalse(gate.accept(held(EQUIP_FIRST, 101), OTHER, OWNER, 101));
        assertTrue(gate.accept(held(EQUIP_FIRST, 101), WORLD, OWNER, 101));
        assertFalse(gate.accept(held(EQUIP_FIRST, 101), WORLD, OWNER, 101));
        assertFalse(gate.accept(held(EQUIP_SECOND, 106), WORLD, OWNER, 102));
        assertTrue(gate.accept(held(UNEQUIP, 106), WORLD, VIEWER, 106));
        assertFalse(gate.accept(held(EQUIP_SECOND, 106), WORLD, OWNER, 106));
        assertFalse(gate.accept(held(DRY, 108), WORLD, OWNER, 110));
        gate.reset(110);
        assertFalse(gate.accept(missile(BLAST, 110, NORMAL), WORLD, VIEWER, 111));
    }

    @Test void repeatedDryEdgesHaveMonotonicTicksAndTerminalCannotResurrectFlight() {
        var gate = new DevastatorPresentationGate();
        assertTrue(gate.accept(held(DRY, 108), WORLD, OWNER, 109));
        assertTrue(gate.accept(held(DRY, 120), WORLD, OWNER, 121));
        assertFalse(gate.accept(held(DRY, 120), WORLD, OWNER, 121));
        assertTrue(gate.accept(missile(BLAST, 122, NORMAL), WORLD, VIEWER, 123));
        assertFalse(gate.accept(missile(BLAST, 122, NORMAL), WORLD, VIEWER, 123));
        assertTrue(gate.ended(MISSILE));
        assertFalse(gate.accept(missile(LAUNCH, 121, null), WORLD, VIEWER, 123));
        assertFalse(gate.accept(missile(LAUNCH, 119, null), WORLD, VIEWER, 130));
    }

    @Test void missileRetainsItsSourceXAxisForEveryTrackedHeading() {
        for (var direction : new Vec3[]{HEADING, NORMAL, new Vec3(-1, 0, 0), new Vec3(2, 1, 3).normalize()}) {
            var nose = new Vector3f(1, 0, 0).rotate(DevastatorMissileRenderer.orientation(direction));
            assertEquals(direction.x, nose.x, 1e-5);
            assertEquals(direction.y, nose.y, 1e-5);
            assertEquals(direction.z, nose.z, 1e-5);
        }
    }

    private static DevastatorPresentationSignal held(Kind kind, long tick) {
        return new DevastatorPresentationSignal(kind, WORLD, OWNER, EQUIP, 100, tick, null, ORIGIN, null, null);
    }

    private static DevastatorPresentationSignal missile(Kind kind, long tick, Vec3 normal) {
        return new DevastatorPresentationSignal(kind, WORLD, OWNER, EQUIP, 100, tick, MISSILE, ORIGIN, HEADING, normal);
    }
}
