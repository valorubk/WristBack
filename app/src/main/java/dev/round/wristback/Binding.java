package dev.round.wristback;

/** Gesture identity is independent of the two permitted system actions. */
enum Binding {
    BACK, HOME;

    static MotionDetector.Profile profile(boolean shakesOnly, Binding single, Binding twice) {
        if (!shakesOnly) return MotionDetector.Profile.CLASSIC;
        // A missing or disabled action is represented by null. No timer for identical actions.
        return twice != null && twice != single ? MotionDetector.Profile.PAIR : MotionDetector.Profile.SINGLE;
    }

    static Binding resolve(boolean turn,String saved) {
        if (BACK.name().equals(saved)) return BACK;
        if (HOME.name().equals(saved)) return HOME;
        return turn?HOME:BACK;
    }
}
