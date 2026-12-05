package com.github.giannigr.racmc.gameplay.gear;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment.Module;

/** Complete private snapshot, ordered by lifecycle epoch and then canonical record revision. */
public record Rac1GearState(long epoch, long revision, Rac1ClankEquipment back,
                            boolean clankInInventory, boolean rewardPending, boolean returnPending, Module fixture,
                            boolean canEquipClank, boolean menuCursorOccupied, ReturnOutcome returnOutcome) {
    public enum ReturnOutcome { NONE, INVENTORY, DROPPED }

    /** Legacy snapshot: the carried bit describes authenticity, not first-gift eligibility. */
    public Rac1GearState(long epoch, long revision, Rac1ClankEquipment back,
                         boolean clankInInventory, boolean rewardPending, boolean returnPending, Module fixture) {
        this(epoch, revision, back, clankInInventory, rewardPending, returnPending, fixture,
                back != null && back.acquired() && !back.worn() && clankInInventory && !returnPending,
                false, ReturnOutcome.NONE);
    }

    public Rac1GearState(long epoch, long revision, Rac1ClankEquipment back,
                         boolean clankInInventory, boolean rewardPending, boolean returnPending) {
        this(epoch, revision, back, clankInInventory, rewardPending, returnPending, Module.NONE);
    }

    public Rac1GearState {
        if (epoch <= 0 || revision < 0 || back == null || fixture == null || returnOutcome == null
                || (returnPending && back.worn()) || ((rewardPending || returnPending) && !back.acquired())
                || (canEquipClank && (!clankInInventory || back.worn() || returnPending))
                || (returnOutcome != ReturnOutcome.NONE && (!back.acquired() || back.worn() || returnPending)))
            throw new IllegalArgumentException("Invalid Gear snapshot");
    }

    public boolean clankUnlocked() {
        return back.acquired();
    }

    public boolean wearingClank() {
        return fixture != Module.NONE || back.worn();
    }

    public boolean allowsBackRequest(boolean worn) {
        return !menuCursorOccupied && (worn ? !wearingClank() && canEquipClank : wearingClank());
    }
}
