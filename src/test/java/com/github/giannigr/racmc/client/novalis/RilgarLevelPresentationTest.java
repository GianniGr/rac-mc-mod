package com.github.giannigr.racmc.client.novalis;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.ClassKey;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.SceneryKind;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Transform;
import java.util.List;
import org.junit.jupiter.api.Test;

class RilgarLevelPresentationTest {
    @Test
    void excludesEveryDoorPartEvenWhenOnlyOnePartIsPresent() {
        var hooks = RilgarLevelPresentation.PROFILE.hooks();
        for (var door : List.of(moby(1071, 830), moby(1072, 830), moby(1333, 895), moby(1334, 895),
                moby(1335, 895), moby(1336, 895))) {
            assertFalse(hooks.includes(door), "door row " + door.id());
            assertFalse(hooks.isAcceptedRigidPart(door), "door row " + door.id());
        }
        assertTrue(hooks.isAcceptedRigidPart(moby(1327, 877)));
        assertTrue(hooks.includes(moby(1384, 1140)));
    }

    private static Instance moby(int row, int classId) {
        return new Instance(row, new ClassKey(SceneryKind.MOBY, classId), 0, 100,
                new Transform(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0),
                new Bounds(0, 0, 0, 1, 1, 1), List.of());
    }
}
