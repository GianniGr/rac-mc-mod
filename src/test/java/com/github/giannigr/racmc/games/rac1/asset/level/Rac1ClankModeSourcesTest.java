package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.character.ClankGadgetbotDispatch;
import com.github.giannigr.racmc.gameplay.character.ClankGadgetbotDispatch.Dispatch;
import com.github.giannigr.racmc.gameplay.character.ClankGadgetbotDispatch.Instance;
import com.github.giannigr.racmc.gameplay.character.ClankGadgetbotDispatch.Loaded;
import com.github.giannigr.racmc.gameplay.character.ClankGadgetbotDispatch.Merge;
import com.github.giannigr.racmc.gameplay.character.ClankGadgetbotDispatch.Scope;
import com.github.giannigr.racmc.gameplay.character.ClankModeBoundary;
import com.github.giannigr.racmc.gameplay.character.ClankModeBoundary.Action;
import com.github.giannigr.racmc.gameplay.character.ClankModeBoundary.Body;
import com.github.giannigr.racmc.gameplay.character.ClankModeBoundary.Command;
import com.github.giannigr.racmc.gameplay.character.ClankModeBoundary.ReceiverOrder;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources.Section;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources.StationGroup;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class Rac1ClankModeSourcesTest {
    private static final int PLACEMENTS = 0xa0;
    private static final int GROUPS = 0x600;
    private static final int FIXUPS = 0x620;
    private static final int PVAR_TABLE = 0x680;
    private static final int SECTION = 0x6a0;
    private static final int BOT = SECTION + 0x20;
    private static final int PAD = BOT + 0x310;
    private static final int CUBOIDS = 0xa00;
    private static final int ORXON = 10;

    @Test
    void orxonDecodesBodyPosesAndOptionalCheckpointPair() throws Exception {
        var section = source(graph(0), ORXON).section(0);
        assertEquals(22, section.controller().classId());
        assertEquals(87, section.clankBody().classId());
        assertEquals(1, section.clankBody().row());
        assertEquals(0, section.ratchetReturn().cuboidIndex());
        assertEquals(1, section.firstClank().cuboidIndex());
        assertEquals(2, section.alternateClank().cuboidIndex());
        var checkpoints = section.checkpoints().orElseThrow();
        assertEquals(3, checkpoints.first().row());
        assertEquals(6, checkpoints.alternate().row());

        assertTrue(source(graph(0).putInt(SECTION + 0x1c, -1), ORXON).section(0).checkpoints().isEmpty());
        assertTrue(source(graph(0).putInt(placementField(6, 0x18), 601), ORXON)
                .section(0).checkpoints().isEmpty());
        assertThrows(AssetFormatException.class, () -> source(graph(0), 6).section(0));
        assertThrows(AssetFormatException.class, () -> source(graph(0), ORXON).section(2));
        assertThrows(AssetFormatException.class,
                () -> source(graph(0).putInt(placementField(1, 0x18), 601), ORXON).section(0));
        assertThrows(AssetFormatException.class, () -> source(graph(0).putInt(FIXUPS + 4, 4), ORXON).section(0));
        assertThrows(AssetFormatException.class, () -> source(graph(0).putInt(SECTION, -1), ORXON).section(0));
    }

    @Test
    void entryAndReturnChooseAuthoredPosesAndDistinguishEquipmentVisitBodyAndRestore() throws Exception {
        var a = source(graph(0), ORXON).section(0);
        var b = source(graph(1), ORXON).section(0);
        assertPose(a, 5, false, Action.ENTER_CLANK, 10, 0.25f);
        assertPose(a, 7, true, Action.ENTER_CLANK, 30, 0.5f);
        assertPose(b, 0, false, Action.ENTER_CLANK, 14, 1.25f);
        assertPose(b, 0, true, Action.ENTER_CLANK, 34, 1.5f);

        var back = ClankModeBoundary.relocation(a, id -> id == 6, true, true, Body.CLANK, Optional.empty());
        assertEquals(Action.RETURN_TO_RATCHET, back.action());
        assertEquals(new Point(20, 42, 3), back.destination().orElseThrow().centre());
        assertEquals(Action.ALREADY_RATCHET, ClankModeBoundary.relocation(
                a, id -> id == 6, false, true, Body.RATCHET, Optional.empty()).action());
        assertEquals(Action.ALREADY_CLANK, ClankModeBoundary.relocation(
                a, id -> false, false, true, Body.CLANK, Optional.empty()).action());
        assertEquals(Action.ENTER_CLANK, ClankModeBoundary.relocation(
                a, id -> false, false, false, Body.CLANK, Optional.empty()).action());
        for (boolean hasMask : new boolean[] {false, true}) {
            var restore = ClankModeBoundary.relocation(a, id -> hasMask, false, true,
                    Body.RATCHET, Optional.of(Body.CLANK));
            assertEquals(Action.RESTORE_PENDING, restore.action());
            assertTrue(restore.destination().isEmpty());
        }
        assertEquals(Action.COMPETING_BODY, ClankModeBoundary.relocation(
                a, id -> false, false, false, Body.OTHER, Optional.empty()).action());
    }

    @Test
    void invalidSelectedPoseNeverFallsBackOrRelocates() throws Exception {
        var noAlternate = source(graph(0).putInt(SECTION + 0x14, -1), ORXON).section(0);
        assertPose(noAlternate, 0, false, Action.INVALID_POSE, 0, 0);
        assertPose(noAlternate, 0, true, Action.INVALID_POSE, 0, 0);
        var malformedAlternate = source(graph(0).putInt(SECTION + 0x14, 97), ORXON).section(0);
        assertPose(malformedAlternate, 0, false, Action.ENTER_CLANK, 10, 0.25f);
        assertPose(malformedAlternate, 0, true, Action.INVALID_POSE, 0, 0);
        var badFirst = source(graph(0).putFloat(cuboidField(1, 0x30), Float.NaN), ORXON).section(0);
        assertPose(badFirst, 0, false, Action.INVALID_POSE, 0, 0);
        assertPose(badFirst, 0, true, Action.ENTER_CLANK, 30, 0.5f);
        var absentFirst = source(graph(0).putInt(SECTION + 8, -1), ORXON).section(0);
        assertPose(absentFirst, 0, true, Action.INVALID_POSE, 0, 0);
        var badReturn = source(graph(0).putInt(SECTION + 4, 97), ORXON).section(0);
        var decision = ClankModeBoundary.relocation(badReturn, id -> id == 6, false, true,
                Body.CLANK, Optional.empty());
        assertEquals(Action.INVALID_POSE, decision.action());
        assertTrue(decision.destination().isEmpty());
        assertPose(badReturn, 0, false, Action.ENTER_CLANK, 10, 0.25f);
    }

    @Test
    void readsSearchGroupAsGroupAndPadSlotsThroughFixups() throws Exception {
        var source = source(graph(0), ORXON);
        var bot = source.gadgetbot(2);
        var group = assertInstanceOf(StationGroup.class, bot.stationSearch());
        assertEquals(1, group.index()); // MOBY row 1 is Clank, not the group or a station.
        assertEquals(List.of(4, 9), group.orderedMembers().stream().map(Moby::row).toList());
        assertSame(Rac1ClankModeSources.RunList.INSTANCE,
                source(graph(0).putInt(BOT + 0x30c, -1), 6).gadgetbot(2).stationSearch());
        assertThrows(AssetFormatException.class,
                () -> source(graph(0).putInt(BOT + 0x30c, 5), ORXON).gadgetbot(2));
        assertThrows(AssetFormatException.class, () -> source(graph(0), 5).gadgetbot(2));

        var pad = source.pad(4);
        assertEquals(List.of(5, 10, -1, 9), pad.targetSlots().stream()
                .map(slot -> slot.map(Moby::row).orElse(-1)).toList());
        assertEquals(1, pad.required());
        assertEquals(91, pad.remainingWord());
        assertThrows(AssetFormatException.class, () -> source(graph(0).putInt(FIXUPS + 6 * 8 + 4, 0x10), ORXON)
                .pad(4));
        assertThrows(AssetFormatException.class, () -> source(graph(0).putInt(PVAR_TABLE + 20, 0x14), ORXON).pad(4));
    }

    @Test
    void receiverDistinguishesFourCommandsAndStrictSourceSpaceBounds() {
        var origin = new Point(0, 0, 0);
        var inside = new Point(15.99f, 0, 1.49f);
        for (int state = 2; state <= 7; state++) {
            assertEquals(new ReceiverOrder(Command.FOLLOW, 3, state != 3),
                    ClankModeBoundary.receive(1, state, origin, inside).orElseThrow());
            assertEquals(new ReceiverOrder(Command.WAIT, 4, false),
                    ClankModeBoundary.receive(2, state, origin, inside).orElseThrow());
            assertEquals(new ReceiverOrder(Command.ATTACK, 5, state != 5),
                    ClankModeBoundary.receive(3, state, origin, inside).orElseThrow());
            assertEquals(new ReceiverOrder(Command.SEEK_PAD, 7, true),
                    ClankModeBoundary.receive(4, state, origin, inside).orElseThrow());
        }
        for (int state : new int[] {0, 1, 8, 9, 255}) {
            assertTrue(ClankModeBoundary.receive(4, state, origin, inside).isEmpty());
        }
        for (var outside : List.of(new Point(16, 0, 0), new Point(12, 12, 0),
                new Point(0, 0, 1.5f), new Point(0, 0, -1.5f), new Point(0, 0, Float.NaN))) {
            assertTrue(ClankModeBoundary.receive(4, 2, origin, outside).isEmpty());
        }
        assertTrue(ClankModeBoundary.receive(0, 2, origin, inside).isEmpty());
        assertTrue(ClankModeBoundary.receive(5, 2, origin, inside).isEmpty());
    }

    @Test
    void exactSelectedGraphAndArrivalGateTheCountAndOnlyOneTargetTransition() throws Exception {
        var first = new Witness(0);
        var other = new Witness(1);
        assertNotEquals(first.scope.group(), other.scope.group());
        assertEquals(first.scope.group().index(), other.scope.group().index());
        assertEquals(first.pad.placement(), other.pad.placement());
        assertEquals(5, first.gate.placement().row());
        assertEquals(7, other.gate.placement().row());
        assertFalse(first.dispatch.admit(other.scope)); // The install, owner, attempt and group index overlap.
        first.observe(other.scope, true, Body.CLANK, false, 4, 1, 1, first.gate, null);
        assertFalse(first.dispatch.admit(first.scope));
        first.ready();
        assertTrue(first.dispatch.admit(first.scope));
        assertTrue(other.dispatch.admit(other.scope));
        assertEquals(1, first.dispatch.remaining());
        assertEquals(3, other.dispatch.remaining());

        var seek = first.dispatch.dispatch(first.scope).orElseThrow();
        var otherSeek = other.dispatch.dispatch(other.scope).orElseThrow();
        assertEquals(Command.SEEK_PAD, seek.order().command());
        assertEquals(first.pad, seek.pad());
        assertEquals(first.bot, seek.bot());
        assertTrue(first.dispatch.dispatch(first.scope).isEmpty());
        assertTrue(first.dispatch.acceptArrival(first.scope, seek).isEmpty()); // Seek alone.
        first.observe(first.scope, true, Body.CLANK, false, 8, 1, 1, first.gate, null);
        assertTrue(first.dispatch.acceptArrival(first.scope, seek).isEmpty()); // State 8 alone.
        first.arrived(otherSeek, first.pad);
        assertTrue(first.dispatch.acceptArrival(first.scope, seek).isEmpty());
        first.arrived(seek, other.pad); // The same row and incarnation in a different graph.
        assertTrue(first.dispatch.acceptArrival(first.scope, seek).isEmpty());
        first.arrived(seek, new Instance(first.source, first.pad.placement(), 2));
        assertTrue(first.dispatch.acceptArrival(first.scope, seek).isEmpty());
        assertEquals(1, first.dispatch.remaining());
        first.arrived(seek, first.pad);
        var accepted = first.dispatch.acceptArrival(first.scope, seek).orElseThrow();
        assertSame(seek, accepted.dispatch());
        assertEquals(0, accepted.remaining());
        var transition = accepted.gate().orElseThrow();
        assertEquals(new ClankGadgetbotDispatch.GateTransition(first.gate, 1, 2), transition);
        assertEquals(first.loaded.targetState(), transition.fromState());
        first.observe(first.scope, true, Body.CLANK, false, 8, 1, transition.toState(), first.gate,
                new Merge(seek, first.pad));
        assertTrue(first.dispatch.acceptArrival(first.scope, seek).isEmpty());
        assertEquals(2, first.loaded.targetState());
        assertEquals(0, first.dispatch.remaining());
        first.ready();
        assertFalse(first.dispatch.admit(first.scope));
        assertTrue(first.dispatch.dispatch(first.scope).isEmpty());

        other.arrived(otherSeek, other.pad);
        var partial = other.dispatch.acceptArrival(other.scope, otherSeek).orElseThrow();
        assertEquals(2, partial.remaining());
        assertTrue(partial.gate().isEmpty());
        assertTrue(other.dispatch.acceptArrival(other.scope, otherSeek).isEmpty());
    }

    @Test
    void admissionCompetingOwnerUnloadAndResetRejectStaleDispatch() throws Exception {
        var witness = new Witness(0);
        var scope = witness.scope;
        var dispatch = witness.dispatch;
        var competing = new Scope(scope.group(), scope.installation(), scope.attempt(), new UUID(0, 99));
        witness.observe(scope, false, Body.CLANK, false, 4, 1, 1, witness.gate, null);
        assertFalse(dispatch.admit(scope));
        witness.observe(scope, true, Body.RATCHET, false, 4, 1, 1, witness.gate, null);
        assertFalse(dispatch.admit(scope));
        witness.observe(scope, true, Body.CLANK, true, 4, 1, 1, witness.gate, null);
        assertFalse(dispatch.admit(scope));
        var wrongInstallation = new Scope(scope.group(), new UUID(0, 98), scope.attempt(), scope.owner());
        witness.observe(wrongInstallation, true, Body.CLANK, false, 4, 1, 1, witness.gate, null);
        assertFalse(dispatch.admit(wrongInstallation));
        witness.ready();
        assertTrue(dispatch.admit(scope));
        witness.observe(competing, true, Body.CLANK, false, 4, 1, 1, witness.gate, null);
        assertTrue(dispatch.dispatch(scope).isEmpty());
        assertTrue(dispatch.dispatch(competing).isEmpty());
        assertFalse(dispatch.admit(competing));
        assertFalse(dispatch.retire(competing));
        witness.ready();
        var seek = dispatch.dispatch(scope).orElseThrow();
        witness.observe(scope, true, Body.CLANK, false, 8, 1, 1,
                new Instance(witness.source, witness.gate.placement(), 2), new Merge(seek, witness.pad));
        assertTrue(dispatch.acceptArrival(scope, seek).isEmpty());
        witness.observe(competing, true, Body.CLANK, false, 8, 1, 1, witness.gate, new Merge(seek, witness.pad));
        assertTrue(dispatch.acceptArrival(scope, seek).isEmpty());

        witness.loaded = null;
        assertTrue(dispatch.acceptArrival(scope, seek).isEmpty());
        assertTrue(dispatch.retire(scope));
        assertEquals(1, dispatch.remaining());
        witness.ready();
        assertFalse(dispatch.admit(scope));
        var reset = new Scope(scope.group(), scope.installation(), scope.attempt() + 1, scope.owner());
        witness.observe(reset, true, Body.CLANK, false, 4, 1, 2, witness.gate, null);
        assertTrue(dispatch.admit(reset));
        var retry = dispatch.dispatch(reset).orElseThrow();
        witness.observe(reset, true, Body.CLANK, false, 8, 1, 2, witness.gate, new Merge(seek, witness.pad));
        assertTrue(dispatch.acceptArrival(reset, seek).isEmpty());
        assertTrue(dispatch.acceptArrival(reset, retry).isEmpty());
        witness.observe(reset, true, Body.CLANK, false, 8, 1, 2, witness.gate, new Merge(retry, witness.pad));
        var accepted = dispatch.acceptArrival(reset, retry).orElseThrow();
        assertEquals(0, accepted.remaining());
        assertTrue(accepted.gate().isEmpty()); // 0x404 already in state 2.
    }

    @Test
    void unsupportedTargetsAndPadsOutsideTheSelectedGroupCannotBecomeWitnesses() throws Exception {
        var source = source(graph(0), ORXON);
        assertThrows(IllegalArgumentException.class, () -> new ClankGadgetbotDispatch(
                source.gadgetbot(2), source.pad(4), 1, new UUID(0, 1), Optional::empty)); // 0x542
        assertThrows(IllegalArgumentException.class, () -> new ClankGadgetbotDispatch(
                source.gadgetbot(2), source.pad(8), 0, new UUID(0, 1), Optional::empty));
    }

    private static void assertPose(Section section, int ownedItem, boolean done, Action action, float x, float yaw) {
        var decision = ClankModeBoundary.relocation(section, id -> id == ownedItem, done, false,
                Body.RATCHET, Optional.empty());
        assertEquals(action, decision.action());
        if (action == Action.ENTER_CLANK) {
            var destination = decision.destination().orElseThrow();
            assertEquals(x, destination.centre().x());
            assertEquals(yaw, destination.rotation().z());
        } else {
            assertTrue(decision.destination().isEmpty());
        }
    }

    private static Rac1ClankModeSources source(ByteBuffer bytes, int level) throws AssetFormatException {
        return new Rac1ClankModeSources(level, Rac1Gameplay.decode(bytes, 11));
    }

    private static ByteBuffer graph(int variant) {
        var bytes = ByteBuffer.allocate(0xb90).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, PLACEMENTS - 0x10).putInt(0x48, GROUPS).putInt(0x50, FIXUPS)
                .putInt(0x54, PVAR_TABLE).putInt(0x58, SECTION).putInt(0x60, CUBOIDS);
        int[] classes = {22, 87, 857, 805, 1302, 0x404, 805, 0x404, 1302, 0x3f7, 0x542};
        bytes.putInt(PLACEMENTS - 0x10, classes.length);
        for (int row = 0; row < classes.length; row++) {
            bytes.putInt(placementField(row, 0), 0x78).putInt(placementField(row, 0x18), classes[row])
                    .putFloat(placementField(row, 0x1c), 1)
                    .putInt(placementField(row, 0x48), -1).putInt(placementField(row, 0x58), -1);
        }
        bytes.putInt(placementField(0, 0x58), 0).putInt(placementField(2, 0x58), 1)
                .putInt(placementField(4, 0x58), 2).putInt(placementField(8, 0x58), 2)
                .putFloat(placementField(2, 0x30), 10 + 2 * variant)
                .putInt(placementField(4, 0x48), 1).putInt(placementField(9, 0x48), 1)
                .putInt(placementField(8, 0x48), 0).putInt(placementField(10, 0x48), 0);
        bytes.putInt(GROUPS, 2).putInt(GROUPS + 4, 8)
                .putInt(GROUPS + 0x10, 0).putInt(GROUPS + 0x14, 4)
                .putShort(GROUPS + 0x18, (short) 8).putShort(GROUPS + 0x1a, (short) 0x800a)
                .putShort(GROUPS + 0x1c, (short) 4).putShort(GROUPS + 0x1e, (short) 0x8009);
        int[] fixupFields = {0, 0x18, 0x1c, 0, 4, 8, 0xc};
        for (int i = 0; i < fixupFields.length; i++) {
            bytes.putInt(FIXUPS + i * 8, i < 3 ? 0 : 2).putInt(FIXUPS + i * 8 + 4, fixupFields[i]);
        }
        bytes.putInt(FIXUPS + fixupFields.length * 8, -1);
        bytes.putInt(PVAR_TABLE + 4, 0x20)
                .putInt(PVAR_TABLE + 8, BOT - SECTION).putInt(PVAR_TABLE + 12, 0x310)
                .putInt(PVAR_TABLE + 16, PAD - SECTION).putInt(PVAR_TABLE + 20, 0x18);
        bytes.putInt(SECTION, 1).putInt(SECTION + 4, 0).putInt(SECTION + 8, 1)
                .putInt(SECTION + 0x14, 2).putInt(SECTION + 0x18, 3).putInt(SECTION + 0x1c, 6);
        bytes.putInt(BOT + 0x30c, 1);
        bytes.putInt(PAD, 5 + 2 * variant).putInt(PAD + 4, 10).putInt(PAD + 8, -1).putInt(PAD + 12, 9)
                .putInt(PAD + 0x10, 1 + 2 * variant).putInt(PAD + 0x14, 91 + variant);
        bytes.putInt(CUBOIDS, 3);
        float[] x = {20, 10, 30};
        for (int i = 0; i < x.length; i++) {
            bytes.putFloat(cuboidField(i, 0x30), x[i] + 4 * variant)
                    .putFloat(cuboidField(i, 0x34), 42).putFloat(cuboidField(i, 0x38), 3)
                    .putFloat(cuboidField(i, 0x78), i * 0.25f + variant);
        }
        return bytes;
    }

    private static int placementField(int row, int field) { return PLACEMENTS + row * 0x78 + field; }
    private static int cuboidField(int row, int field) { return CUBOIDS + 0x10 + row * 0x80 + field; }

    private static final class Witness {
        final Rac1ClankModeSources source;
        final Scope scope;
        final Instance bot;
        final Instance pad;
        final Instance gate;
        final ClankGadgetbotDispatch dispatch;
        Loaded loaded;

        Witness(int variant) throws Exception {
            source = source(graph(variant), ORXON);
            var authoredBot = source.gadgetbot(2);
            var authoredPad = source.pad(4);
            scope = new Scope((StationGroup) authoredBot.stationSearch(), new UUID(0, 1), 4, new UUID(0, 2));
            bot = new Instance(source, authoredBot.placement(), 1);
            pad = new Instance(source, authoredPad.placement(), 1);
            gate = new Instance(source, authoredPad.targetSlots().getFirst().orElseThrow(), 1);
            dispatch = new ClankGadgetbotDispatch(authoredBot, authoredPad, 0, scope.installation(),
                    () -> Optional.ofNullable(loaded));
            ready();
        }

        void ready() {
            observe(scope, true, Body.CLANK, false, 4, 1, 1, gate, null);
        }

        void arrived(Dispatch seek, Instance destination) {
            observe(scope, true, Body.CLANK, false, 8, 1, 1, gate, new Merge(seek, destination));
        }

        void observe(Scope scope, boolean admitted, Body body, boolean restoring, int botState, int padState,
                     int gateState, Instance gate, Merge merge) {
            loaded = new Loaded(scope, admitted, body, restoring, new Point(11, 0, 0), bot, botState,
                    bot.placement().pivot(), pad, padState, gate, gateState, Optional.ofNullable(merge));
        }
    }
}
