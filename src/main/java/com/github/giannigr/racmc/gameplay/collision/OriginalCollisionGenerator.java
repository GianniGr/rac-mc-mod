package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import java.io.IOException;

/** Implement on the standard generator of a dimension that can omit native terrain. */
public interface OriginalCollisionGenerator {
    void validateOriginal(OriginalCollisionProfile profile, Rac1StaticCollision.Result collision) throws IOException;

    void enableOriginal(OriginalCollisionProfile profile, NovalisCollisionIdentity identity);
}
