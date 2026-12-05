package com.github.giannigr.racmc.gameplay.story;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcProgress;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

class ChairmanBridgeActionTest {
    private static final StoryMission MISSION = NovalisNpcProgress.CHAIRMAN;
    private static final UUID FIRST = UUID.randomUUID();
    private static final UUID SECOND = UUID.randomUUID();
    private static final UUID RUN = UUID.randomUUID();
    private static final UUID SECOND_RUN = UUID.randomUUID();
    private static final NovalisCollisionIdentity INSTALLATION = new NovalisCollisionIdentity(
            NovalisExteriorProfile.CHAIRMAN_BRIDGE.version(),
            NovalisExteriorProfile.CHAIRMAN_BRIDGE.digests().iterator().next());

    @Test
    void atomicStorySnapshotHasPersonalReceiptAndOneIndependentWorldAction() {
        var story = new StoryProgress();
        var action = new ChairmanBridgeAction(INSTALLATION, RUN);
        story.complete(Set.of(FIRST), MISSION, RUN, FIRST, action);
        var reopened = StoryProgress.load(story.save(new CompoundTag(), null), null);
        assertEquals(action, reopened.chairmanBridge().orElseThrow());
        assertEquals(RUN, reopened.receipts(FIRST).get(MISSION.id()).run());
        assertTrue(reopened.receipts(SECOND).isEmpty());

        reopened.complete(Set.of(SECOND), MISSION, SECOND_RUN, SECOND,
                new ChairmanBridgeAction(INSTALLATION, SECOND_RUN));
        var savedAgain = StoryProgress.load(reopened.save(new CompoundTag(), null), null);
        assertEquals(action, savedAgain.chairmanBridge().orElseThrow());
        assertEquals(RUN, savedAgain.receipts(FIRST).get(MISSION.id()).run());
        assertEquals(SECOND_RUN, savedAgain.receipts(SECOND).get(MISSION.id()).run());
    }

    @Test
    void legacyReceiptAndNonRecipientNeverBecomeActions() {
        var story = new StoryProgress();
        story.complete(Set.of(FIRST), MISSION, RUN, FIRST, null);
        var reopened = StoryProgress.load(story.save(new CompoundTag(), null), null);
        assertTrue(reopened.chairmanBridge().isEmpty());
        reopened.complete(Set.of(FIRST), MISSION, SECOND_RUN, FIRST,
                new ChairmanBridgeAction(INSTALLATION, SECOND_RUN));
        assertTrue(reopened.chairmanBridge().isEmpty());
        assertEquals(RUN, reopened.receipts(FIRST).get(MISSION.id()).run());

        reopened.complete(Set.of(SECOND), MISSION, SECOND_RUN, FIRST,
                new ChairmanBridgeAction(INSTALLATION, SECOND_RUN));
        assertTrue(reopened.chairmanBridge().isEmpty());
        assertEquals(SECOND_RUN, reopened.receipts(SECOND).get(MISSION.id()).run());
    }

    @Test
    void malformedWorldActionDoesNotAuthorizeOrErasePersonalReceipt() {
        var root = new CompoundTag();
        var malformed = StringTag.valueOf("wrong NBT type");
        root.put(StoryProgress.CHAIRMAN_BRIDGE, malformed);
        var story = StoryProgress.load(root, null);
        assertThrows(IllegalArgumentException.class, () -> story.complete(
                Set.of(FIRST), MISSION, SECOND_RUN, FIRST, new ChairmanBridgeAction(INSTALLATION, RUN)));
        assertTrue(story.receipts(FIRST).isEmpty(), "Mismatched action must fail before mutation");
        story.complete(Set.of(FIRST), MISSION, RUN, FIRST, new ChairmanBridgeAction(INSTALLATION, RUN));
        assertFalse(story.receipts(FIRST).isEmpty());
        assertTrue(story.chairmanBridge().isEmpty());
        assertEquals(malformed, story.save(new CompoundTag(), null).get(StoryProgress.CHAIRMAN_BRIDGE));
    }
}
