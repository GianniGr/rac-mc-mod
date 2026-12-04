package com.github.giannigr.racmc.collision;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import java.io.IOException;

/** Implement on the standard generator of a dimension that can omit native terrain. */
public interface OriginalCollisionGenerator {
    void validateOriginal(OriginalCollisionProfile profile, Rac1StaticCollision.Result collision) throws IOException;

    void enableOriginal(OriginalCollisionProfile profile, NovalisCollisionIdentity identity);
}
