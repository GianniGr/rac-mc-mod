package com.github.giannigr.racmc.gameplay.story;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcProgress;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

class ChairmanBridgePhaseTest {
    private static final UUID FIRST = UUID.randomUUID();
    private static final UUID SECOND = UUID.randomUUID();
    private static final NovalisCollisionIdentity INSTALLATION = new NovalisCollisionIdentity(
            NovalisExteriorProfile.CHAIRMAN_BRIDGE.version(),
            NovalisExteriorProfile.CHAIRMAN_BRIDGE.digests().iterator().next());
    private static final ChairmanBridgeAction ACTION = new ChairmanBridgeAction(INSTALLATION, UUID.randomUUID());

    @Test
    void oneSnapshotRestoresPendingAndAtomicallyDeployedWithTheSameActionAndPersonalReceipts() {
        var saved = acceptedSnapshot();
        assertTrue(saved.contains(StoryProgress.CHAIRMAN_BRIDGE));
        assertTrue(saved.contains(StoryProgress.CHAIRMAN_BRIDGE_PHASE));
        var pending = open(saved);
        assertEquals(new ChairmanBridgePhase(ACTION, false), pending.chairmanBridgePhase().orElseThrow());
        var stale = pending.chairmanBridgePhase().orElseThrow();
        var second = new ChairmanBridgeAction(INSTALLATION, UUID.randomUUID());
        pending.complete(Set.of(SECOND), NovalisNpcProgress.CHAIRMAN, second.conversation(), SECOND, second);
        assertFalse(pending.deployChairmanBridge(new ChairmanBridgePhase(second, false)));
        assertEquals(stale, pending.chairmanBridgePhase().orElseThrow());
        assertTrue(pending.deployChairmanBridge(stale));
        assertFalse(pending.deployChairmanBridge(stale));

        var lowered = open(pending.save(new CompoundTag(), null));
        var terminal = lowered.chairmanBridgePhase().orElseThrow();
        assertEquals(new ChairmanBridgePhase(ACTION, true), terminal);
        assertFalse(lowered.deployChairmanBridge(terminal));
        assertEquals(ACTION, lowered.chairmanBridge().orElseThrow());
        assertEquals(ACTION.conversation(), lowered.receipts(FIRST).get(NovalisNpcProgress.CHAIRMAN.id()).run());
        assertEquals(second.conversation(), lowered.receipts(SECOND).get(NovalisNpcProgress.CHAIRMAN.id()).run());
    }

    @Test
    void onlyAPendingLegacyRequestCanBeReconsidered() {
        var saved = acceptedSnapshot();
        var phase = saved.getCompound(StoryProgress.CHAIRMAN_BRIDGE_PHASE);
        phase.remove("receiver");
        phase.remove("deployed");
        for (int ticks : new int[] {20, 40}) {
            phase.putInt("lowered_ticks", ticks);
            assertTrue(open(saved).chairmanBridgePhase().isEmpty());
        }
        phase.putInt("lowered_ticks", 0);
        var pending = open(saved);
        assertTrue(pending.deployChairmanBridge(new ChairmanBridgePhase(ACTION, false)));
        assertTrue(open(pending.save(new CompoundTag(), null)).chairmanBridgePhase().orElseThrow().deployed());
    }

    @Test
    void orphanCannotBecomeAnActionEvenWhenThePersonalReceiptAgrees() {
        var saved = acceptedSnapshot();
        var phase = saved.getCompound(StoryProgress.CHAIRMAN_BRIDGE_PHASE);
        phase.putInt("lowered_ticks", 20);
        saved.remove(StoryProgress.CHAIRMAN_BRIDGE);
        var orphan = open(saved);
        assertTrue(orphan.chairmanBridge().isEmpty());
        assertTrue(orphan.chairmanBridgePhase().isEmpty());
        assertFalse(orphan.deployChairmanBridge(new ChairmanBridgePhase(ACTION, false)));
        assertEquals(ACTION.conversation(), orphan.receipts(FIRST).get(NovalisNpcProgress.CHAIRMAN.id()).run());

        var next = new ChairmanBridgeAction(INSTALLATION, UUID.randomUUID());
        orphan.complete(Set.of(SECOND), NovalisNpcProgress.CHAIRMAN, next.conversation(), SECOND, next);
        assertEquals(next.conversation(), orphan.receipts(SECOND).get(NovalisNpcProgress.CHAIRMAN.id()).run());
        assertTrue(orphan.chairmanBridge().isEmpty());
        assertEquals(phase, orphan.save(new CompoundTag(), null).get(StoryProgress.CHAIRMAN_BRIDGE_PHASE));
    }

    @Test
    void invalidOwnerFingerprintPhaseAndMissingRecordCannotAdvanceOrRepair() {
        var original = acceptedSnapshot();
        var phaseKey = StoryProgress.CHAIRMAN_BRIDGE_PHASE;
        var wrongRun = original.copy();
        wrongRun.getCompound(phaseKey).getCompound("action").putUUID("conversation", UUID.randomUUID());
        var wrongProfile = original.copy();
        wrongProfile.getCompound(phaseKey).getCompound("action").putInt("profile", 3);
        var wrongLevelDigest = original.copy();
        wrongLevelDigest.getCompound(phaseKey).getCompound("action").putString("digest", "a".repeat(64));
        var wrongCollider = original.copy();
        wrongCollider.getCompound(phaseKey).getCompound("action").putString("collider", "b".repeat(64));
        var malformed = original.copy();
        malformed.put(phaseKey, StringTag.valueOf("wrong NBT type"));
        var outOfRange = original.copy();
        outOfRange.getCompound(phaseKey).putByte("deployed", (byte) 2);
        var wrongReceiver = original.copy();
        wrongReceiver.getCompound(phaseKey).putString("receiver", "c".repeat(64));
        var missing = original.copy();
        missing.remove(phaseKey);
        for (var input : java.util.List.of(wrongRun, wrongProfile, wrongLevelDigest, wrongCollider,
                malformed, outOfRange, wrongReceiver, missing)) {
            var invalid = open(input);
            assertEquals(ACTION, invalid.chairmanBridge().orElseThrow());
            assertTrue(invalid.chairmanBridgePhase().isEmpty());
            assertFalse(invalid.deployChairmanBridge(new ChairmanBridgePhase(ACTION, false)));
            assertEquals(input.get(phaseKey), invalid.save(new CompoundTag(), null).get(phaseKey));
        }
    }

    private static CompoundTag acceptedSnapshot() {
        var store = new StoryProgress();
        store.complete(Set.of(FIRST), NovalisNpcProgress.CHAIRMAN, ACTION.conversation(), FIRST, ACTION);
        return store.save(new CompoundTag(), null);
    }

    private static StoryProgress open(CompoundTag snapshot) {
        return StoryProgress.load(snapshot, null);
    }

}
