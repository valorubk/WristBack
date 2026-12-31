package dev.round.wristback;

/** Some watch launchers keep the card despite the task's exclusion flag. */
final class RecentsPolicy {
    static final boolean DEFAULT_HIDDEN = true;

    private RecentsPolicy() {}

    static boolean removeOnLeave(boolean hidden, boolean leaving, boolean taskRoot,
                                 boolean pairing, boolean settings, boolean changing,
                                 boolean finishing, boolean interactive, boolean locked) {
        return hidden && leaving && taskRoot && !pairing && !settings
                && !changing && !finishing && interactive && !locked;
    }

    static boolean removeOnBack(boolean hidden, boolean taskRoot) {
        return hidden && taskRoot;
    }
}
