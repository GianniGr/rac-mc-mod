package com.github.giannigr.racmc.presentation.client.gold;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SourceTiming;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.Key;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.Start;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** Headless receipt-to-render trace. Vertices are recorded before GPU submission, using synthetic local art. */
class Rac1GoldBoltObserverTraceTest {
    private static final ResourceLocation WORLD = ResourceLocation.withDefaultNamespace("overworld");
    private static final ResourceLocation OTHER_WORLD = ResourceLocation.withDefaultNamespace("the_nether");
    private static final BlockPos SITE = new BlockPos(-4, 70, 5);
    private static final Vec3 FEET = new Vec3(-4.3, 70, 5.2);

    @Test
    void lateObserverRendersBothWorldDrawsDuringTheSameAcceptedStage() throws Exception {
        var collector = new Object();
        var bystander = new Object();
        var stages = new Rac1GoldBoltObservers<>();
        var key = new Key(WORLD, 54, UUID.randomUUID(), UUID.randomUUID(), 100);
        stages.start(collector, WORLD, 54, key.actor(), start(key, 148), 103);
        var view = stages.get(54, collector);
        assertNotNull(view);
        assertNull(stages.get(54, bystander));

        var art = boltArt();
        var hero = heroArt();
        assertNull(view.moment(104, .5f, false, null, hero));
        assertNull(view.moment(104, .5f, false, art, null));
        var moment = view.moment(104, .5f, false, art, hero);
        assertNotNull(moment);
        assertEquals(48.5f / 20, moment.sample().seconds());
        assertEquals(1, moment.weight());
        assertEquals(key.incarnation(), moment.scene().placementId());
        assertEquals(FEET, moment.scene().feet());

        // Just as in the native render, start at the interpolated entity transform.
        var playerPose = new PoseStack();
        playerPose.translate(.5, 0, -.5);
        var model = new PlayerModel<AbstractClientPlayer>(LayerDefinition.create(
                PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64).bakeRoot(), false);
        var nativeVertices = drawPlayer(model, playerPose);
        var observedVertices = new Vertices();
        Rac1GoldBoltPlayerRendering.renderScoped(collector, model, moment.pose(),
                moment.scene().bodyYaw(), moment.weight(), () -> {
                    Rac1GoldBoltPlayerRendering.apply(bystander);
                    assertEquals(nativeVertices, drawPlayer(model, playerPose));
                    Rac1GoldBoltPlayerRendering.apply(collector);
                    model.renderToBuffer(playerPose, observedVertices, 0, 0);
                });
        assertFalse(nativeVertices.isEmpty());
        assertEquals(nativeVertices.size(), observedVertices.points.size());
        assertNotEquals(nativeVertices, observedVertices.points);
        assertEquals(nativeVertices, drawPlayer(model, playerPose));

        // Start-before-removal, removal-before-start, and same-cell replacement.
        assertNull(Rac1GoldBoltRendering.detachedFrame(moment, 1, true, key.incarnation()));
        assertNull(Rac1GoldBoltRendering.detachedFrame(moment, 1, true, null));
        var afterRemoval = Rac1GoldBoltRendering.detachedFrame(moment, 1, false, null);
        assertNotNull(afterRemoval);
        assertEquals(afterRemoval, Rac1GoldBoltRendering.detachedFrame(moment, 1, true, UUID.randomUUID()));
        var boltVertices = new Vertices();
        var camera = new Vec3(-7, 71, 2);
        var boltPose = new PoseStack();
        Rac1GoldBoltRendering.drawDetachedMesh(moment, afterRemoval, camera, boltPose, type -> boltVertices,
                new ResourceLocation[] {ResourceLocation.withDefaultNamespace("observer_fixture")});
        assertEquals(4, boltVertices.points.size()); // One locally generated triangle, drawn as a quad.
        float[] local = art.pickup(moment.sample().seconds()).positions();
        double cos = Math.cos(moment.scene().yaw());
        double sin = Math.sin(moment.scene().yaw());
        for (int i = 0; i < 3; i++) {
            float x = local[i * 3];
            float z = local[i * 3 + 2];
            var expected = new Vec3(x * cos + z * sin, local[i * 3 + 1], z * cos - x * sin)
                    .add(afterRemoval.origin()).subtract(camera);
            assertEquals(0, expected.distanceTo(boltVertices.points.get(i)), 1e-5);
        }
        assertEquals(boltVertices.points.getFirst(), boltVertices.points.getLast());
        assertTrue(boltPose.clear());
        assertNotEquals(afterRemoval, Rac1GoldBoltRendering.detachedFrame(
                view.moment(155, .5f, false, art, hero), 1, false, null));
        assertNull(view.moment(key.endTick(), 0, false, art, hero));
        System.out.printf("P120 observer draw trace: server age %.1f ticks, player vertices %d, detached vertices %d%n",
                moment.sample().seconds() * 20, observedVertices.points.size(), boltVertices.points.size());
    }

    @Test
    void rejectsWrongActorWorldAndIncarnationAndRetiresOnlyMatchingSessions() {
        var first = new Object();
        var second = new Object();
        var replacement = new Object();
        var stages = new Rac1GoldBoltObservers<>();
        var a = new Key(WORLD, 54, UUID.randomUUID(), UUID.randomUUID(), 100);
        var b = new Key(WORLD, 55, UUID.randomUUID(), UUID.randomUUID(), 101);
        var latest = new Key(WORLD, 54, a.actor(), UUID.randomUUID(), 252);
        stages.start(first, OTHER_WORLD, 54, a.actor(), start(a, 100), 100);
        stages.start(first, WORLD, 53, a.actor(), start(a, 100), 100);
        stages.start(first, WORLD, 54, b.actor(), start(a, 100), 100);
        stages.start(first, WORLD, 54, a.actor(), start(a, 100), a.endTick());
        assertTrue(stages.views().isEmpty());

        stages.start(first, WORLD, 54, a.actor(), start(a, 100), 100);
        stages.start(second, WORLD, 55, b.actor(), start(b, 101), 101);
        assertEquals(2, stages.views().size());
        var accepted = stages.get(54, first);
        stages.start(first, WORLD, 54, a.actor(), start(a, 120), 120);
        assertSame(accepted, stages.get(54, first));
        stages.end(new Key(WORLD, 54, a.actor(), b.incarnation(), 100));
        stages.end(new Key(OTHER_WORLD, 54, a.actor(), a.incarnation(), 100));
        assertSame(accepted, stages.get(54, first));
        stages.end(a); // Abort of one collector leaves the concurrent ceremony in place.
        assertNull(stages.get(54, first));
        assertNotNull(stages.get(55, second));
        stages.tick(actor -> actor != second, 120, true);
        assertTrue(stages.views().isEmpty());

        stages.start(replacement, WORLD, 54, a.actor(), start(latest, 253), 253);
        stages.end(a); // Late end and delayed leave of the old actor cannot touch its replacement.
        stages.remove(54, first);
        assertNull(stages.get(54, first));
        assertNotNull(stages.get(54, replacement));
        stages.remove(54, replacement); // Native untrack; new pairing can resume at the server's age.
        assertTrue(stages.views().isEmpty());
        stages.start(new Object(), WORLD, 54, a.actor(), start(latest, latest.endTick() - 1), 0);
        stages.tick(actor -> true, 0, false); // Paused client clock.
        assertEquals(1, stages.views().size());
        stages.tick(actor -> true, 0, true); // No end packet or updated game time needed for expiry.
        assertTrue(stages.views().isEmpty());
        stages.start(replacement, WORLD, 54, a.actor(), start(latest, 253), 253);
        stages.clear(); // World change or disconnect.
        assertTrue(stages.views().isEmpty());
    }

    private static Start start(Key key, long tick) {
        return new Start(key, SITE, FEET, 40, tick);
    }

    private static List<Vec3> drawPlayer(PlayerModel<?> model, PoseStack poses) {
        var vertices = new Vertices();
        model.renderToBuffer(poses, vertices, 0, 0);
        return vertices.points;
    }

    private static Rac1GoldBoltArt boltArt() throws Exception {
        var mesh = new Rac1SkinnedMesh(new float[] {0, 0, 0, 16, 0, 0, 0, 16, 0},
                new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1}, new float[] {0, 0, 1, 0, 0, 1},
                new int[] {0, 1, 2}, new int[] {0}, new int[9],
                new float[] {1, 0, 0, 1, 0, 0, 1, 0, 0});
        var clip = clip(1, 0);
        var asset = new Rac1AnimatedAsset(1134, "synthetic bolt", mesh, skeleton(1),
                new Rac1Animation[] {clip}, new Rac1Texture[0]);
        var constructor = Rac1GoldBoltArt.class.getDeclaredConstructor(
                Rac1AnimatedAsset.class, Rac1Animation.class, Rac1Animation.class);
        constructor.setAccessible(true);
        return constructor.newInstance(asset, clip, clip);
    }

    private static Rac1GoldBoltHeroRig heroArt() throws Exception {
        var constructor = Rac1GoldBoltHeroRig.class.getDeclaredConstructor(Rac1Skeleton.class, Rac1Animation.class);
        constructor.setAccessible(true);
        return constructor.newInstance(skeleton(111), clip(111, 56));
    }

    private static Rac1Skeleton skeleton(int joints) {
        var parents = new int[joints];
        Arrays.fill(parents, -1);
        var bind = new float[joints * 16];
        for (int i = 0; i < bind.length; i += 16) {
            bind[i] = bind[i + 5] = bind[i + 10] = bind[i + 15] = 1;
        }
        return new Rac1Skeleton(bind, parents, new float[joints * 3]);
    }

    private static Rac1Animation clip(int joints, int movingJoint) {
        var rotations = new float[2 * joints * 4];
        for (int i = 3; i < rotations.length; i += 4) rotations[i] = 1;
        float[] time = {0, 5.6f};
        return new Rac1Animation("synthetic track", time, false, rotations,
                new int[] {1}, new int[] {movingJoint}, new float[] {.5f, .8f, .2f},
                new int[0], new int[0], new float[0], new boolean[0],
                new Rac1SourceTiming(0, new int[] {0, 100}, new int[2], time, new int[] {0, 1}));
    }

    private static final class Vertices implements VertexConsumer {
        final List<Vec3> points = new ArrayList<>();

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            points.add(new Vec3(x, y, z));
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
