package com.github.giannigr.racmc.presentation.client.swingshot;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.ClientHooks;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotWristTest {
    @Test void measuredOvalContactClearsBothNativeSquareSleeves() {
        for (boolean slim : new boolean[] {false, true}) {
            var mesh = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot();
            for (boolean left : new boolean[] {false, true}) {
                var arm = mesh.getChild(left ? "left_arm" : "right_arm").getRandomCube(net.minecraft.util.RandomSource.create(0));
                assertEquals((arm.minX + arm.maxX) / 32, SwingshotWrist.armCenter(left, slim));
                assertTrue(SwingshotWrist.WRIST_Y > arm.minY / 16 && SwingshotWrist.WRIST_Y < arm.maxY / 16);
                // Vanilla layer extends each raw arm face by .25 pixel for its sleeve.
                float sleeveHalfWidth = (arm.maxX - arm.minX + .5f) / 32;
                float sleeveHalfDepth = (arm.maxZ - arm.minZ + .5f) / 32;
                for (int angle = 0; angle < 64; angle++) {
                    double radians = Math.TAU * angle / 64;
                    var fit = SwingshotWrist.fitPoint(
                            SwingshotWrist.CUFF_X + SwingshotWrist.CUFF_HALF_WIDTH * (float) Math.cos(radians),
                            SwingshotWrist.CUFF_Y + SwingshotWrist.CUFF_HALF_DEPTH * (float) Math.sin(radians),
                            0, slim, new Vector3f());
                    assertTrue(Math.max(Math.abs(fit.x) / sleeveHalfWidth,
                            Math.abs(fit.y) / sleeveHalfDepth) > 1, "The fitted contact enters the square sleeve");
                }
            }
        }
    }

    @Test void heldFitKeepsTheOriginalWristUnderAnIndependentlyRotatedNativeArm() {
        for (boolean slim : new boolean[] {false, true}) {
            var model = rotatedPlayerModel(slim);
            for (boolean left : new boolean[] {false, true}) {
                var arm = left ? model.leftArm : model.rightArm;
                var rawArm = new PoseStack();
                arm.translateAndRotate(rawArm);
                var held = nativeGrip(model, left).mul(SwingshotWrist.inThirdPerson(left, slim, slim ? arm : null));
                var local = new Matrix4f(rawArm.last().pose()).invert().mul(held);
                var origin = local.transformPosition(new Vector3f());
                assertVector(new Vector3f(SwingshotWrist.armCenter(left, slim), SwingshotWrist.WRIST_Y, 0), origin);
                assertVector(new Vector3f(0, 1, 0), local.transformDirection(new Vector3f(0, 0, 1)).normalize());
                assertVector(new Vector3f(0, 0, -1), local.transformDirection(new Vector3f(0, 1, 0)).normalize());
                assertEquals(left ? -1 : 1, Math.signum(local.transformDirection(new Vector3f(1, 0, 0)).x));
                assertVector(SwingshotWrist.firstPersonArm(left, slim).transformPosition(origin),
                        SwingshotWrist.inFirstPerson(left, slim).transformPosition(new Vector3f()));
            }
        }
    }

    static PlayerModel<?> rotatedPlayerModel(boolean slim) {
        var root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot();
        var model = new PlayerModel<>(root, slim);
        for (var arm : new net.minecraft.client.model.geom.ModelPart[] {model.leftArm, model.rightArm}) {
            // Same arm Euler angles as the T52 independent reproduction.
            arm.xRot = -.72f;
            arm.yRot = .36f;
            arm.zRot = .20f;
        }
        return model;
    }

    static Matrix4f nativeGrip(PlayerModel<?> model, boolean left) {
        var pose = new PoseStack();
        model.translateToHand(left ? HumanoidArm.LEFT : HumanoidArm.RIGHT, pose);
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.translate((left ? -1 : 1) / 16f, .125f, -.625f);
        return pose.last().pose();
    }

    @Test void nativeGuiModelRoutesUseOriginalOnlyWhenTheCurrentRoleIsReady() throws Exception {
        Path model = Path.of(System.getProperty("racmc.projectDir"),
                "src/main/resources/assets/racmc/models/item/swingshot.json");
        var gadget = BlockModel.fromString(Files.readString(model));
        gadget.resolveParents(id -> {
            assertEquals(ResourceLocation.withDefaultNamespace("builtin/entity"), id);
            return ModelBakery.BLOCK_ENTITY_MARKER;
        });
        var baked = gadget.bake(null, material -> null, BlockModelRotation.X0_Y0);
        var gadgetPose = new PoseStack();
        var resolvedGadget = baked.getOverrides().resolve(baked, null, null, null, 0);
        assertTrue(ClientHooks.handleCameraTransforms(gadgetPose, resolvedGadget, ItemDisplayContext.GUI, false)
                .isCustomRenderer());
        assertTrue(baked.usesBlockLight());
        assertEquals(new Matrix4f(), gadgetPose.last().pose());
        var ready = new AtomicBoolean();
        BakedModel fallback = fallbackModel();
        for (var role : new SwingshotItemRendering.Role[] {
                SwingshotItemRendering.Role.PULL, SwingshotItemRendering.Role.SWING}) {
            BakedModel itemModel = SwingshotItemRendering.previewModel(fallback, ready::get);
            // Same override resolution and transformed model check as ItemRenderer, with no GUI or device.
            BakedModel resolved = itemModel.getOverrides().resolve(itemModel, null, null, null, 0);
            var pose = new PoseStack();
            ready.set(false);
            assertSame(fallback, resolved.applyTransform(ItemDisplayContext.GUI, pose, false), role.name());
            ready.set(true);
            assertTrue(resolved.applyTransform(ItemDisplayContext.GUI, pose, false).isCustomRenderer(), role.name());
            assertSame(fallback, resolved.applyTransform(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, pose, false));
            ready.set(false);
            assertSame(fallback, resolved.applyTransform(ItemDisplayContext.GUI, pose, false), "revoked " + role);
        }
    }

    private static BakedModel fallbackModel() {
        return (BakedModel) Proxy.newProxyInstance(BakedModel.class.getClassLoader(), new Class<?>[] {BakedModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getOverrides" -> ItemOverrides.EMPTY;
                    case "applyTransform" -> proxy;
                    default -> throw new AssertionError(method.getName());
                });
    }

    private static void assertVector(Vector3f expected, Vector3f actual) {
        assertEquals(expected.x, actual.x, 1e-5);
        assertEquals(expected.y, actual.y, 1e-5);
        assertEquals(expected.z, actual.z, 1e-5);
    }
}
