package com.github.giannigr.racmc.presentation.client.swingshot;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.AnimationUtils;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotFirstPersonTest {
    @Test void launcherFacesUpAndInwardLikeTheNativeFirstPersonArm() throws Exception {
        var renderer = nativeHandRenderer();
        var renderArm = ItemInHandRenderer.class.getDeclaredMethod("renderPlayerArm", PoseStack.class,
                MultiBufferSource.class, int.class, float.class, float.class, HumanoidArm.class);
        renderArm.setAccessible(true);
        for (boolean slim : new boolean[] {false, true}) {
            for (var hand : HumanoidArm.values()) {
                boolean left = hand == HumanoidArm.LEFT;
                int side = left ? -1 : 1;
                var nativePose = new PoseStack();
                renderArm.invoke(renderer, nativePose, null, 0, 0f, 0f, hand);
                var root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot();
                var model = new PlayerModel<>(root, slim);
                var arm = left ? model.leftArm : model.rightArm;
                // PlayerRenderer.renderHand sets up its idle model and renders the arm with xRot zero.
                AnimationUtils.bobModelPart(arm, 0, side);
                arm.xRot = 0;
                arm.translateAndRotate(nativePose);

                var fittedArm = SwingshotWrist.firstPersonArm(left, slim);
                var fittedItem = SwingshotWrist.inFirstPerson(left, slim);
                var armAxis = fittedArm.transformDirection(new Vector3f(0, 1, 0)).normalize();
                // Compare roll about the fitted reach. Swingshot keeps its own wrist position and aim.
                var vanillaDorsal = nativePose.last().pose().transformDirection(new Vector3f(0, 0, -1)).normalize();
                vanillaDorsal.fma(-vanillaDorsal.dot(armAxis), armAxis).normalize();
                var launcher = fittedItem.transformDirection(new Vector3f(0, 1, 0)).normalize();
                System.out.printf("%s %s native roll dot=%.6f launcher=(%.6f, %.6f, %.6f)%n",
                        slim ? "Alex" : "Steve", hand, launcher.dot(vanillaDorsal), launcher.x, launcher.y, launcher.z);
                assertTrue(launcher.y > 0 && side * launcher.x < 0 && launcher.dot(vanillaDorsal) > .98f,
                        "Launcher must face up and inward like the native first-person arm");
                assertTrue(fittedItem.transformDirection(new Vector3f(0, 0, 1)).normalize().distance(armAxis) < 1e-6f);
                var wrist = fittedArm.transformPosition(new Vector3f(SwingshotWrist.armCenter(left, slim),
                        SwingshotWrist.WRIST_Y, 0));
                assertTrue(wrist.distance(.50f * side, -.49f, -1.02f) < 1e-6f);
                assertTrue(wrist.distance(fittedItem.getTranslation(new Vector3f())) < 1e-6f);
            }
        }
    }

    private static ItemInHandRenderer nativeHandRenderer() throws Exception {
        // Stub only the skin draw boundary: the actual native method builds the passing PoseStack.
        var minecraft = uninitialized(Minecraft.class);
        var skinRenderer = uninitialized(NoSkinDraw.class);
        var entityRenderer = new EntityRenderDispatcher(minecraft, null, null, null, null, null, null) {
            @Override @SuppressWarnings("unchecked")
            public <T extends Entity> EntityRenderer<? super T> getRenderer(T entity) {
                return (EntityRenderer<? super T>) skinRenderer;
            }
        };
        return new ItemInHandRenderer(minecraft, entityRenderer, null);
    }

    private static <T> T uninitialized(Class<T> type) throws Exception {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var singleton = unsafe.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(singleton.get(null), type));
    }

    private static final class NoSkinDraw extends PlayerRenderer {
        NoSkinDraw() { super(null, false); }

        @Override public void renderRightHand(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player) {}
        @Override public void renderLeftHand(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player) {}
    }
}
