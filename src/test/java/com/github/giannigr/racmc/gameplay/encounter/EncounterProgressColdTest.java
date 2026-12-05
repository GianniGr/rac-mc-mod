package com.github.giannigr.racmc.gameplay.encounter;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Group;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;

class EncounterProgressColdTest {
    @Test
    void constructsMissionBeforeAnyLedgerAccess() throws Exception {
        String ledger = EncounterProgress.class.getName();
        URL classes = EncounterProgress.class.getProtectionDomain().getCodeSource().getLocation();
        // Other tests may already have used the parent loader's ledger. Keep its classes cold here.
        try (var isolated = new URLClassLoader(new URL[]{classes}, getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!name.equals(ledger) && !name.startsWith(ledger + "$")) return super.loadClass(name, resolve);
                var type = findLoadedClass(name);
                if (type == null) type = findClass(name);
                if (resolve) resolveClass(type);
                return type;
            }
        }) {
            var level = new LevelId(Game.RAC1, 1);
            var group = new Group(new SourceNamespace(level, "fixture"), new AuthoredKey(level, AuthoredKind.GROUP, "group"));
            var mission = isolated.loadClass(ledger + "$Mission");
            assertNotNull(mission.getConstructor(Group.class, AuthoredKey.class, String.class)
                    .newInstance(group, new AuthoredKey(level, AuthoredKind.MISSION, "mission"), "grant"));
            assertNotNull(isolated.loadClass(ledger).getField("CODEC").get(null));
        }
    }
}
