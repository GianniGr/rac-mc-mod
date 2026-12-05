package com.github.giannigr.racmc.levels.rac1.rilgar.client.taxi;

/** Only an initial input edge for the exact offer and binding drawn with the key up can confirm. */
final class TaxiUsePress<T> {
    private T armed;

    void draw(T shown, boolean held) {
        armed = held ? null : shown;
    }

    boolean press(T current, boolean initialPress) {
        if (!initialPress || armed == null || !armed.equals(current)) return false;
        hide();
        return true;
    }

    void hide() { armed = null; }
}
