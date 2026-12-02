package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.kerwan.KerwanLevel;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Saved expedition phase paired with the original Overworld stand; no client or exterior coordinates. */
record NovalisVisitAnchor(NovalisReturnAnchor overworld, Phase phase) {
    private static final int VERSION = 3;
    private static final String LANDING_ROUTE = "novalis_landing";
    private static final String GOLD_LINK = "novalis_gold_link";
    private static final String KERWAN_LANDING = "kerwan_landing";
    private static final String RILGAR_LANDING = "rilgar_landing";

    enum Phase {
        LEGACY_ROOM(NovalisGoldRoom.LEVEL, ""),
        EXTERIOR(NovalisLevel.LEVEL, LANDING_ROUTE),
        LINKED_ROOM(NovalisGoldRoom.LEVEL, GOLD_LINK),
        KERWAN(KerwanLevel.LEVEL, KERWAN_LANDING),
        RILGAR(RilgarRaceCourse.LEVEL, RILGAR_LANDING);

        final ResourceKey<Level> level;
        final String route;

        Phase(ResourceKey<Level> level, String route) {
            this.level = level;
            this.route = route;
        }

        boolean preparesBerthOnDemand() {
            return this == KERWAN || this == RILGAR;
        }
    }

    NovalisVisitAnchor {
        if (!overworld.isValid() || (phase != Phase.LEGACY_ROOM && !overworld.shipBerth())) {
            throw new IllegalArgumentException("Invalid planetary visit anchor");
        }
    }

    CompoundTag save() {
        if (phase == Phase.LEGACY_ROOM) return overworld.save();
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", VERSION);
        tag.put("overworld", overworld.save());
        tag.putString("route", phase.route);
        return tag;
    }

    static @Nullable NovalisVisitAnchor read(CompoundTag tag) {
        if (!tag.contains("version", CompoundTag.TAG_INT)) return null;
        if (tag.getInt("version") != VERSION) {
            NovalisReturnAnchor legacy = NovalisReturnAnchor.read(tag);
            return legacy == null ? null : new NovalisVisitAnchor(legacy, Phase.LEGACY_ROOM);
        }
        if (!tag.contains("overworld", CompoundTag.TAG_COMPOUND)
                || !tag.contains("route", CompoundTag.TAG_STRING)) return null;
        NovalisReturnAnchor berth = NovalisReturnAnchor.read(tag.getCompound("overworld"));
        if (berth == null || !berth.shipBerth()) return null;
        return switch (tag.getString("route")) {
            case LANDING_ROUTE -> new NovalisVisitAnchor(berth, Phase.EXTERIOR);
            case GOLD_LINK -> new NovalisVisitAnchor(berth, Phase.LINKED_ROOM);
            case KERWAN_LANDING -> new NovalisVisitAnchor(berth, Phase.KERWAN);
            case RILGAR_LANDING -> new NovalisVisitAnchor(berth, Phase.RILGAR);
            default -> null;
        };
    }
}
