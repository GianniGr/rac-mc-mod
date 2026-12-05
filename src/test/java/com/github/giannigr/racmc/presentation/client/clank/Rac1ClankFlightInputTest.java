package com.github.giannigr.racmc.presentation.client.clank;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.client.player.Input;
import org.junit.jupiter.api.Test;

class Rac1ClankFlightInputTest {
    @Test void creativeVanillaSeesTwoPhysicalEdgesEvenWhileClankAdmitsJump() {
        var input=new Input();
        int edges=0;
        for(boolean held:new boolean[]{true,true,false,true}) {
            boolean previous=input.jumping; // Native aiStep captures this before refreshing Input.
            input.jumping=held;
            Rac1ClankPrediction.resolveJumpInput(input,true,true);
            assertEquals(held,input.jumping);
            if(!previous&&input.jumping)edges++;
        }
        assertEquals(2,edges);
    }

    @Test void survivalStillOnlySuppressesAnAdmittedPackJump() {
        var input=new Input();
        input.jumping=true;
        Rac1ClankPrediction.resolveJumpInput(input,false,false);
        assertTrue(input.jumping);
        Rac1ClankPrediction.resolveJumpInput(input,true,false);
        assertFalse(input.jumping);
    }
}
