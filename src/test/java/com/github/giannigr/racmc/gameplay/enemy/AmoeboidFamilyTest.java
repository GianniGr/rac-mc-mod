package com.github.giannigr.racmc.gameplay.enemy;

import static com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.AcceptedHit;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Body;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Frame;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.GateCommand;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Parameters;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Size;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Start;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Target;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.Retirement;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class AmoeboidFamilyTest {
    private static final SourceNamespace SOURCE = new SourceNamespace(new LevelId(Game.RAC1, 1), "fixture");
    private static final UUID INSTALLATION = new UUID(0, 1);
    private static final UUID HERO = new UUID(0, 2);
    private static final UUID DECOY = new UUID(0, 3);

    @Test
    void chasesVisibleAttributedTargetsWithinLeashAndReturnsHome() {
        var body = start(Size.LARGE, 0, 3, Start.AWAKE);
        var occluded = new Target(DECOY, new Vec3(0, 0, 0.1), false, true);
        var onAnotherFloor = new Target(DECOY, new Vec3(0, 2, 0), true, true);
        var outsideArena = new Target(DECOY, new Vec3(0, 0, 0.2), true, false);
        var outsideLeash = new Target(DECOY, new Vec3(0, 0, 11), true, true);
        var hero = new Target(HERO, new Vec3(4, 0, 0), true, true);
        var chase = AmoeboidFamily.tick(body, frame(Vec3.ZERO, occluded, outsideArena, onAnotherFloor, outsideLeash, hero));
        assertEquals(new Vec3(0.25, 0, 0), chase.desiredDisplacement());
        assertEquals(ACTIVE, chase.next().phase());
        assertEquals(new Vec3(-0.25, 0, 0),
                AmoeboidFamily.tick(body, frame(new Vec3(11, 0, 0), hero)).desiredDisplacement());
        assertEquals(Vec3.ZERO, AmoeboidFamily.tick(body, frame(Vec3.ZERO, occluded)).desiredDisplacement());
    }

    @Test
    void lungeAttacksOnceAfterCollisionAndRechecksTheLockedTarget() {
        var body = start(Size.MEDIUM, 0, 3, Start.AWAKE);
        var hero = new Target(HERO, new Vec3(1, 0, 0), true, true);
        var windup = AmoeboidFamily.tick(body, frame(Vec3.ZERO, hero)).next();
        assertEquals(WINDUP, windup.phase());
        var charge = AmoeboidFamily.tick(windup, frame(Vec3.ZERO, hero));
        assertEquals(WINDUP, charge.next().phase());
        assertEquals(Vec3.ZERO, charge.desiredDisplacement());
        var lunge = AmoeboidFamily.tick(charge.next(), frame(Vec3.ZERO, hero));
        assertEquals(LUNGING, lunge.next().phase());
        assertEquals(new Vec3(0.75, 0, 0), lunge.desiredDisplacement());
        assertTrue(lunge.strike().isEmpty());
        var movedHero = new Target(HERO, new Vec3(1.75, 0, 0), true, true);
        assertTrue(AmoeboidFamily.tick(lunge.next(), frame(Vec3.ZERO, movedHero)).strike().isEmpty());
        var otherTarget = new Target(DECOY, lunge.desiredDisplacement(), true, true);
        assertTrue(AmoeboidFamily.tick(lunge.next(), frame(lunge.desiredDisplacement(), otherTarget)).strike().isEmpty());
        var strike = AmoeboidFamily.tick(lunge.next(), frame(lunge.desiredDisplacement(), movedHero, otherTarget));
        assertEquals(new AmoeboidFamily.Strike(body.instance(), HERO, 2), strike.strike().orElseThrow());
        assertEquals(RECOVERY, strike.next().phase());
        var recovering = AmoeboidFamily.tick(strike.next(), frame(Vec3.ZERO, hero));
        assertEquals(RECOVERY, recovering.next().phase());
        assertTrue(recovering.strike().isEmpty());
        assertEquals(ACTIVE, AmoeboidFamily.tick(recovering.next(), frame(Vec3.ZERO, hero)).next().phase());
    }

    @Test
    void linkedGateNeedsAKnownCurrentCommandForThisSource() {
        var source = instance(Size.LARGE, 0);
        var old = instance(Size.SMALL, 1);
        var gate = new MemberInstance(old.member(), old.installation(), old.attempt(), old.incarnation() + 1);
        var body = AmoeboidFamily.start(source, tuned(Size.LARGE, 3), Start.AWAKE, Optional.of(gate.member()),
                Vec3.ZERO, 10);
        var hero = new Target(HERO, new Vec3(1, 0, 0), true, true);
        var command = new GateCommand(gate, true);
        var admitted = gateFrame(gate, command, hero);
        var windup = AmoeboidFamily.tick(body, admitted).next();
        assertEquals(WINDUP, windup.phase());
        var continuing = AmoeboidFamily.tick(windup, admitted).next();
        assertEquals(WINDUP, continuing.phase());
        var lunging = AmoeboidFamily.tick(continuing, admitted).next();
        assertEquals(LUNGING, lunging.phase());
        assertTrue(AmoeboidFamily.tick(lunging, admitted).strike().isPresent());

        var stale = gateFrame(gate, new GateCommand(old, true), hero);
        var unavailable = new Frame(Vec3.ZERO, Optional.empty(), Optional.of(command), List.of(hero));
        var missingCommand = new Frame(Vec3.ZERO, Optional.of(gate), Optional.empty(), List.of(hero));
        var disabled = gateFrame(gate, new GateCommand(gate, false), hero);
        var wrongAttempt = new MemberInstance(gate.member(), gate.installation(), 0, gate.incarnation());
        var wrongInstall = new MemberInstance(gate.member(), DECOY, gate.attempt(), gate.incarnation());
        var wrongEvidence = new MemberInstance(new MemberSpec(gate.member().source(), gate.member().classId(), 99),
                gate.installation(), gate.attempt(), gate.incarnation());
        for (var blocked : List.of(stale, unavailable, missingCommand, disabled,
                gateFrame(wrongAttempt, new GateCommand(wrongAttempt, true), hero),
                gateFrame(wrongInstall, new GateCommand(wrongInstall, true), hero),
                gateFrame(wrongEvidence, new GateCommand(wrongEvidence, true), hero),
                gateFrame(source, new GateCommand(source, true), hero))) {
            assertEquals(ACTIVE, AmoeboidFamily.tick(body, blocked).next().phase());
            assertEquals(RECOVERY, AmoeboidFamily.tick(windup, blocked).next().phase());
            assertTrue(AmoeboidFamily.tick(lunging, blocked).strike().isEmpty());
        }
    }

    @Test
    void explicitlyUngatedBodyAcquiresWithoutLinkedAuthorityOrCommand() {
        var hero = new Target(HERO, new Vec3(1, 0, 0), true, true);
        var body = start(Size.LARGE, 0, 3, Start.AWAKE);
        var frame = frame(Vec3.ZERO, hero);
        var windup = AmoeboidFamily.tick(body, frame).next();
        assertEquals(WINDUP, windup.phase());
        assertEquals(WINDUP, AmoeboidFamily.tick(windup, frame).next().phase());
    }

    @Test
    void skipsWrongStatesAndStaleOrDuplicatedSlotsAndNeverGeneratesMissingChildren() {
        var parent = start(Size.LARGE, 0, 3, Start.AWAKE);
        var medium = start(Size.MEDIUM, 3, 5, Start.SPLIT_DORMANT);
        var cuboid = start(Size.MEDIUM, 2, 5, Start.CUBOID_WAIT);
        var small = start(Size.SMALL, 4, 5, Start.SPLIT_DORMANT);
        var staleSlotId = new MemberInstance(medium.instance().member(), INSTALLATION, 0, 2);
        var staleSlot = AmoeboidFamily.start(staleSlotId, medium.parameters(), Start.SPLIT_DORMANT,
                Optional.empty(), Vec3.ZERO, 10);
        var unloaded = start(Size.MEDIUM, 5, 5, Start.SPLIT_DORMANT);
        unloaded = AmoeboidFamily.retire(unloaded, unloaded.instance(), Retirement.UNLOAD).orElseThrow().next();
        var third = start(Size.MEDIUM, 6, 5, Start.SPLIT_DORMANT);
        var fourth = start(Size.MEDIUM, 7, 5, Start.SPLIT_DORMANT);
        var pool = new ArrayList<>(List.of(staleSlot, cuboid, small, medium, unloaded, medium, third, fourth));
        var result = AmoeboidFamily.damage(parent, hit(parent.instance()), pool).orElseThrow();
        pool.clear();
        assertEquals(List.of(medium, third), result.launches().stream().map(AmoeboidFamily.Launch::previous).toList());
        assertThrows(UnsupportedOperationException.class, () -> result.launches().clear());
        for (var launch : result.launches()) {
            assertEquals(2, launch.next().health());
            assertEquals(10, launch.next().range());
            assertEquals(LAUNCHED, launch.next().phase());
            assertTrue(AmoeboidFamily.damage(launch.next(), hit(launch.next().instance()), List.of()).isEmpty());
            assertEquals(launch.next(), AmoeboidFamily.landed(launch.next(), unloaded.instance(), Vec3.ZERO));
        }
        var exhausted = AmoeboidFamily.damage(parent, hit(parent.instance()), List.of(cuboid, unloaded)).orElseThrow();
        assertEquals(Retirement.ACCEPTED_COMBAT, exhausted.parent().event().reason());
        assertTrue(exhausted.launches().isEmpty());
        assertTrue(exhausted.drop().isPresent());
    }

    @Test
    void staleHitsAndAdministrativeEndingsCannotProduceCombatEffects() {
        var parent = start(Size.LARGE, 0, 1, Start.AWAKE);
        var child = start(Size.MEDIUM, 1, 3, Start.SPLIT_DORMANT);
        var stale = new MemberInstance(parent.instance().member(), INSTALLATION, 1, 0);
        assertTrue(AmoeboidFamily.damage(parent, hit(stale), List.of(child)).isEmpty());
        assertTrue(AmoeboidFamily.damage(child, hit(child.instance()), List.of()).isEmpty());
        assertEquals(child, AmoeboidFamily.wakeCuboid(child, child.instance()));
        for (var reason : List.of(Retirement.UNLOAD, Retirement.DESPAWN)) {
            var end = AmoeboidFamily.retire(parent, parent.instance(), reason).orElseThrow();
            assertEquals(reason, end.event().reason());
            assertEquals(Optional.empty(), end.event().attacker());
            assertEquals(RETIRED, end.next().phase());
            assertTrue(AmoeboidFamily.retire(end.next(), parent.instance(), reason).isEmpty());
            assertTrue(AmoeboidFamily.damage(end.next(), hit(parent.instance()), List.of(child)).isEmpty());
        }
        var lethal = AmoeboidFamily.damage(parent, hit(parent.instance()), List.of(child)).orElseThrow();
        assertEquals(Retirement.ACCEPTED_COMBAT, lethal.parent().event().reason());
        assertTrue(lethal.drop().isEmpty());
        assertTrue(lethal.launches().isEmpty());
    }

    private static Body start(Size size, int row, int health, Start start) {
        return AmoeboidFamily.start(instance(size, row), tuned(size, health), start, Optional.empty(), Vec3.ZERO, 10);
    }

    private static Parameters tuned(Size size, int health) {
        return new Parameters(size, health, 0.25, 0.75, 1, 1, 2, 2, 2, 1, 0.5);
    }

    private static MemberInstance instance(Size size, int row) {
        return new MemberInstance(new MemberSpec(SOURCE.placement(row), size.classId(), row + 12), INSTALLATION, 1, 1);
    }

    private static Frame frame(Vec3 position, Target... targets) {
        return new Frame(position, Optional.empty(), Optional.empty(), List.of(targets));
    }

    private static Frame gateFrame(MemberInstance live, GateCommand command, Target target) {
        return new Frame(Vec3.ZERO, Optional.of(live), Optional.of(command), List.of(target));
    }

    private static AcceptedHit hit(MemberInstance victim) {
        return new AcceptedHit(victim, Optional.of(HERO), Vec3.ZERO, Vec3.ZERO, 0);
    }
}
