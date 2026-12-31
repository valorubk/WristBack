package dev.round.wristback;

import org.junit.Test;

import static dev.round.wristback.RecentsPolicy.*;
import static org.junit.Assert.*;

public class RecentsPolicyTest {
    @Test public void hideByDefaultOnlyOnExplicitDepartureFromOurOwnTask() {
        assertTrue(DEFAULT_HIDDEN);
        assertTrue(removeOnLeave(DEFAULT_HIDDEN, true, true, false, false, false, false, true, false));
        assertFalse(removeOnLeave(true, false, true, false, false, false, false, true, false));
        assertFalse(removeOnLeave(true, true, false, false, false, false, false, true, false));
    }

    @Test public void keepPairingSettingsAndLifecycleTransitionsIntact() {
        assertFalse(removeOnLeave(true, true, true, true, false, false, false, true, false));
        assertFalse(removeOnLeave(true, true, true, false, true, false, false, true, false));
        assertFalse(removeOnLeave(true, true, true, false, false, true, false, true, false));
        assertFalse(removeOnLeave(true, true, true, false, false, false, true, true, false));
    }

    @Test public void screenOffOrLockedDoesNotCountAsLeaving() {
        assertFalse(removeOnLeave(true, true, true, false, false, false, false, false, false));
        assertFalse(removeOnLeave(true, true, true, false, false, false, false, true, true));
        assertFalse(removeOnLeave(true, true, true, false, false, false, false, false, true));
    }

    @Test public void showingTheCardSuppressesRemovalWhenLeavingOrGoingBack() {
        assertFalse(removeOnLeave(false, true, true, false, false, false, false, true, false));
        assertFalse(removeOnBack(false, true));
        assertFalse(removeOnBack(false, false));
    }

    @Test public void backRemovesOnlyOurOwnHiddenRootTask() {
        assertTrue(removeOnBack(true, true));
        assertFalse(removeOnBack(true, false));
    }
}
