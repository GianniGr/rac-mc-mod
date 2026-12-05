package com.github.giannigr.racmc.presentation.client;

import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.content.item.Rac1BlasterGrip;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Rac1BlasterAimTest {
    static Matrix4f drawChain(ItemTransforms display, Matrix4f projection, Matrix4f handPrefix,
                             boolean left, boolean using, float swing) {
        var stack = new PoseStack();
        stack.mulPose(handPrefix);
        Rac1BlasterHand.apply(stack, projection, left ? HumanoidArm.LEFT : HumanoidArm.RIGHT, using, swing);
        display.getTransform(left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND).apply(left, stack);
        stack.translate(-.5, -.5, -.5);
        Rac1ImportedItemDrawing.restoreSocketOrigin(stack);
        return new Matrix4f(stack.last().pose());
    }

    @Test void dominantGripFitsTheGloveCarryAreaWithAnUprightForwardFacingReceiver() throws Exception {
        var display = BlasterWorldHandContractTest.display();
        for (float aspect : new float[]{4 / 3f, 16 / 9f, 21 / 9f}) {
            for (int fov : new int[]{60, 70, 90, 110}) {
                var projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 128);
                for (boolean left : new boolean[]{false, true}) {
                    var held = drawChain(display, projection, new Matrix4f(), left, false, 0);
                    var grip = projection.transformProject(held.getTranslation(new Vector3f()));
                    float outside = (left ? -1 : 1) * grip.x;
                    assertTrue(outside >= .60f && outside <= .701f);
                    assertEquals(-.65, grip.y, 1e-6);
                    assertTrue(held.equals(drawChain(display, projection, new Matrix4f(), left, true, 0), 1e-6f));
                    assertTrue(held.transformDirection(new Vector3f(1, 0, 0)).distance(0, 1.331490788f, 0) < 1e-6);
                    assertTrue(held.transformDirection(new Vector3f(0, 0, 1)).distance(0, 0, -1.331490788f) < 1e-6);
                    for (double x : new double[]{Rac1BlasterGrip.MESH_MIN_X, Rac1BlasterGrip.MESH_MAX_X})
                        for (double y : new double[]{Rac1BlasterGrip.MESH_MIN_Y, Rac1BlasterGrip.MESH_MAX_Y})
                            for (double z : new double[]{Rac1BlasterGrip.MESH_MIN_Z, Rac1BlasterGrip.MESH_MAX_Z}) {
                                var corner = held.transformPosition(new Vector3f((float) x, (float) y, (float) z));
                                assertTrue(corner.z < -.05);
                                projection.transformProject(corner);
                                assertTrue((left ? -corner.x : corner.x) > .25 && Math.abs(corner.x) < 1);
                                 assertTrue(corner.y < -.025 && corner.y > -.96);
                            }
                }
            }
        }
    }

    @Test void nativeLookLagAndSwingRemainInTheHandChainRatherThanTheWorldMuzzle() throws Exception {
        var display = BlasterWorldHandContractTest.display();
        var projection = new Matrix4f().perspective((float) Math.toRadians(70), 16 / 9f, .05f, 128);
        for (boolean left : new boolean[]{false, true}) {
            var lag = new Matrix4f().rotateX(.045f).rotateY(-.06f).rotateZ(.03f);
            var held = drawChain(display, projection, new Matrix4f(), left, false, 0);
            var moving = drawChain(display, projection, lag, left, false, 0);
            assertTrue(new Matrix4f(lag).mul(held).equals(moving, 1e-6f));
            assertFalse(held.equals(moving, .001f));
            assertFalse(moving.equals(drawChain(display, projection, lag, left, false, .4f), .001f));
            assertTrue(moving.equals(drawChain(display, projection, lag, left, true, .4f), 1e-6f));
        }
    }
}
