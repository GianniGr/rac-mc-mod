package com.github.giannigr.racmc.gameplay.story;

import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Deployment state, stored alongside its checked world action in the same snapshot. */
public record ChairmanBridgePhase(ChairmanBridgeAction action, boolean deployed) {
    public ChairmanBridgePhase {
        Objects.requireNonNull(action);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.put("action", action.save());
        tag.putString("receiver", NovalisChairmanBridgeMedia.ENDPOINT_RECEIVER_DIGEST);
        tag.putBoolean("deployed", deployed);
        return tag;
    }

    static Optional<ChairmanBridgePhase> read(Tag value, ChairmanBridgeAction action) {
        if (!(value instanceof CompoundTag tag)
                || ChairmanBridgeAction.read(tag.get("action")).filter(action::equals).isEmpty()) return Optional.empty();
        if (tag.contains("lowered_ticks")) {
            // A checked request at the original draft's zero pose can retry.
            // A staged moving or lowered frame is not an accepted deployment.
            return tag.contains("lowered_ticks", Tag.TAG_INT) && tag.getInt("lowered_ticks") == 0
                    && !tag.contains("receiver") && !tag.contains("deployed")
                    ? Optional.of(new ChairmanBridgePhase(action, false)) : Optional.empty();
        }
        if (!tag.contains("deployed", Tag.TAG_BYTE)
                || !NovalisChairmanBridgeMedia.ENDPOINT_RECEIVER_DIGEST.equals(tag.getString("receiver"))) {
            return Optional.empty();
        }
        byte deployed = tag.getByte("deployed");
        return deployed == 0 || deployed == 1
                ? Optional.of(new ChairmanBridgePhase(action, deployed == 1)) : Optional.empty();
    }
}
