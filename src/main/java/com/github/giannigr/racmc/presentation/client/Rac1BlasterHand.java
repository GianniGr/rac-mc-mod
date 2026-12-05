package com.github.giannigr.racmc.presentation.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.github.giannigr.racmc.content.item.Rac1BlasterGrip;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4fc;
import org.joml.Vector2f;

/**
 * The place of the Blaster in the hand of the player in the first person.
 *
 * <p>The game of blocks moves the hand of a player that uses an item down by three fifths of a
 * block, and it moves the hand up again when the use is over. The share of the equip of the hand
 * is the share of the place of the hand of the player, and it is at its lowest while the item is
 * used. The weapon of the game would sink out of the screen while it is fired and jump back into
 * it when the trigger is released.
 *
 * <p>The weapon of the game is therefore given its own place in the hand of the player: the place
 * of the hand of the player, without the share of the equip of the hand. The weapon stands in the
 * same place in the hand of the player while it is only held, while it is fired and while the
 * trigger is released, and the animation of the shot of the weapon is the animation of the mesh
 * of the weapon, which is not touched here.
 */
public final class Rac1BlasterHand {

    /**
     * The share of the equip of the hand of the game of blocks, in blocks.
     *
     * <p>The game of blocks lowers the hand of a player that uses an item by three fifths of a
     * block, and it lowers the hand of a player that takes a new item in his hand by the same
     * measure. The weapon of the game does not take part in it.
     */
    public static final double EQUIP_DROP = 0.6;

    /** Both assets are in source units. Compare neutral sole-to-crown heights, not hitboxes. */
    private static final float CARRY_SCALE = (float) (1.875 / 1.408195999 / Rac1BlasterGrip.FIRST_PERSON_SCALE);

    private Rac1BlasterHand() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Moves the hand of the player to the place of the weapon of the game.
     *
     * <p>The turn of the arm of the game of blocks while the player swings his arm is kept, so
     * that the weapon of the game swings with the arm of the player when the player swings his
     * arm.
     *
     * @param poseStack the stack of the poses of the game
     * @param arm the arm of the player that holds the weapon
     * @param using whether the weapon is used with the hand of the player
     * @param swingProgress the share of the swing of the arm of the player
     */
    public static void apply(PoseStack poseStack, HumanoidArm arm, boolean using,
            float swingProgress) {
        apply(poseStack, RenderSystem.getProjectionMatrix(), arm, using, swingProgress);
    }

    /** Uses the active hand-pass projection; the caller retains native bob and look lag. */
    public static void apply(PoseStack poseStack, Matrix4fc projection, HumanoidArm arm, boolean using,
                             float swingProgress) {
        float side = arm == HumanoidArm.RIGHT ? 1.0f : -1.0f;
        if (!using) {
            // The move of the arm of the game of blocks while the player swings his arm.
            float f = -0.4f * Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
            float f1 = 0.2f * Mth.sin(Mth.sqrt(swingProgress) * (float) (Math.PI * 2));
            float f2 = -0.2f * Mth.sin(swingProgress * (float) Math.PI);
            poseStack.translate(side * f, f1, f2);
        }
        // The Blaster extends up and inboard of its socket. Offset that socket from the
        // glove's palm so the visible bodies occupy the same low, outside part of the view.
        float aspect = projection.m11() / projection.m00();
        float narrowInset = Math.clamp((16f / 9f - aspect) * .12f, 0f, .12f);
        float leftInset = arm == HumanoidArm.LEFT ? .04f : 0f; // Clearance for the asymmetric firing mesh.
        // The larger receiver needs more depth to keep the entire firing cycle inside the view.
        float depth = (float) (1.44 * WeaponFirstPersonFraming.carryDepth(projection.m11(), 0));
        float x = (float) (side * (WeaponFirstPersonFraming.SIDE + .17 - narrowInset - leftInset));
        float y = (float) (WeaponFirstPersonFraming.HEIGHT - .25);
        var grip = Rac1BlasterAim.atDepth(projection, new Vector2f(x, y), depth);
        poseStack.translate(grip.x, grip.y, grip.z);
        poseStack.scale(CARRY_SCALE, CARRY_SCALE, CARRY_SCALE);
        if (using) {
            // The weapon is used with the hand of the player: the game of blocks does not turn the
            // arm of the player while the weapon is used.
            return;
        }
        // The turn of the arm of the game of blocks while the player swings his arm.
        float f3 = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        poseStack.mulPose(Axis.YP.rotationDegrees(side * (45.0f + f3 * -20.0f)));
        float f4 = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        poseStack.mulPose(Axis.ZP.rotationDegrees(side * f4 * -20.0f));
        poseStack.mulPose(Axis.XP.rotationDegrees(f4 * -80.0f));
        poseStack.mulPose(Axis.YP.rotationDegrees(side * -45.0f));
    }
}
