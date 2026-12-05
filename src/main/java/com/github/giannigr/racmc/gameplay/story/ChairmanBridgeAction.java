package com.github.giannigr.racmc.gameplay.story;

import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Once-only Novalis world action. Its ID is the freshly accepted Chairman conversation run. */
public record ChairmanBridgeAction(NovalisCollisionIdentity installation, UUID conversation) {
    public ChairmanBridgeAction {
        Objects.requireNonNull(conversation);
        if (!NovalisExteriorProfile.hasChairmanBridge(installation)) {
            throw new IllegalArgumentException("Not a Chairman bridge installation");
        }
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("profile", installation.profile());
        tag.putString("digest", installation.digest());
        tag.putString("collider", NovalisChairmanBridgeMedia.COLLIDER_DIGEST);
        tag.putUUID("conversation", conversation);
        return tag;
    }

    static Optional<ChairmanBridgeAction> read(Tag value) {
        if (!(value instanceof CompoundTag tag) || !tag.contains("profile", Tag.TAG_INT)
                || !tag.contains("digest", Tag.TAG_STRING) || !tag.hasUUID("conversation")
                || !NovalisChairmanBridgeMedia.COLLIDER_DIGEST.equals(tag.getString("collider"))) return Optional.empty();
        try {
            return Optional.of(new ChairmanBridgeAction(
                    new NovalisCollisionIdentity(tag.getInt("profile"), tag.getString("digest")),
                    tag.getUUID("conversation")));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
