package com.github.giannigr.racmc.presentation.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.ModSource;
import com.github.giannigr.racmc.content.item.Rac1BlasterMovement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Focused checks for movement while actively using a supported launcher.
 *
 * <p>The game of blocks keeps a fifth of the input of the keyboard of a player that uses an
 * item. The movement hook cancels that multiplier for the Blaster and Devastator.
 */
class Rac1BlasterSpeedTest {

    @Test
    @DisplayName("Only the existing Blaster and an actively used main-hand Devastator restore input")
    void onlyActiveMainHandLaunchersKeepTheSpeed() {
        String body = ModSource.methodOf(
                ModSource.of("com/github/giannigr/racmc/platform/neoforge/client/RacMcClient.java"),
                "public static void onMovementInputUpdate(");
        assertTrue(body.contains("Rac1BlasterClient.isFiring"),
                "the input of the player is changed without asking whether the weapon fires");
        assertTrue(body.indexOf("Rac1BlasterClient.isFiring") < body.indexOf("compensate"),
                "the input of the player is changed before the weapon is asked for");
        String devastator = body.substring(body.indexOf("boolean devastator"), body.indexOf("boolean firing"));
        assertTrue(devastator.contains("local.isUsingItem()"));
        assertTrue(devastator.contains("local.getUsedItemHand() == InteractionHand.MAIN_HAND"));
        assertTrue(devastator.contains("active == local.getMainHandItem()"));
        assertTrue(devastator.contains("active.is(RacMcItems.DEVASTATOR.get())"));
        assertTrue(devastator.contains("!local.isPassenger()"));
        assertTrue(body.contains("boolean firing = Rac1BlasterClient.isFiring(local) || devastator;"));
        assertTrue(body.contains("if (!firing || local.isPassenger())"));
        int sprint = body.indexOf("Rac1BlasterClient.sprint(local, input, firing)");
        assertTrue(sprint >= 0 && sprint < body.indexOf("compensate"));
        assertTrue(body.contains("input.leftImpulse = Rac1BlasterMovement.compensate(input.leftImpulse)"));
        assertTrue(body.contains("input.forwardImpulse = Rac1BlasterMovement.compensate(input.forwardImpulse)"));
    }

    @Test
    @DisplayName("The inverse item-use multiplier preserves signed and already sneak-scaled input")
    void inverseItemUseMultiplierPreservesRawInput() {
        for (float impulse : new float[] { -1, -.3f, 0, .3f, 1 }) {
            assertEquals(impulse, Rac1BlasterMovement.compensate(impulse) * .2f, 1.0e-6f);
        }
    }

    @Test
    @DisplayName("The input of the player is not changed anywhere else")
    void theInputIsNotChangedAnywhereElse() {
        String source = ModSource.of("com/github/giannigr/racmc/platform/neoforge/client/RacMcClient.java");
        String body = ModSource.methodOf(source, "public static void onMovementInputUpdate(");
        String rest = source.replace(body, "");
        assertFalse(rest.contains("leftImpulse"), "the input of the player is changed somewhere else");
        assertFalse(rest.contains("forwardImpulse"),
                "the input of the player is changed somewhere else");
    }
}
