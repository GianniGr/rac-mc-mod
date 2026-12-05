package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaVersaTargets;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Face;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Material;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Mesh;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureTable;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class AuthoredVersaTargetsTest {
    @Test
    void onlyTheMatchingOriginalProfileEnrollsTheTwoKerwanRows() {
        var placements = AuthoredVersaTargets.forProfile(KerwanLevel.ORIGINAL_COLLISION);
        assertSame(KerwanVersaTargets.PLACEMENTS, placements);
        assertSame(placements, AuthoredVersaTargets.forArt(Rac1ArtLevel.KERWAN));
        assertNull(AuthoredVersaTargets.forProfile(KerwanLevel.BAKED_COLLISION));
        assertNull(AuthoredVersaTargets.forArt(Rac1ArtLevel.NOVALIS));
        assertNull(placements.entryAt(910));
        var targets = placements.targets();
        assertEquals(List.of(Kind.PULL, Kind.SWING), targets.stream().map(t -> t.kind()).toList());
        assertEquals(new UUID(0xa21d1a03L, 909), targets.get(0).identity().placement());
        assertEquals(new UUID(0xa21d1a03L, 914), targets.get(1).identity().placement());
        assertEquals(KerwanLevel.sourceToWorld(138.5959930419922, 94.03266143798828, 72), targets.get(0).anchor());
        assertEquals(KerwanLevel.sourceToWorld(137.50466918945312, 104.68003845214844, 75), targets.get(1).anchor());
        for (var target : targets) {
            assertEquals(KerwanLevel.LEVEL, target.identity().dimension());
            assertEquals(BlockPos.containing(target.anchor()), target.identity().pos());
        }
    }

    @Test
    void wrongUidKindOrPivotCannotSupplyKerwanTargetArt() throws AssetFormatException {
        var target = KerwanVersaTargets.PLACEMENTS.entryAt(909);
        Vec3 pivot = target.sourcePivot();
        var correct = placement(909, 758, pivot);
        Rac1LevelMobys.validateTargetPlacement(target, correct, 401);
        assertThrows(AssetFormatException.class, () -> Rac1LevelMobys.validateTargetPlacement(target, correct, 589));
        assertThrows(AssetFormatException.class,
                () -> Rac1LevelMobys.validateTargetPlacement(target, placement(910, 758, pivot), 401));
        assertThrows(AssetFormatException.class,
                () -> Rac1LevelMobys.validateTargetPlacement(target, placement(909, 803, pivot), 401));
        assertThrows(AssetFormatException.class,
                () -> Rac1LevelMobys.validateTargetPlacement(target, placement(909, 758, pivot.add(0, 0, .1)), 401));
    }

    @Test
    void targetArtRequiresTheCompleteTexturedDrawMesh() throws AssetFormatException {
        var bounds = new Bounds(0, 0, 0, 1, 1, 1);
        var textured = new Face(0, 1, 2, new Material(new TextureKey(TextureTable.MOBY, 1),
                false, false, 0, Alpha.OPAQUE, false));
        var missingTexture = new Face(0, 1, 2, new Material(null, false, false, 0, Alpha.OPAQUE, false));
        var complete = new Mesh(List.of(), Collections.nCopies(264, textured), bounds);
        Rac1LevelMobys.validateTargetMesh(Kind.PULL, complete);
        assertThrows(AssetFormatException.class, () -> Rac1LevelMobys.validateTargetMesh(Kind.SWING, complete));
        assertThrows(AssetFormatException.class, () -> Rac1LevelMobys.validateTargetMesh(Kind.PULL,
                new Mesh(List.of(), Collections.nCopies(264, missingTexture), bounds)));
    }

    @Test
    void aridiaKeepsTheDeployedNamespaceRowsAndAnchorPrecision() {
        var placements = AuthoredVersaTargets.forProfile(AridiaLevel.ORIGINAL_COLLISION);
        assertSame(AridiaVersaTargets.PLACEMENTS, placements);
        assertEquals(List.of(629L, 630L, 631L, 632L, 633L, 634L, 635L, 636L, 637L, 638L, 639L,
                        701L, 702L, 703L, 704L, 705L, 706L),
                placements.targets().stream().map(t -> t.identity().placement().getLeastSignificantBits()).toList());
        for (var target : placements.targets()) {
            assertEquals(0xa21d1a02L, target.identity().placement().getMostSignificantBits());
        }
        assertEquals(AridiaLevel.sourceToWorld(136.16592, 253, 34.999657), placements.targets().getFirst().anchor());
    }

    private static Rac1MobyPlacement placement(int row, int clazz, Vec3 pivot) {
        return new Rac1MobyPlacement(Rac1ArtLevel.KERWAN, row, clazz, 0,
                new Rac1LevelArt.Transform(1, 0, 0, pivot.x, 0, 1, 0, pivot.y, 0, 0, 1, pivot.z));
    }
}
