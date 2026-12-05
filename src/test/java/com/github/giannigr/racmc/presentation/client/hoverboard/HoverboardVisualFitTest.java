package com.github.giannigr.racmc.presentation.client.hoverboard;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.hoverboard.HoverboardMedia;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.gameplay.hoverboard.Hoverboards;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.LayerDefinitions;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** CPU-side fit of the render transforms. Real media is optional and is never exported. */
class HoverboardVisualFitTest {
    private static final float[] HEADINGS = {0, 30, 45, 75, 90, 135, 180};
    private static final float[] BANKS = {-18, 0, 18};
    private static final double DECK = Rac1Hoverboard.DECK_HEIGHT;
    private static final double NATIVE_HALF_WIDTH = .39;
    @TempDir Path temp;

    @Test void fallbackDeckFitsTheGroundAndVanillaBoots() throws IOException {
        assertEquals(.78F, Hoverboards.TYPE.get().getDimensions().width(), 1e-6);
        assertEquals(.24F, Hoverboards.TYPE.get().getDimensions().height(), 1e-6);
        assertEquals(.18, DECK, 1e-6);
        var fallback = deckBounds(fallbackDeck(), false, 0, 0);
        assertEquals(1.0375, fallback.getZsize(), 1e-6);
        assertEquals(.55, fallback.getXsize(), 1e-6);
        var fallbackSweep = checkDeck(fallbackDeck(), false, false);
        checkPlayerFeet(fallback);
        checkCreativeItemFrame(fallbackDeck(), false);
        printDeckFit("native fallback", fallback, fallbackSweep, null);

        var rider = new PoseStack();
        HoverboardVisuals.poseRival(rider, 45, 18, HoverboardVisuals.RivalModel.FALLBACK);
        var fallbackRider = List.of(new Vector3f(-.26F, 0, -.13F), new Vector3f(.26F, 0, .20F),
                new Vector3f(-.19F, .90F, -.05F), new Vector3f(.19F, .90F, .30F));
        assertInside(box(fallbackRider, rider), HoverboardVisuals.rivalCullingBox(Vec3.ZERO), 0);
        var origin = rider.last().pose().transformPosition(new Vector3f());
        assertEquals(DECK, origin.y(), 1e-6, "Fallback AI sits on the same board deck");

        var standard = new PoseStack();
        HoverboardVisuals.poseRival(standard, 0, 0, HoverboardVisuals.RivalModel.RETAIL);
        var mirrored = new PoseStack();
        HoverboardVisuals.poseRival(mirrored, 0, 0, HoverboardVisuals.RivalModel.MIRRORED_RETAIL);
        var sourcePoint = new Vector3f(.30F, .20F, .15F);
        var left = standard.last().pose().transformPosition(sourcePoint, new Vector3f());
        var right = mirrored.last().pose().transformPosition(sourcePoint, new Vector3f());
        assertEquals(-left.x(), right.x(), 1e-6, "Reflect the rig and its lateral anchor together");
        assertEquals(left.y(), right.y(), 1e-6);
        assertEquals(left.z(), right.z(), 1e-6);
    }

    @Test void ntscProductionBoardAndRivalFit() throws Exception {
        checkDisc("RACMC_P118_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test void palProductionBoardAndRivalFit() throws Exception {
        checkDisc("RACMC_P118_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private void checkDisc(String variable, Rac1DiscRevision revision) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank());
        var iso = Path.of(selection).toAbsolutePath().normalize();
        var validator = new Rac1DiscValidator();
        var profile = validator.catalog().profiles().stream()
                .filter(candidate -> candidate.revision() == revision).findFirst().orElseThrow();
        try (var media = new Rac1MediaManager(validator, temp.resolve("hoverboard-visual-fit.properties"))) {
            media.select(iso);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
            while (media.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(10);
            assertTrue(media.isReady(), "Whole disc verification did not pass");
            try (var lease = media.lease(iso, Rac1DiscIdentity.key(revision, profile))) {
                assertEquals(revision, lease.revision());
                var art = HoverboardMedia.load(lease).art();
                assertNotNull(art);
                var neutral = vertices(Rac1ImportedItemPose.sample(art, 0, 0));
                var deck = deckBounds(neutral, true, 0, 0);
                assertEquals(.996, deck.getZsize(), .002);
                assertEquals(.575, deck.getXsize(), .002);
                assertEquals(.139, deck.getYsize(), .002);
                var neutralSweep = checkDeck(neutral, true, false);
                checkPlayerFeet(deck);
                checkCreativeItemFrame(neutral, true);
                AABB airSweep = neutralSweep;
                for (int sequence : new int[]{5, 6}) {
                    for (var frame : HoverboardResources.bake(art, sequence)) {
                        airSweep = airSweep.minmax(checkDeck(vertices(frame), true, true));
                    }
                }
                printDeckFit(revision.toString(), deck, neutralSweep, airSweep);

                var rider = Rac1AssetExtractor.readAnimatedAsset(Rac1LevelAssets.load(lease, 5), 717);
                assertEquals(717, rider.classNumber());
                for (int frame = 0; frame <= 60; frame++) {
                    checkRival(vertices(Rac1ImportedItemPose.sample(rider, 0, frame / 30F)), deck);
                }
                lease.checkValid();
            }
        }
    }

    private static AABB checkDeck(List<Vector3f> vertices, boolean retail, boolean airborne) {
        var nativeCulling = new AABB(-.39, 0, -.39, .39, .24, .39).inflate(.5);
        var sweep = deckBounds(vertices, retail, 0, 0);
        for (float yaw : HEADINGS) {
            for (float bank : BANKS) {
                var envelope = deckBounds(vertices, retail, yaw, bank);
                double clearance = airborne ? HoverboardVisuals.AIR_POSE_CLEARANCE : 0;
                assertTrue(envelope.minY + clearance >= 0, () -> "Deck below the support plane: " + envelope);
                assertInside(envelope, nativeCulling, 0);
                // Render-only overhang beyond a wall flush with the 0.78-square collision body.
                double railOverhang = railOverhang(envelope);
                assertTrue(railOverhang <= .24, () -> "Art overhang grew unexpectedly: " + railOverhang);
                sweep = sweep.minmax(envelope);
            }
        }
        return sweep;
    }

    private static void printDeckFit(String name, AABB deck, AABB neutral, AABB air) {
        System.out.printf(Locale.ROOT, "%s neutral %.4f x %.4f x %.4f; banked floor gap %.4f; rail overhang %.4f%n",
                name, deck.getZsize(), deck.getXsize(), deck.getYsize(), neutral.minY, railOverhang(neutral));
        if (air != null) {
            System.out.printf(Locale.ROOT, "%s air minimum relative to board feet %.4f; rail overhang %.4f%n",
                    name, air.minY, railOverhang(air));
        }
    }

    private static double railOverhang(AABB envelope) {
        return Math.max(Math.max(-envelope.minX, envelope.maxX), Math.max(-envelope.minZ, envelope.maxZ))
                - NATIVE_HALF_WIDTH;
    }

    private static void checkCreativeItemFrame(List<Vector3f> vertices, boolean retail) throws IOException {
        var modelPath = Path.of(System.getProperty("racmc.projectDir"),
                "src/main/resources/assets/racmc/models/item/hoverboard.json");
        var transforms = BlockModel.fromString(Files.readString(modelPath)).getTransforms();
        for (var context : List.of(ItemDisplayContext.GUI, ItemDisplayContext.FIXED)) {
            var pose = new PoseStack();
            transforms.getTransform(context).apply(false, pose);
            // ItemRenderer's -0.5 translation is canceled by HoverboardItemRenderer's +0.5.
            if (retail) HoverboardVisuals.poseRetail(pose, false);
            else HoverboardVisuals.poseFallback(pose);
            assertInside(box(vertices, pose), new AABB(-.5, -.5, -.5, .5, .5, .5), 0);
        }
    }

    private static void checkRival(List<Vector3f> vertices, AABB deck) {
        float bottom = (float) vertices.stream().mapToDouble(Vector3f::y).min().orElseThrow();
        var soles = vertices.stream().filter(point -> point.y() <= bottom + .12F).toList();
        for (var model : List.of(HoverboardVisuals.RivalModel.RETAIL, HoverboardVisuals.RivalModel.MIRRORED_RETAIL)) {
            var pose = new PoseStack();
            HoverboardVisuals.poseRival(pose, 0, 0, model);
            var lowerBand = box(soles, pose);
            assertEquals(DECK, lowerBand.minY, .002, "Imported lower-band soles lost deck anchor");
            assertInside(lowerBand, new AABB(deck.minX, DECK - .002, deck.minZ, deck.maxX, DECK + .12, deck.maxZ), .023);
            var height = box(vertices, pose).getYsize();
            assertEquals(1.58, height, .025, "Scale of imported rider");
            for (float heading : HEADINGS) {
                for (float bank : BANKS) {
                    var rotating = new PoseStack();
                    HoverboardVisuals.poseRival(rotating, heading, bank, model);
                    assertInside(box(vertices, rotating), HoverboardVisuals.rivalCullingBox(Vec3.ZERO), 0);
                }
            }
        }
    }

    private static void checkPlayerFeet(AABB deck) {
        var steve = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64).bakeRoot();
        var alex = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, true), 64, 64).bakeRoot();
        var boots = LayerDefinition.create(HumanoidArmorModel.createBodyLayer(LayerDefinitions.OUTER_ARMOR_DEFORMATION),
                64, 32).bakeRoot();
        for (var model : List.of(steve, alex, boots)) {
            var left = model.getChild("left_leg");
            var right = model.getChild("right_leg");
            HoverboardVisuals.posePlayerLegs(left, right);
            for (var leg : List.of(left, right)) {
                var sole = soleBox(leg, model == boots ? .9F : 0, 0, 0);
                assertInside(sole, new AABB(deck.minX, DECK - .085, deck.minZ, deck.maxX, DECK + .085, deck.maxZ), .027);
                assertTrue(sole.minY <= DECK + .025 && sole.maxY >= DECK - .025,
                        () -> "Native foot misses the deck surface: " + sole);
                for (float yaw : HEADINGS) {
                    for (float bank : BANKS) {
                        assertTrue(soleBox(leg, model == boots ? .9F : 0, yaw, bank).minY > 0,
                                "Native boot extends into level support while banking");
                    }
                }
            }
        }
    }

    private static AABB soleBox(ModelPart leg, float inflate, float yaw, float bank) {
        var pose = new PoseStack();
        pose.translate(0, DECK, 0);
        HoverboardVisuals.posePlayerBank(pose, yaw, bank);
        // LivingEntityRenderer rotation/axis inversion, followed by PlayerRenderer scale and model translation.
        pose.mulPose(Axis.YP.rotationDegrees(180 - yaw - HoverboardVisuals.PLAYER_STANCE_YAW));
        pose.scale(-.9375F, -.9375F, .9375F);
        pose.translate(0, -1.501F, 0);
        var points = new ArrayList<Vector3f>();
        leg.visit(pose, (transform, path, index, cube) -> {
            for (float x : new float[]{cube.minX - inflate, cube.maxX + inflate}) {
                for (float z : new float[]{cube.minZ - inflate, cube.maxZ + inflate}) {
                    points.add(transform.pose().transformPosition(new Vector3f(x, cube.maxY + inflate, z).div(16)));
                }
            }
        });
        return box(points, new PoseStack());
    }

    private static AABB deckBounds(List<Vector3f> vertices, boolean retail, float yaw, float bank) {
        var pose = new PoseStack();
        HoverboardVisuals.poseDeck(pose, yaw, bank);
        if (retail) HoverboardVisuals.poseRetail(pose, false);
        else HoverboardVisuals.poseFallback(pose);
        return box(vertices, pose);
    }

    private static List<Vector3f> fallbackDeck() {
        var points = new ArrayList<Vector3f>();
        for (var part : HoverboardRenderer.FALLBACK_DECK) {
            var bounds = part.bounds();
            for (double x : new double[]{bounds.minX, bounds.maxX}) {
                for (double y : new double[]{bounds.minY, bounds.maxY}) {
                    for (double z : new double[]{bounds.minZ, bounds.maxZ}) {
                        points.add(new Vector3f((float) x, (float) y, (float) z));
                    }
                }
            }
        }
        return points;
    }

    private static List<Vector3f> vertices(Rac1ImportedItemPose.Sample sample) {
        var data = sample.positions();
        var points = new ArrayList<Vector3f>(data.length / 3);
        for (int i = 0; i < data.length; i += 3) points.add(new Vector3f(data[i], data[i + 1], data[i + 2]));
        assertFalse(points.isEmpty());
        return points;
    }

    private static AABB box(List<Vector3f> points, PoseStack pose) {
        float minX = Float.POSITIVE_INFINITY, minY = minX, minZ = minX;
        float maxX = Float.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        var result = new Vector3f();
        for (var vertex : points) {
            pose.last().pose().transformPosition(vertex, result);
            minX = Math.min(minX, result.x);
            minY = Math.min(minY, result.y);
            minZ = Math.min(minZ, result.z);
            maxX = Math.max(maxX, result.x);
            maxY = Math.max(maxY, result.y);
            maxZ = Math.max(maxZ, result.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static void assertInside(AABB inner, AABB outer, double tolerance) {
        var range = outer.inflate(tolerance);
        assertTrue(inner.minX >= range.minX && inner.maxX <= range.maxX
                        && inner.minY >= range.minY && inner.maxY <= range.maxY
                        && inner.minZ >= range.minZ && inner.maxZ <= range.maxZ,
                () -> inner + " outside " + range);
    }
}
