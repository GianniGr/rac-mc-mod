package com.github.giannigr.racmc.gameplay.trigger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class AuthoredTriggerTest {
    private static final HolderLookup.Provider REGISTRIES = HolderLookup.Provider.create(Stream.empty());
    private static final AuthoredTrigger.Site SOURCE = site("original", "plate");
    private static final AuthoredTrigger.Site LEFT = site("original", "left");
    private static final AuthoredTrigger.Site RIGHT = site("original", "right");

    @Test
    void pairedReceiverIsAnImmutableNonemptyGroupInTheSameLevelAndProfile() {
        var rows = new ArrayList<>(List.of(LEFT, RIGHT));
        var binding = binding(rows);
        rows.clear();
        assertEquals(List.of(LEFT, RIGHT), binding.targets());
        assertThrows(IllegalArgumentException.class, () -> binding(List.of()));
        assertThrows(IllegalArgumentException.class, () -> binding(List.of(LEFT, LEFT)));
        assertThrows(IllegalArgumentException.class, () -> binding(List.of(SOURCE)));
        assertThrows(IllegalArgumentException.class, () -> binding(List.of(LEFT, site("native", "right"))));
        var otherLevel = new AuthoredTrigger.Site(Level.NETHER, RIGHT.profile(), RIGHT.id());
        assertThrows(IllegalArgumentException.class, () -> binding(List.of(LEFT, otherLevel)));
    }

    @Test
    void onlyAcceptedSourcesReopenAndSourceIdsAreScopedByProfile() {
        var latches = TriggerLatches.load(new CompoundTag(), REGISTRIES);
        assertFalse(latches.contains(SOURCE));
        latches.accept(SOURCE);
        assertTrue(latches.isDirty());
        var reopened = TriggerLatches.load(latches.save(new CompoundTag(), REGISTRIES), REGISTRIES);
        assertTrue(reopened.contains(SOURCE));
        assertFalse(reopened.contains(site("native", "plate")));
        assertFalse(reopened.contains(LEFT));
        assertFalse(reopened.isDirty());
    }

    @Test
    void savedPhaseReopensOnlyWithTheSameOrderedReceiverGroup() {
        var latches = TriggerLatches.load(new CompoundTag(), REGISTRIES);
        var pair = List.of(LEFT, RIGHT);
        assertEquals(AuthoredTrigger.UNTRIGGERED, latches.phase(SOURCE, pair));
        latches.acceptPhase(SOURCE, pair, 15);
        var reopened = TriggerLatches.load(latches.save(new CompoundTag(), REGISTRIES), REGISTRIES);
        assertEquals(15, reopened.phase(SOURCE, pair));
        assertEquals(AuthoredTrigger.INCOMPATIBLE_PHASE, reopened.phase(SOURCE, List.of(RIGHT, LEFT)));
        assertEquals(AuthoredTrigger.INCOMPATIBLE_PHASE, reopened.phase(SOURCE, List.of(LEFT)));
        assertEquals(AuthoredTrigger.UNTRIGGERED, reopened.phase(site("native", "plate"), pair));
    }

    @Test
    void aLegacyBooleanCannotReplayAPlateOrInventItsPhysicalPhase() {
        var latches = TriggerLatches.load(new CompoundTag(), REGISTRIES);
        latches.accept(SOURCE);
        var reopened = TriggerLatches.load(latches.save(new CompoundTag(), REGISTRIES), REGISTRIES);
        assertTrue(reopened.hasRecord(SOURCE));
        assertEquals(AuthoredTrigger.INCOMPATIBLE_PHASE, reopened.phase(SOURCE, List.of(LEFT, RIGHT)));
    }

    private static AuthoredTrigger.Site site(String profile, String id) {
        return new AuthoredTrigger.Site(Level.OVERWORLD, ResourceLocation.fromNamespaceAndPath("racmc", profile),
                ResourceLocation.fromNamespaceAndPath("racmc", id));
    }

    private static AuthoredTrigger<Action> binding(List<AuthoredTrigger.Site> targets) {
        return new AuthoredTrigger<>(SOURCE, new AuthoredGroundedInput(player -> false, player -> true),
                level -> false, targets, Action.OPEN, (level, player, rows, action) -> false,
                AuthoredTrigger.Reset.PERSISTENT_LATCH);
    }

    private enum Action { OPEN }
}
