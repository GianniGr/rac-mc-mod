package com.github.giannigr.racmc.content.block;

/** Shared loaded-tick state machine for grounded and airborne explosive crates. */
public final class Rac1ExplosiveFuse {
    public static final int FULL_TICKS = 60;
    public static final int IDLE = -1;
    public static final int TERMINAL = -2;
    private int remaining = IDLE;
    private long lastTick = Long.MIN_VALUE;
    private java.util.UUID bombOwner;
    private java.util.UUID weaponOwner;

    public java.util.UUID bombOwner() { return bombOwner; }
    public java.util.UUID weaponOwner() { return weaponOwner; }

    public boolean armFromBomb(java.util.UUID owner,long gameTime) {
        java.util.Objects.requireNonNull(owner);
        if (!arm(false,gameTime)) return false;
        bombOwner=owner;
        return true;
    }

    public int remaining() {
        return remaining;
    }

    public void restore(int value, long processedTick) {
        bombOwner=null;
        weaponOwner = null;
        remaining = value == IDLE || value == TERMINAL ? value
                : value >= 0 && value <= FULL_TICKS ? value : TERMINAL;
        lastTick = processedTick;
    }

    public boolean arm(boolean chain, long gameTime) {
        if (remaining != IDLE) {
            return false;
        }
        // One original update is below MC tick resolution: defer chain by one server tick.
        remaining = chain ? 1 : FULL_TICKS;
        lastTick = gameTime;
        return true;
    }

    public boolean tick(long gameTime) {
        if (remaining < 0 || lastTick == gameTime) {
            return false;
        }
        lastTick = gameTime;
        if (remaining > 0) {
            remaining--;
        }
        if (remaining == 0) {
            remaining = TERMINAL; // Reserve emission before any external callbacks.
            return true;
        }
        return false;
    }

    /** Original wrench hit: 5..15 updates at 60 Hz, rounded UP to the 20 Hz server clock.
     * Repeated contacts can shorten, never extend or resurrect an already terminal fuse. */
    public boolean wrenchHit(int sourceUpdates, long gameTime) {
        int ticks = shortTicks(sourceUpdates);
        if (bombOwner!=null || remaining == TERMINAL || remaining != IDLE && remaining <= ticks) return false;
        remaining = ticks;
        lastTick = gameTime;
        return true;
    }

    public long lastTick() {
        return lastTick;
    }

    /** R11 ordinary Blaster: idle/full may become short; an already-short countdown is not
     * rerolled, even to a smaller value. Supplier is deliberately lazy so duplicate contact
     * consumes no random draw. 5..15 here is the existing MC adaptation input, not the original
     * game's half-open floating [5,15), video-scale-and-truncate distribution.
     */
    public boolean blasterHit(java.util.function.IntSupplier adaptedSourceUpdates, long gameTime) {
        if (bombOwner!=null || remaining != IDLE && remaining <= 5) return false;
        return wrenchHit(adaptedSourceUpdates.getAsInt(), gameTime);
    }

    /** A class-153 contact gives an idle crate one loaded tick; a long normal fuse takes
     * the existing short adaptation. Already-short and attributed fuses keep their clock. */
    public boolean devastatorHit(java.util.function.IntSupplier adaptedSourceUpdates, long gameTime) {
        if (bombOwner != null || remaining != IDLE && remaining <= 5) return false;
        remaining = remaining == IDLE ? 1 : shortTicks(adaptedSourceUpdates.getAsInt());
        lastTick = gameTime;
        return true;
    }

    /** Keep the later crate-only mutations subject to the actor's protection. */
    public boolean weaponHit(java.util.UUID owner, boolean impact, java.util.function.IntSupplier shortFuse,
                             long gameTime) {
        if (!(impact ? devastatorHit(shortFuse, gameTime) : blasterHit(shortFuse, gameTime))) return false;
        weaponOwner = java.util.Objects.requireNonNull(owner);
        return true;
    }

    public boolean weaponChain(java.util.UUID owner, long gameTime) {
        if (!arm(true, gameTime)) return false;
        weaponOwner = java.util.Objects.requireNonNull(owner);
        return true;
    }

    private static int shortTicks(int sourceUpdates) {
        if (sourceUpdates < 5 || sourceUpdates > 15)
            throw new IllegalArgumentException("Short fuse requires 5..15 source updates");
        return (sourceUpdates + 2) / 3;
    }

    public void save(net.minecraft.nbt.CompoundTag tag) {
        tag.putInt("RacFuse", remaining);
        tag.putLong("RacFuseTick", lastTick);
        if (bombOwner!=null) tag.putUUID("RacBombFuseOwner",bombOwner);
        else tag.remove("RacBombFuseOwner");
        if (weaponOwner != null) tag.putUUID("RacWeaponFuseOwner", weaponOwner);
        else tag.remove("RacWeaponFuseOwner");
    }

    public void load(net.minecraft.nbt.CompoundTag tag) {
        if (tag.contains("RacFuse") && !tag.contains("RacFuse", net.minecraft.nbt.Tag.TAG_INT)
                || tag.contains("RacFuseTick") && !tag.contains("RacFuseTick", net.minecraft.nbt.Tag.TAG_LONG)) {
            restore(TERMINAL, Long.MIN_VALUE);
            return;
        }
        restore(tag.contains("RacFuse") ? tag.getInt("RacFuse") : IDLE,
                tag.contains("RacFuseTick") ? tag.getLong("RacFuseTick") : Long.MIN_VALUE);
        if (tag.contains("RacBombFuseOwner")) {
            if (tag.hasUUID("RacBombFuseOwner") && remaining!=IDLE) bombOwner=tag.getUUID("RacBombFuseOwner");
            else restore(TERMINAL,Long.MIN_VALUE); // Never load malformed attribution as a normal live fuse.
        }
        if (tag.contains("RacWeaponFuseOwner")) {
            if (tag.hasUUID("RacWeaponFuseOwner") && remaining != IDLE && bombOwner == null)
                weaponOwner = tag.getUUID("RacWeaponFuseOwner");
            else restore(TERMINAL, Long.MIN_VALUE);
        }
    }

    public static boolean red(int remaining) {
        return red(remaining, 0.0F);
    }

    /**
     * Stateless reference sampler for an aligned counter/fraction pair. Live renderers must
     * use Rac1CrateFlashClock: an unchanged packet counter plus a wrapping fraction rewinds.
     */
    public static boolean red(int remaining, float partialTick) {
        if (remaining <= 0 || remaining > FULL_TICKS) {
            return false;
        }
        double partial = Float.isFinite(partialTick) ? Math.clamp(partialTick, 0.0F, 1.0F) : 0.0;
        return redAtElapsed(FULL_TICKS - remaining + partial);
    }

    /** Original 60 Hz predicate; hold the final frame until authoritative removal. */
    public static boolean redAtElapsed(double elapsedTicks) {
        if (!Double.isFinite(elapsedTicks) || elapsedTicks < 0) {
            return false;
        }
        int originalCounter = Math.max(1,
                179 - (int) Math.floor(3.0 * Math.min(FULL_TICKS, elapsedTicks)));
        return originalCounter % 60 > 40 || originalCounter < 15;
    }
}
