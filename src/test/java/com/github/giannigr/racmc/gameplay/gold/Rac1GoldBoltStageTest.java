package com.github.giannigr.racmc.gameplay.gold;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldBoltSites;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltStageTest {
    @Test
    void fixedWindowIncludesLastFinishingBeatAndRecoveryNeverContinuesProtection() {
        int start = 10_000;
        var window = new Rac1GoldBoltStage.Window(start);
        assertFalse(window.active(start - 1));
        for (int tick = start; tick <= start + 132; tick++) {
            assertTrue(window.active(tick));
            assertFalse(window.canRestart(tick));
        }
        for (int tick = start + 133; tick <= start + 152; tick++) {
            assertFalse(window.active(tick));
            assertFalse(window.canRestart(tick));
        }
        assertFalse(window.active(start + 153));
        assertTrue(window.canRestart(start + 153));
    }

    @Test
    void elapsedTimingHandlesTheNativeCounterWrap() {
        int start = Integer.MAX_VALUE - 30;
        var window = new Rac1GoldBoltStage.Window(start);
        assertTrue(window.active(start + 132));
        assertFalse(window.active(start + 133));
        assertTrue(window.canRestart(start + 153));
    }

    @Test
    void walkingCanStageButFastVerticalOrNonfiniteMotionCannot() {
        assertTrue(Rac1GoldBoltStage.stableMotion(new Vec3(.22, -.0784, 0), 180));
        assertFalse(Rac1GoldBoltStage.stableMotion(new Vec3(0, .42, 0), 0));
        assertFalse(Rac1GoldBoltStage.stableMotion(new Vec3(2, 0, 0), 0));
        assertFalse(Rac1GoldBoltStage.stableMotion(new Vec3(Double.NaN, 0, 0), 0));
        assertFalse(Rac1GoldBoltStage.stableMotion(Vec3.ZERO, Float.NaN));
    }

    @Test
    void cavePickupCanStageOnOriginalFloorWithoutNativeSupport() {
        var site = NovalisGoldBoltSites.SITES.getFirst();
        assertEquals(958, site.row());
        // Synthetic triangle at the documented cave floor height. No disc, native blocks or gameplay.
        var feet = new Vec3(site.pickupPoint().x, 62.726563, site.pickupPoint().z);
        var body = new AABB(feet.add(-.3, 0, -.3), feet.add(.3, 1.8, .3));
        var floor = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                feet.add(-2, 0, -2), feet.add(0, 0, 2), feet.add(2, 0, -2))));
        assertTrue(Rac1GoldBoltPlacement.inRange(site.pickupPoint(), feet));
        assertFalse(floor.overlaps(site.clearance()));
        assertTrue(floor.clip(feet.add(0, 1.62, 0), site.pickupPoint()).isEmpty());
        var query = new MovingTriangleViews.Query(true, floor);
        assertTrue(Rac1GoldBoltStage.supportedByAuthoredMesh(query, body));
        assertFalse(Rac1GoldBoltStage.supportedByAuthoredMesh(query, body.move(0, .01, 0)));
        assertFalse(Rac1GoldBoltStage.supportedByAuthoredMesh(new MovingTriangleViews.Query(false, null), body));
    }

    @Test
    void packetKeepsNativeLookAndGroundStateWithoutApplyingRequestedTranslation() {
        var feet = new Vec3(4.5, 65, -19.5);
        var packet = new ServerboundMovePlayerPacket.PosRot(12, 88, -100, 19, -62, false);
        var owned = Rac1GoldBoltStage.pinPosition(packet, feet, 1, 2);
        assertEquals(feet.x, owned.getX(0));
        assertEquals(feet.y, owned.getY(0));
        assertEquals(feet.z, owned.getZ(0));
        assertEquals(19, owned.getYRot(0));
        assertEquals(-62, owned.getXRot(0));
        assertTrue(owned.isOnGround());

        var positionOnly = new ServerboundMovePlayerPacket.Pos(12, 88, -100, false);
        var currentView = Rac1GoldBoltStage.pinPosition(positionOnly, feet, 1, 2);
        assertEquals(1, currentView.getYRot(0));
        assertEquals(2, currentView.getXRot(0));
    }

    @Test
    void varyingMovementAndGroundClaimsKeepAcceptedFeetForEveryProtectedTick() {
        var feet = new Vec3(0, 65.5, -19.5);
        int start = 40;
        var window = new Rac1GoldBoltStage.Window(start);
        for (int tick = start; tick < start + Rac1GoldBoltNetwork.STAGE_TICKS; tick++) {
            assertTrue(window.active(tick));
            var raw = new ServerboundMovePlayerPacket.PosRot(tick * .1, 66, -22,
                    tick, -13, tick % 2 == 0);
            var pinned = Rac1GoldBoltStage.pinPosition(raw, feet, 0, 0);
            assertTrue(Rac1GoldBoltStage.atAnchor(
                    new Vec3(pinned.getX(0), pinned.getY(0), pinned.getZ(0)), feet));
            assertTrue(pinned.isOnGround());
            assertEquals(tick, pinned.getYRot(0));
            assertEquals(-13, pinned.getXRot(0));
        }
        assertTrue(Rac1GoldBoltStage.atAnchor(new Vec3(-0.0, feet.y, feet.z), feet));
        assertFalse(Rac1GoldBoltStage.atAnchor(feet.add(0, 0, 0.005), feet));
        assertFalse(window.active(start + 133)); // native movement and placement can proceed
        assertFalse(window.canRestart(start + 133)); // Gold collection still waits
        assertTrue(window.canRestart(start + 153));
    }

    @Test
    void nativePlacementUsesActiveGuardAndPhysicsUsesSeparateServerMoveHook() throws Exception {
        var root = Path.of(System.getProperty("racmc.projectDir"));
        var source = root.resolve("src/main/java/com/github/giannigr/racmc/gameplay/gold/mixin");
        var gameMode = Files.readString(source.resolve("GoldBoltGameModeMixin.java"));
        var gameModePlacement = gameMode.substring(gameMode.indexOf("@Inject(method = \"useItemOn\""));
        assertTrue(gameModePlacement.contains("if (Rac1GoldBoltStage.blocks(actor))"));
        assertFalse(gameModePlacement.contains("defersPickup"));
        var entityMove = Files.readString(source.resolve("GoldBoltEntityMoveMixin.java"));
        assertTrue(entityMove.contains("@Mixin(Entity.class)"));
        assertTrue(entityMove.contains("instanceof ServerPlayer player"));
        assertTrue(entityMove.contains("Rac1GoldBoltStage.blocks(player)"));
        var mixins = Files.readString(root.resolve("src/main/resources/racmc.gold-bolt.mixins.json"));
        assertTrue(mixins.contains("\"GoldBoltEntityMoveMixin\""));
    }
}
