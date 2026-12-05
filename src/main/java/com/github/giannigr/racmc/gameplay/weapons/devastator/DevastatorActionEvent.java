package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.RacMcMod;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/** Noncancelable, server-local presentation facts. Live flight is tracked by the missile entity. */
public final class DevastatorActionEvent extends Event {
    public enum Kind { EQUIP_START, EQUIP_FIRST, EQUIP_SECOND, DRY, LAUNCH, BLAST, UNEQUIP }

    record EquipIdentity(UUID ownerId, UUID equipId, long equipTick) {}

    private final Kind kind;
    private final ServerLevel level;
    private final EquipIdentity equip;
    private final long serverTick;
    private final @Nullable UUID missileId;
    private final Vec3 position;
    private final @Nullable Vec3 direction;
    private final @Nullable Vec3 normal;
    private final @Nullable HitResult contact;
    private final boolean gold;
    private final int blastIndex;
    private final boolean continuing;

    private DevastatorActionEvent(Kind kind, ServerLevel level, EquipIdentity equip, @Nullable UUID missileId,
                                  Vec3 position, @Nullable Vec3 direction, @Nullable Vec3 normal,
                                  @Nullable HitResult contact, boolean gold, int blastIndex, boolean continuing) {
        this.kind = kind;
        this.level = level;
        this.equip = equip;
        this.serverTick = level.getGameTime();
        this.missileId = missileId;
        this.position = position;
        this.direction = direction;
        this.normal = normal;
        this.contact = contact;
        this.gold = gold;
        this.blastIndex = blastIndex;
        this.continuing = continuing;
    }

    public Kind kind() { return kind; }
    public ServerLevel level() { return level; }
    public UUID ownerId() { return equip.ownerId(); }
    public UUID equipId() { return equip.equipId(); }
    public long equipTick() { return equip.equipTick(); }
    public long serverTick() { return serverTick; }
    public @Nullable UUID missileId() { return missileId; }
    public Vec3 position() { return position; }
    /** Unit launch heading or incoming contact tangent, according to kind. */
    public @Nullable Vec3 direction() { return direction; }
    /** Outward surface normal on block contact. */
    public @Nullable Vec3 normal() { return normal; }
    public @Nullable HitResult contact() { return contact; }
    public boolean gold() { return gold; }
    public int blastIndex() { return blastIndex; }
    public boolean continuing() { return continuing; }

    static void held(Kind kind, ServerLevel level, EquipIdentity equip, Vec3 position) {
        emit(new DevastatorActionEvent(kind, level, equip, null, position, null, null, null, false, 0, false));
    }

    static void missile(Kind kind, ServerLevel level, EquipIdentity equip, UUID missileId, Vec3 position,
                        Vec3 direction, @Nullable Vec3 normal, @Nullable HitResult contact,
                        boolean gold, int blastIndex, boolean continuing) {
        emit(new DevastatorActionEvent(kind, level, equip, missileId, position, direction, normal, contact,
                gold, blastIndex, continuing));
    }

    private static void emit(DevastatorActionEvent event) {
        try {
            NeoForge.EVENT_BUS.post(event);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.debug("Optional Devastator presentation unavailable: {}", failure.toString());
        }
    }
}
