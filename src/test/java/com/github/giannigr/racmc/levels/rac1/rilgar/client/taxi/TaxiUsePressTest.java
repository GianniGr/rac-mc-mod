package com.github.giannigr.racmc.levels.rac1.rilgar.client.taxi;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class TaxiUsePressTest {
    @Test
    void onlyFreshPressConfirmsOnceAfterTheOfferWasDrawn() {
        var input = new TaxiUsePress<String>();
        assertFalse(input.press("offer", true));
        input.draw("offer", false);
        assertFalse(input.press("offer", false)); // Release or OS repeat.
        assertTrue(input.press("offer", true));
        assertFalse(input.press("offer", true));
    }

    @Test
    void heldKeyDoesNotConfirmAnIncomingOffer() {
        var input = new TaxiUsePress<String>();
        input.draw("first", false);
        assertTrue(input.press("first", true));
        input.draw("next", true);
        assertFalse(input.press("next", false));
        assertFalse(input.press("next", true));
        input.draw("next", false);
        assertTrue(input.press("next", true));
    }

    @Test
    void replacementOfferOrBindingMustBeDrawnBeforeItCanConfirm() {
        record Shown(String nonce, String binding) {}
        var input = new TaxiUsePress<Shown>();
        var first = new Shown("first", "Enter");
        var replacement = new Shown("next", "Enter");
        var remap = new Shown("next", "P");
        input.draw(first, false);
        assertFalse(input.press(replacement, true));
        assertFalse(input.press(null, true));
        input.draw(replacement, false);
        assertFalse(input.press(remap, true));
        input.draw(remap, false);
        assertTrue(input.press(remap, true));
    }

    @Test
    void screenOrFocusTransitionRequiresAnotherDrawWithTheKeyUp() {
        var input = new TaxiUsePress<String>();
        input.draw("offer", false);
        input.hide();
        assertFalse(input.press("offer", true));
        input.draw("offer", true);
        assertFalse(input.press("offer", true));
        input.draw("offer", false);
        assertTrue(input.press("offer", true));
    }
}
