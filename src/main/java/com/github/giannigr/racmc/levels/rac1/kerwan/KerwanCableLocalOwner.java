package com.github.giannigr.racmc.levels.rac1.kerwan;

public interface KerwanCableLocalOwner {
    boolean racmc$cableOwnsTravel();
    void racmc$cableBaseline(int teleport);
    void racmc$cableUpdate(KerwanCableNetwork.Update update);
}
