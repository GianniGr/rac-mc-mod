package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformRoute;
import java.util.List;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

public final class WaterworksStoneFixture {
    private WaterworksStoneFixture() {}

    public static void verifyUnloaded(GameTestHelper test, ServerLevel level) {
        var script = WaterworksStones.script(level);
        test.assertTrue(script != null, "Waterworks stone script missing");
        var first = script.stones().getFirst().home();
        int x = SectionPos.blockToSectionCoord(first.x);
        int z = SectionPos.blockToSectionCoord(first.z);
        test.assertTrue(level.getChunkSource().getChunkNow(x, z) == null, "Stone witness should start unloaded");
        WaterworksStones.get(level).advance(level, script, List.of());
        test.assertTrue(WaterworksStones.nativeTops(level, new AABB(first, first).inflate(1)).isEmpty()
                && level.getChunkSource().getChunkNow(x, z) == null, "Stone pose query loaded its remote chunk");
    }

    public static void verify(GameTestHelper test, ServerLevel level, boolean during) {
        var script = WaterworksStones.script(level);
        var state = WaterworksStones.get(level);
        var first = script.stones().getFirst().home();
        for (var entry : script.stones()) WaterworksSlideFixture.load(level, entry.home());
        var creative = WaterworksSlideFixture.actor(level, GameType.CREATIVE);
        var survival = WaterworksSlideFixture.actor(level, GameType.SURVIVAL);
        WaterworksSlideFixture.land(level, creative, script.trigger().add(-9, 0, 0));
        WaterworksSlideFixture.land(level, survival, script.trigger().add(-10, 0, 0));
        for (int tick = 0; tick < 30; tick++) state.advance(level, script, List.of(creative, survival));
        checkAtRest(test, level, script, 0);

        enterTrigger(test, level, creative, script.trigger());
        enterTrigger(test, level, survival, script.trigger());
        creative.getAbilities().flying = true;
        test.assertTrue(WaterworksStones.atTrigger(survival, script.trigger()), "Survival trigger geometry was rejected");
        test.assertTrue(!WaterworksStones.atTrigger(creative, script.trigger()), "Flight could trigger the stones");
        // Survival alone starts every row. Then Creative can remain in the trigger without resetting its timers.
        state.advance(level, script, List.of(creative, survival));
        creative.getAbilities().flying = false;
        for (int tick = 1; tick <= (during ? 38 : 65); tick++) {
            state.advance(level, script, List.of(creative, survival));
            for (var stone : script.stones()) {
                var view = view(level, stone);
                double drop = stone.home().y - view.getY();
                if (tick <= stone.delayTicks()) test.assertTrue(drop == 0, "Stone left its wait early: " + stone.placement());
                if (tick == stone.delayTicks() + 1) {
                    var area = view.cap().bounds().expandTowards(0, -.1, 0);
                    test.assertTrue(drop > 0, "Stone missed its stagger: " + stone.placement() + " loaded="
                            + (com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport.loadedBlocks(level, area) != null)
                            + ", blocksClear=" + level.noBlockCollision(view, area)
                            + ", entityTracked=" + (level.getEntity(view.getUUID()) == view));
                }
                acceptedTop(level, view);
            }
        }
        if (during) {
            test.assertTrue(view(level, script.stones().getFirst()).getY() == first.y - WaterworksStones.DROP,
                    "Mid-sequence save did not include first completed stone");
            test.assertTrue(view(level, script.stones().getLast()).getY() > script.stones().getLast().home().y - WaterworksStones.DROP,
                    "Mid-sequence save already included the final stone");
        } else {
            checkAtRest(test, level, script, 7);
            board(test, level, creative, script);
            board(test, level, survival, script);
        }
        creative.discard();
        survival.discard();
    }

    public static void reopen(GameTestHelper test, ServerLevel level, boolean during) {
        var script = WaterworksStones.script(level);
        for (var stone : script.stones()) WaterworksSlideFixture.load(level, stone.home());
        var state = WaterworksStones.get(level);
        for (int i = 0; i < 50; i++) state.advance(level, script, List.of());
        checkAtRest(test, level, script, during ? 1 : 7);
        if (during) {
            var actor = WaterworksSlideFixture.actor(level, GameType.CREATIVE);
            enterTrigger(test, level, actor, script.trigger());
            for (int i = 0; i < 65; i++) state.advance(level, script, List.of(actor));
            checkAtRest(test, level, script, 7);
            actor.discard();
        }
    }

    private static void checkAtRest(GameTestHelper test, ServerLevel level, WaterworksStones.Script script, int fallen) {
        for (int i = 0; i < script.stones().size(); i++) {
            var stone = script.stones().get(i);
            double drop = (fallen & 1 << i) == 0 ? 0 : WaterworksStones.DROP;
            test.assertTrue(view(level, stone).position().equals(stone.home().add(0, -drop, 0)),
                    "Wrong durable stone pose for " + stone.placement());
        }
    }

    private static WaterworksStoneEntity view(ServerLevel level, WaterworksStones.Stone stone) {
        return level.getEntitiesOfClass(WaterworksStoneEntity.class, new AABB(stone.home(), stone.home()).inflate(2, 16, 2),
                entity -> entity.placement() == stone.placement()).stream().findFirst().orElseThrow();
    }

    private static TriangleMesh.Placed acceptedTop(ServerLevel level, WaterworksStoneEntity view) {
        return WaterworksStones.nativeTops(level, new AABB(view.position(), view.position()).inflate(2, .1, 2))
                .stream().filter(top -> top.origin().equals(view.position())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing tracked stone top for " + view.placement()));
    }

    private static void enterTrigger(GameTestHelper test, ServerLevel level, ServerPlayer actor, Vec3 trigger) {
        var mesh = LevelTriangleMeshes.get(level).orElseThrow();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                Vec3 probe = trigger.add(x, 0, z);
                var ground = mesh.clip(probe.add(0, 3, 0), probe).orElse(null);
                if (ground == null || ground.normal().y < .8 || probe.distanceToSqr(trigger) >= 56.25) continue;
                WaterworksSlideFixture.land(level, actor, ground.point());
                if (WaterworksStones.atTrigger(actor, trigger)) return;
            }
        }
        test.fail("Could not approach the authored trigger on safe terrain");
    }

    private static void board(GameTestHelper test, ServerLevel level, ServerPlayer actor, WaterworksStones.Script script) {
        TriangleMesh.Placed launchTop = null;
        var down = new Vec3(0, -1e-4, 0);
        for (var stone : script.stones()) {
            var view = view(level, stone);
            launchTop = acceptedTop(level, view);
            WaterworksSlideFixture.land(level, actor, view.position());
            test.assertTrue(actor.onGround() && launchTop.sweep(actor.getBoundingBox(), down)
                            .contact().filter(hit -> hit.normal().y > 0).isPresent(),
                    "Real move did not land on the fallen stone " + stone.placement());
        }
        var firstLift = PlatformRoute.byPlacement(715);
        var liftTop = firstLift.stops().getFirst();
        WaterworksSlideFixture.load(level, liftTop);
        NovalisPlatforms.onLevelTick(new LevelTickEvent.Post(() -> true, level));
        var lift = level.getEntitiesOfClass(NovalisPlatformEntity.class, firstLift.deck(liftTop).inflate(1),
                entity -> entity.route() != null && entity.route().placement() == 715).stream().findFirst().orElseThrow();
        actor.move(MoverType.SELF, new Vec3(WaterworksStones.CAP_HALF + .18, 0, 0));
        test.assertTrue(launchTop != null && actor.onGround() && launchTop.sweep(actor.getBoundingBox(), down)
                        .contact().filter(hit -> hit.normal().y > 0).isPresent(),
                "Stone launch edge had no original top footing");
        // A straight running jump: use the real sprint impulse, with vanilla air drag and forward input.
        actor.setYRot(-90);
        actor.setSprinting(true);
        actor.setDeltaMovement(.28, 0, 0);
        actor.jumpFromGround();
        Vec3 velocity = actor.getDeltaMovement();
        for (int tick = 0; tick < 20; tick++) {
            actor.move(MoverType.SELF, velocity);
            if (actor.onGround()) break;
            velocity = new Vec3(velocity.x * .91 + .026, (velocity.y - .08) * .98, 0);
        }
        test.assertTrue(actor.onGround() && Math.abs(actor.getY() - lift.getY()) < .001
                && actor.getBoundingBox().inflate(0, .001, 0).intersects(lift.getBoundingBox()),
                "Could not board the real class-703 deck from the final stone: " + actor.position());
    }
}
