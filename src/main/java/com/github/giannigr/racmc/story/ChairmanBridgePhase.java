package com.github.giannigr.racmc.story;

import java.util.Objects;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Accepted ticks, stored beside but incapable of authorizing its checked world action. */
public record ChairmanBridgePhase(ChairmanBridgeAction action, int loweredTicks) {
    public static final int LOWERING_TICKS = 40;

    public ChairmanBridgePhase {
        Objects.requireNonNull(action);
        if (loweredTicks < 0 || loweredTicks > LOWERING_TICKS) {
            throw new IllegalArgumentException("Invalid Chairman bridge phase");
        }
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.put("action", action.save());
        tag.putInt("lowered_ticks", loweredTicks);
        return tag;
    }

    static Optional<ChairmanBridgePhase> read(Tag value, ChairmanBridgeAction action) {
        if (!(value instanceof CompoundTag tag) || !tag.contains("lowered_ticks", Tag.TAG_INT)
                || ChairmanBridgeAction.read(tag.get("action")).filter(action::equals).isEmpty()) return Optional.empty();
        int ticks = tag.getInt("lowered_ticks");
        return ticks >= 0 && ticks <= LOWERING_TICKS ? Optional.of(new ChairmanBridgePhase(action, ticks))
                : Optional.empty();
    }
}
