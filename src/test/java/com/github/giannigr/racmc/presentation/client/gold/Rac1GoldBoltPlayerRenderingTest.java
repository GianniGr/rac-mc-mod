package com.github.giannigr.racmc.presentation.client.gold;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.gold.Rac1AuthoredGoldBoltSites;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldBoltSites;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Rac1GoldBoltPlayerRenderingTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void bothSkinModelsApplyToWearAndNativeArmorAndRestoreAfterFailure(boolean slim) {
        var model = steve(slim);
        var armor = steve(slim);
        var owner = new Object();
        var observer = new Object();
        var pose = target(slim);
        model.rightArm.xRot = .25f;
        model.rightSleeve.zRot = .45f;
        model.rightSleeve.visible = false;
        assertThrows(IllegalStateException.class, () -> Rac1GoldBoltPlayerRendering.renderScoped(owner, model,
                pose, -90, 1, () -> {
                    assertEquals(-90, Rac1GoldBoltPlayerRendering.bodyYaw(5));
                    Rac1GoldBoltPlayerRendering.apply(observer);
                    assertEquals(.25f, model.rightArm.xRot);
                    Rac1GoldBoltPlayerRendering.apply(owner);
                    assertEquals(slim ? 2.5f : 2, model.rightArm.y);
                    assertEquals(-1.2f, model.rightArm.xRot, 0.0001f);
                    assertEquals(model.rightArm.xRot, model.rightSleeve.xRot);
                    assertEquals(model.rightLeg.zRot, model.rightPants.zRot);
                    assertEquals(model.body.xRot, model.jacket.xRot);
                    assertEquals(model.head.yRot, model.hat.yRot);
                    assertFalse(model.rightSleeve.visible);
                    model.copyPropertiesTo(armor);
                    assertEquals(model.rightArm.xRot, armor.rightArm.xRot);
                    assertEquals(model.rightArm.y, armor.rightArm.y);
                    assertEquals(0, Rac1GoldBoltPlayerRendering.heldScale(owner));
                    assertEquals(1, Rac1GoldBoltPlayerRendering.heldScale(observer));
                    Rac1GoldBoltPlayerRendering.renderScoped(observer, model, null, 0, 0, () -> {
                        assertEquals(23, Rac1GoldBoltPlayerRendering.bodyYaw(23));
                        assertEquals(.25f, model.rightArm.xRot);
                        model.rightArm.xRot = -.8f;
                    });
                    assertEquals(-1.2f, model.rightArm.xRot, 0.0001f);
                    throw new IllegalStateException("synthetic failing layer");
                }));
        assertEquals(.25f, model.rightArm.xRot);
        assertEquals(.45f, model.rightSleeve.zRot);
        assertFalse(model.rightSleeve.visible);
        assertEquals(1, Rac1GoldBoltPlayerRendering.heldScale(owner));
        assertEquals(23, Rac1GoldBoltPlayerRendering.bodyYaw(23));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rendererFacesThePickupAtEntryAndDuringTheNeutralFinish(boolean slim) {
        var model = steve(slim);
        var owner = new Object();
        model.head.setRotation(.48f, -1.4f, .52f);
        model.body.yRot = .82f;
        for (float weight : new float[] {0, .5f, 1, 0}) {
            Rac1GoldBoltPlayerRendering.renderScoped(owner, model, target(slim), 153, weight, () -> {
                assertEquals(153, Rac1GoldBoltPlayerRendering.bodyYaw(-26));
                Rac1GoldBoltPlayerRendering.apply(owner);
                assertEquals(0, model.head.yRot, 1e-6);
                assertEquals(model.head.yRot, model.hat.yRot);
                assertEquals(0, model.body.yRot, 1e-6);
            });
        }
        assertEquals(-1.4f, model.head.yRot);
        assertEquals(.82f, model.body.yRot);
    }

    @Test
    void nativeAxesAndBothBoundariesHaveSmoothWeights() {
        assertEquals(new Vector3f(-3, -2, -1), Rac1GoldBoltPose.toModel(new Vector3f(1, 2, 3)));
        assertEquals(0, new Vector3f(.9375f, 0, 0).distance(
                Rac1GoldBoltPose.toStage(new Vector3f(0, Rac1GoldBoltPose.MODEL_ORIGIN_Y * 16, -16))), 1e-6);
        assertEquals(0, Rac1GoldBoltPose.weight(0, 5.6f));
        assertEquals(0, Rac1GoldBoltPose.weight(5.6f, 5.6f));
        assertEquals(1, Rac1GoldBoltPose.weight(.28f, 5.6f));
        assertEquals(1, Rac1GoldBoltPose.weight(4, 5.6f));
        assertEquals(.5f, Rac1GoldBoltPose.weight(.14f, 5.6f), 1e-5f);
        assertEquals(.5f, Rac1GoldBoltPose.weight(5.465f, 5.6f), 1e-5f);
        assertEquals(Rac1GoldBoltScene.idleHeight(new BlockPos(15, 72, 0), null, 3599, 1),
                Rac1GoldBoltScene.idleHeight(new BlockPos(15, 72, 0), null, 3600, 0), 1e-12);
    }

    @Test
    void authoredSceneStartsAtTheSameContinuousAnchorAsTheVisibleCaveBolt() {
        var site = NovalisGoldBoltSites.SITES.getFirst();
        var dim = NovalisLevel.LEVEL.location();
        var cell = site.sceneCell();
        assertSame(site, Rac1AuthoredGoldBoltSites.matchingSite(dim, cell, site.receipt()));
        assertNull(Rac1AuthoredGoldBoltSites.matchingSite(Level.OVERWORLD.location(), cell, site.receipt()));
        assertNull(Rac1AuthoredGoldBoltSites.matchingSite(dim, cell.above(), site.receipt()));
        var other = UUID.randomUUID();
        assertNull(Rac1AuthoredGoldBoltSites.matchingSite(dim, cell, other));
        var exact = Rac1GoldBoltScene.sourcePoint(cell, site.receipt(), 20, site);
        assertEquals(site.pickupPoint().add(0, .08, 0), exact);
        var nativePoint = Rac1GoldBoltScene.sourcePoint(cell, other, 20, null);
        assertEquals(Vec3.atCenterOf(cell).x, nativePoint.x);
        assertNotEquals(nativePoint, exact);
    }

    @Test
    void syntheticImportedPlacementUsesTheSameIdentityAndSceneAnchor() {
        var dimension = ResourceLocation.parse("racmc:test_original");
        var point = new Vec3(-18.27, 73.24, 15.92);
        var row = new Rac1AuthoredObjects.Key(42, 138);
        var site = Rac1AuthoredGoldBoltSites.Site.moby(dimension, row, point, 1.25f);
        assertEquals(row.receiptId(dimension), site.receipt());
        assertTrue(site.matches(dimension, site.sceneCell(), site.receipt()));
        assertFalse(site.matches(NovalisLevel.LEVEL.location(), site.sceneCell(), site.receipt()));
        assertFalse(site.matches(dimension, site.sceneCell().west(), site.receipt()));
        assertEquals(point.add(0, .08, 0), Rac1GoldBoltScene.sourcePoint(site.sceneCell(), site.receipt(), 20, site));
    }

    @Test
    void nativeRenderAndBoltGuideUseTheSameSignedAxes() {
        var pixel = new Vector3f(-5.4f, 3.2f, -7);
        var stageSocket = Rac1GoldBoltPose.toStage(pixel);
        for (float yaw : new float[] {0, (float) Math.PI / 2, (float) Math.PI, -(float) Math.PI / 2}) {
            var scene = new Rac1GoldBoltScene(BlockPos.ZERO, null, false, Vec3.ZERO, Vec3.ZERO, yaw,
                    null, null, null);
            var poses = new PoseStack();
            float scale = Rac1GoldBoltPose.PLAYER_RENDER_SCALE;
            poses.mulPose(Axis.YP.rotationDegrees(180 - scene.bodyYaw()));
            poses.scale(-scale, -scale, scale);
            poses.translate(0, -Rac1GoldBoltPose.MODEL_ORIGIN_Y, 0);
            var nativeSocket = poses.last().pose().transformPosition(new Vector3f(pixel).div(16));
            Vec3 guided = new Vec3(stageSocket.x, stageSocket.y, stageSocket.z).yRot(yaw);
            assertEquals(0, nativeSocket.distance((float) guided.x, (float) guided.y, (float) guided.z), 1e-5);
        }
    }

    @Test
    void bodyYawMixinUsesThePinnedNativeMethodDescriptor() throws Exception {
        var nativeMethod = LivingEntityRenderer.class.getDeclaredMethod("setupRotations", LivingEntity.class,
                PoseStack.class, float.class, float.class, float.class, float.class);
        String target = "L" + LivingEntityRenderer.class.getName().replace('.', '/') + ";setupRotations"
                + MethodType.methodType(nativeMethod.getReturnType(), nativeMethod.getParameterTypes()).descriptorString();
        // Read class bytes without asking Mixin to load a class from its owned package.
        try (var bytes = getClass().getResourceAsStream("mixin/GoldBoltLivingRenderMixin.class")) {
            assertNotNull(bytes);
            assertTrue(new String(bytes.readAllBytes(), StandardCharsets.ISO_8859_1).contains(target));
        }
    }

    private static PlayerModel<net.minecraft.client.player.AbstractClientPlayer> steve(boolean slim) {
        return new PlayerModel<>(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim),
                64, 64).bakeRoot(), slim);
    }

    private static Rac1GoldBoltPose.Pose target(boolean slim) {
        var body = part(0, 1, 0, .3f);
        var head = part(0, 1, 0, .1f);
        var right = part(-5, slim ? 2.5f : 2, 1, -1.2f);
        var left = part(5, slim ? 2.5f : 2, 0, .4f);
        var leg = part(-1.9f, 12, 0, .2f);
        return new Rac1GoldBoltPose.Pose(body, head, right, left, leg, leg, right.at(-1, 9.5f, 0));
    }

    private static Rac1GoldBoltPose.Part part(float x, float y, float z, float pitch) {
        return new Rac1GoldBoltPose.Part(new Vector3f(x, y, z), new Quaternionf().rotationX(pitch));
    }
}
