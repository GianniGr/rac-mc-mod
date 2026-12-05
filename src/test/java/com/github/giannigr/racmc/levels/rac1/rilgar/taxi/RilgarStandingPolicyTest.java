package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import io.netty.buffer.Unpooled;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RilgarStandingPolicyTest {
    @Test
    void legacyOriginsDecodeAndStandingRecoveryClearsOnlyItsOwnPlayerAndFields() {
        var legacy = new CompoundTag();
        legacy.putInt("racmc:rilgar_taxi_origin", 2);
        legacy.putString("racmc:rilgar_test_return", "operator");
        var standing = new CompoundTag();
        RilgarTaxiRecovery.remember(standing, 4, true);

        assertEquals(TaxiRoute.Stop.LANDING, RilgarTaxiRecovery.origin(legacy));
        assertFalse(RilgarTaxiRecovery.standing(legacy));
        assertEquals(TaxiRoute.Stop.PLAZA, RilgarTaxiRecovery.origin(standing));
        assertTrue(RilgarTaxiRecovery.standing(standing));
        RilgarTaxiRecovery.clear(legacy);
        assertNull(RilgarTaxiRecovery.origin(legacy));
        assertEquals("operator", legacy.getString("racmc:rilgar_test_return"));
        assertTrue(RilgarTaxiRecovery.standing(standing));
        RilgarTaxiRecovery.remember(standing, 2, false);
        assertEquals(TaxiRoute.Stop.LANDING, RilgarTaxiRecovery.origin(standing));
        assertFalse(RilgarTaxiRecovery.standing(standing));
    }

    @Test
    void promptRectangleUsesStrictLocalSourceCoordinates() {
        var pose = new Pose(new Vec3(20, 54, 60), 90);
        assertTrue(RilgarStandingLink.withinPrompt(pose, pose.pivot().add(-.74, 0, .89)));
        assertFalse(RilgarStandingLink.withinPrompt(pose, pose.pivot().add(-.76, 0, 0)));
        assertFalse(RilgarStandingLink.withinPrompt(pose, pose.pivot().add(.57, 0, 0)));
        assertFalse(RilgarStandingLink.withinPrompt(pose, pose.pivot().add(0, 0, .91)));
    }

    @Test
    void wirePromptCanBeWithdrawnAndConfirmationContainsOnlyItsNonce() {
        var nonce = UUID.randomUUID();
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var shown = new RilgarTaxiPromptNetwork.Prompt(Optional.of(nonce));
            var hidden = new RilgarTaxiPromptNetwork.Prompt(Optional.empty());
            var confirm = new RilgarTaxiPromptNetwork.Confirm(nonce);
            RilgarTaxiPromptNetwork.Prompt.CODEC.encode(buf, shown);
            RilgarTaxiPromptNetwork.Prompt.CODEC.encode(buf, hidden);
            RilgarTaxiPromptNetwork.Confirm.CODEC.encode(buf, confirm);
            assertEquals(shown, RilgarTaxiPromptNetwork.Prompt.CODEC.decode(buf));
            assertEquals(hidden, RilgarTaxiPromptNetwork.Prompt.CODEC.decode(buf));
            assertEquals(confirm, RilgarTaxiPromptNetwork.Confirm.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
    }
}
