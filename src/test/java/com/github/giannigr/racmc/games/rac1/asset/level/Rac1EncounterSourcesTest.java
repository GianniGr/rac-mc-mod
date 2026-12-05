package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.junit.jupiter.api.Test;

class Rac1EncounterSourcesTest {
    private static final SourceNamespace SOURCE = new SourceNamespace(LevelId.rac1(Rac1ArtLevel.NOVALIS), "fixture");
    private static final int PLACEMENTS = 0x90;
    private static final int GROUP = 0x800;
    private static final int FIXUPS = 0x900;
    private static final int PARAMETERS = 0xa00;
    private static final int DATA = 0xb00;
    private static final int FAMILY_PARAMETER_SIZE = 0x264;
    private static final int CONTROLLER = DATA + 7 * FAMILY_PARAMETER_SIZE;
    private static final int CUBOIDS = CONTROLLER + 0x80;
    private static final int[] CLASSES = {572, 865, 865, 866, 866, 866, 866, 790, 301, 302, 303, 746, 746, 737, 730};
    private static final int[] ORDER = {0, 2, 1, 6, 4, 3, 5};

    @Test
    void groupOrderAndControllerLinksAreSeparateStructuralEvidence() throws Exception {
        var data = Rac1Gameplay.decode(fixture(), CLASSES.length);
        var candidate = Rac1EncounterSources.novalisGroup(data, SOURCE);
        assertTrue(candidate.issue().isEmpty());
        assertEquals(List.of(0, 2, 1, 6, 4, 3, 5),
                candidate.members().stream().map(member -> member.member().source().row()).toList());
        assertTrue(candidate.activation().isEmpty(), "NPC activation and checkpoint cuboids cannot supply G22's link");
        var report = Rac1EncounterSources.novalis(data, SOURCE);
        assertEquals(3, report.size());
        assertEquals(Support.UNRESOLVED, report.get(0).support());
        assertTrue(report.get(0).detail().contains("Ordered rows [0, 2, 1, 6, 4, 3, 5]"));
        assertTrue(report.get(1).detail().contains("activation cuboid #0 (transform evidence only)"));
        assertTrue(report.get(1).detail().contains("target 1 MOBY row 8; target 2 MOBY row 9; target 3 MOBY row 10"));
        assertTrue(report.get(1).detail().contains("checkpoint cuboid #1"));
        assertTrue(report.get(1).detail().contains("bridge half 1 MOBY row 11; bridge half 2 MOBY row 12; bridge camera MOBY row 13"));
        assertFalse(report.get(1).detail().contains("g22"));
        assertEquals(Support.UNSUPPORTED, report.get(2).support());
        assertTrue(report.get(2).detail().contains("class 730 has no mission"));
        assertTrue(report.stream().noneMatch(entry -> entry.support() == Support.PLAYABLE));
    }

    @Test
    void absentMalformedUnsupportedAndDisconnectedLinksNeverAdmitAMission() throws Exception {
        var bytes = fixture().putInt(0x60, 0)
                .putInt(CONTROLLER + 0x14, -1).putInt(CONTROLLER + 0x18, 7).putInt(CONTROLLER + 0x1c, 99)
                .putInt(CONTROLLER + 0x34, 8).putInt(CONTROLLER + 0x38, 8);
        var entry = report(bytes).get(1);
        assertEquals(Support.UNRESOLVED, entry.support());
        assertTrue(entry.detail().contains("activation cuboid: MISSING"));
        assertTrue(entry.detail().contains("target 1: AUTHORED_NONE; target 2: disconnected; target 3: malformed"));
        assertTrue(entry.detail().contains("bridge half 1: unsupported class; bridge half 2: disconnected"));
        assertTrue(report(fixture().putInt(0x50, 0)).get(1).detail().contains("target 1: MISSING"));
        assertTrue(report(fixture().putInt(CONTROLLER + 0x10, -2)).get(1).detail().contains("activation cuboid: malformed"));
        assertTrue(report(fixture().putInt(PARAMETERS + 7 * 8 + 4, 0x3c)).get(1).detail().contains("truncated"));
    }

    @Test
    void missingOrInvalidGroupAndUnsupportedFamilyStayVisible() throws Exception {
        var absent = fixture().putInt(0x48, 0);
        assertEquals(Rac1EncounterSources.GroupIssue.ABSENT, candidate(absent).issue().orElseThrow());
        assertTrue(report(absent).getFirst().detail().contains("absent"));
        var disconnected = fixture().putInt(placement(1) + 0x48, 21);
        assertEquals(Rac1EncounterSources.GroupIssue.DISCONNECTED, candidate(disconnected).issue().orElseThrow());
        assertTrue(report(disconnected).getFirst().detail().contains("disconnected"));
        var malformed = fixture().putShort(GROUP + 0x10 + 23 * 4, (short) 0x7fff);
        assertEquals(Rac1EncounterSources.GroupIssue.MALFORMED, candidate(malformed).issue().orElseThrow());
        assertTrue(report(malformed).getFirst().detail().contains("Malformed"));
        var unsupported = fixture().putInt(placement(1) + 0x18, 133);
        assertEquals(Rac1EncounterSources.GroupIssue.PATTERN, candidate(unsupported).issue().orElseThrow());
        assertEquals(Support.UNSUPPORTED, report(unsupported).getFirst().support());
        assertTrue(report(fixture().putInt(DATA + 0x258, 3)).getFirst().detail().contains("RIPPLE_FALL_UNSUPPORTED"));
    }

    @Test
    void capsReportsEvenWithManyControllerRows() throws Exception {
        var bytes = fixture();
        for (int row = 0; row < CLASSES.length; row++) {
            bytes.putInt(placement(row) + 0x18, 730);
        }
        var report = report(bytes);
        assertEquals(10, report.size());
        assertEquals("novalis-encounters/more", report.getLast().scope());
    }

    private static List<Coverage> report(ByteBuffer bytes) throws Exception {
        return Rac1EncounterSources.novalis(Rac1Gameplay.decode(bytes, CLASSES.length), SOURCE);
    }

    private static Rac1EncounterSources.GroupCandidate candidate(ByteBuffer bytes) throws Exception {
        return Rac1EncounterSources.novalisGroup(Rac1Gameplay.decode(bytes, CLASSES.length), SOURCE);
    }

    private static int placement(int row) { return PLACEMENTS + 0x10 + 0x78 * row; }

    private static ByteBuffer fixture() {
        var bytes = ByteBuffer.allocate(CUBOIDS + 0x110).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, PLACEMENTS).putInt(0x48, GROUP).putInt(0x50, FIXUPS)
                .putInt(0x54, PARAMETERS).putInt(0x58, DATA).putInt(0x60, CUBOIDS);
        bytes.putInt(PLACEMENTS, CLASSES.length);
        for (int row = 0; row < CLASSES.length; row++) {
            int pvar = row <= 7 ? row : row == 14 ? 8 : -1;
            bytes.putInt(placement(row), 0x78).putInt(placement(row) + 0x18, CLASSES[row])
                    .putInt(placement(row) + 0x48, row < 7 ? 22 : -1).putInt(placement(row) + 0x58, pvar);
            if (row >= 7) continue;
            int offset = row * FAMILY_PARAMETER_SIZE;
            bytes.putInt(PARAMETERS + row * 8, offset).putInt(PARAMETERS + row * 8 + 4, FAMILY_PARAMETER_SIZE);
            for (int link : new int[]{0x240, 0x244, 0x248, 0x24c, 0x25c, 0x260}) {
                bytes.putInt(DATA + offset + link, -1);
            }
        }
        bytes.putInt(GROUP, 23).putInt(GROUP + 4, ORDER.length * 2);
        for (int group = 0; group < 22; group++) bytes.putInt(GROUP + 0x10 + group * 4, -1);
        for (int slot = 0; slot < ORDER.length; slot++) {
            int marker = slot == ORDER.length - 1 ? 0x8000 : 0;
            bytes.putShort(GROUP + 0x10 + 23 * 4 + slot * 2, (short) (marker | ORDER[slot]));
        }
        bytes.putInt(PARAMETERS + 7 * 8, CONTROLLER - DATA).putInt(PARAMETERS + 7 * 8 + 4, 0x40)
                .putInt(PARAMETERS + 8 * 8, CONTROLLER - DATA + 0x40).putInt(PARAMETERS + 8 * 8 + 4, 0x40);
        int fixup = FIXUPS;
        int row = 8;
        for (int offset : new int[]{0x14, 0x18, 0x1c, 0x34, 0x38, 0x3c}) {
            bytes.putInt(CONTROLLER + offset, row++);
            bytes.putInt(fixup, 7).putInt(fixup + 4, offset);
            fixup += 8;
        }
        bytes.putInt(fixup, -1);
        bytes.putInt(CONTROLLER + 0x30, 1).putInt(CUBOIDS, 2);
        return bytes;
    }
}
