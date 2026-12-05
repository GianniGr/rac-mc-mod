package com.github.giannigr.racmc.presentation.client.gold;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.junit.jupiter.api.Test;

class GoldWeaponRenderContextTest {
    @Test
    void nativeRenderedArmMapsToTheActorHandRegardlessOfDominantArm() {
        assertEquals(InteractionHand.MAIN_HAND, Rac1GoldWeaponDrawing.handForArm(HumanoidArm.RIGHT, false));
        assertEquals(InteractionHand.OFF_HAND, Rac1GoldWeaponDrawing.handForArm(HumanoidArm.RIGHT, true));
        assertEquals(InteractionHand.MAIN_HAND, Rac1GoldWeaponDrawing.handForArm(HumanoidArm.LEFT, true));
        assertEquals(InteractionHand.OFF_HAND, Rac1GoldWeaponDrawing.handForArm(HumanoidArm.LEFT, false));
    }
}
