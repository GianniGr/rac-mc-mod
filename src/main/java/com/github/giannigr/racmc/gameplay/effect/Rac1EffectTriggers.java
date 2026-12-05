package com.github.giannigr.racmc.gameplay.effect;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.item.Rac1BlasterArrow;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Only authoritative accepted transactions call these effects-only hooks.
 * No game RNG draws, sound lookup, asset bytes or dependencies on client classes. */
public final class Rac1EffectTriggers {
    private Rac1EffectTriggers() {}
    public static EffectSignal.Point point(Vec3 point) {
        return new EffectSignal.Point(point.x, point.y, point.z);
    }
    public static void shot(Rac1BlasterArrow arrow) {
        if (arrow.level() instanceof ServerLevel level)
            emit(level, arrow.getUUID(), EffectSignal.Semantic.BLASTER_SHOT, 0, arrow.position(), null, arrow.isGold());
    }
    public static void end(Rac1BlasterArrow arrow) {
        if (arrow.level() instanceof ServerLevel level)
            emit(level, arrow.getUUID(), EffectSignal.Semantic.BLASTER_END, arrow.nextVisualSequence(),
                    arrow.position(), null, arrow.isGold());
    }
    public static void impact(Rac1BlasterArrow arrow, Vec3 position, Vec3 tangent, Vec3 normal) {
        if (arrow.level() instanceof ServerLevel level && normal.lengthSqr() > 1.0e-8)
            emit(level, arrow.getUUID(), EffectSignal.Semantic.BLASTER_IMPACT, arrow.nextVisualSequence(), position,
                    new EffectSignal.Impact(point(tangent.normalize()), point(normal.normalize())), arrow.isGold());
    }
    public static void ricochet(Rac1BlasterArrow arrow, int sequence, Vec3 position, Vec3 tangent, Vec3 normal) {
        if (arrow.level() instanceof ServerLevel level)
            emit(level, arrow.getUUID(), EffectSignal.Semantic.BLASTER_RICOCHET, sequence, position,
                    new EffectSignal.Impact(point(tangent.normalize()), point(normal)), true);
    }
    public static void blast(ServerLevel level, Vec3 position) {
        emit(level, UUID.randomUUID(), EffectSignal.Semantic.CRATE_TNT_BLAST, 0, position, null, false);
    }
    static void bombGloveDryBurst(ServerLevel level, UUID lifecycle, Vec3 position, boolean gold) {
        emit(level, lifecycle, EffectSignal.Semantic.BOMB_GLOVE_DRY_BURST, 0, position, null, gold);
    }
    public static void crateBreak(ServerLevel level, UUID id, Vec3 position, int sourceClass) {
        var semantic = sourceClass == Rac1Crates.AMMO.classNumber() ? EffectSignal.Semantic.CRATE_BREAK_AMMO
                : sourceClass == 501 ? EffectSignal.Semantic.CRATE_BREAK_HEALTH
                : sourceClass == 500 ? EffectSignal.Semantic.CRATE_BREAK_WOOD : null;
        if (semantic != null) emit(level, id, semantic, 0, position, null, false);
    }
    private static void emit(ServerLevel level, UUID id, EffectSignal.Semantic semantic, long sequence,
                             Vec3 position, EffectSignal.Impact impact, boolean gold) {
        try {
            long tick = level.getGameTime();
            long seed = semantic == EffectSignal.Semantic.BLASTER_SHOT ? id.getLeastSignificantBits()
                    : id.getMostSignificantBits() ^ id.getLeastSignificantBits() ^ tick;
            EffectSignal signal = new EffectSignal(semantic, level.dimension().location().toString(),
                    id, sequence, tick, seed,
                    EffectSignal.Op.START, point(position), impact, gold);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new EffectTriggeredEvent(signal));
            Rac1EffectNetwork.send(level, signal);
        } catch (RuntimeException failure) {
            // Cosmetic transport failure cannot roll back or suppress damage/reward/firing.
            RacMcMod.LOGGER.debug("Optional effect signal unavailable: {}", failure.toString());
        }
    }
}
