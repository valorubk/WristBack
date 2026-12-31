package dev.round.wristback;

import static dev.round.wristback.RecoveryFlow.Result.*;
import static org.junit.Assert.*;

import dev.round.wristback.RecoveryFlow.State;
import org.junit.Test;

/** Independent preflight and readback snapshots. No real service, settings, sleep or network. */
public class RecoveryFlowTest {
    private static final String OTHER = "one/.Active:two/two.Other";
    private static final String SELF = "dev.round.wristback/.WristService";
    private static final String UPDATED = OTHER + ":" + SELF;
    private static final State AUTO = state(OTHER, false);
    private static final State MANUAL = new State(OTHER, false, true, false, true, false);

    private static State state(String raw, boolean connected) {
        return new State(raw, connected, true, true, false, true);
    }

    private static final class Watch implements RecoveryFlow.Device {
        final RecoveryFlow flow = new RecoveryFlow(this);
        State latest = AUTO, after = state(UPDATED, false);
        boolean visible = true, accepted = true, throwOnWrite;
        int reads, writes, throwOnRead;
        long now = 90_000;
        String written;
        Runnable duringRead = () -> {};

        @Override public State read() {
            if (++reads == throwOnRead) throw new SecurityException();
            if (writes == 0) duringRead.run();
            return writes == 0 ? latest : after;
        }
        @Override public boolean addService(String next) {
            assertEquals("no implicit retries", 0, writes++);
            written = next;
            if (throwOnWrite) throw new SecurityException();
            return accepted;
        }
        @Override public boolean foreground() { return visible; }
        @Override public long elapsed() { return now; }

        void noWrite() {
            assertFalse(flow.submitted());
            assertEquals(0, writes);
        }
    }

    @Test public void onlyExplicitManualActionMayProceedWithoutAutomaticConsent() {
        Watch automatic = new Watch();
        automatic.latest = MANUAL;
        assertEquals(BLOCKED, automatic.flow.begin(MANUAL, false));
        automatic.noWrite();

        Watch manual = new Watch();
        manual.latest = MANUAL;
        manual.after = new State(UPDATED, false, true, false, true, false);
        assertEquals(WAITING, manual.flow.begin(MANUAL, true));
        assertEquals(UPDATED, manual.written);
        assertTrue(manual.flow.submitted());
        assertEquals(CONNECTED, manual.flow.poll(true));
        assertEquals(1, manual.writes);
    }

    @Test public void automaticAttemptVerifiesNormalizedReadbackAndCannotRepeat() {
        Watch w = new Watch();
        w.after = state("two/.Other:dev.round.wristback/dev.round.wristback.WristService:one/one.Active", true);
        assertEquals(CONNECTED, w.flow.begin(AUTO, false));
        assertEquals(UPDATED, w.written);
        assertEquals(CONNECTED, w.flow.begin(AUTO, true));
        assertEquals(2, w.reads);
        assertEquals(1, w.writes);
    }

    @Test public void automaticApprovalMustStillHoldImmediatelyBeforeWriting() {
        for (State changed : new State[]{
                new State(OTHER, false, false, true, false, true),
                new State(OTHER, false, true, false, false, true),
                new State(OTHER, false, true, true, true, true),
                new State(OTHER, false, true, true, false, false)}) {
            Watch w = new Watch();
            w.latest = changed;
            assertEquals(BLOCKED, w.flow.begin(AUTO, false));
            w.noWrite();
        }
        Watch revoked = new Watch();
        revoked.latest = new State(OTHER, false, false, false, false, false);
        assertEquals(BLOCKED, revoked.flow.begin(MANUAL, true));
        revoked.noWrite();
    }

    @Test public void unavailableOrChangedListIsNeverOverwritten() {
        for (State invalid : new State[]{null, state("malformed", false)}) {
            Watch w = new Watch();
            assertEquals(BLOCKED, w.flow.begin(invalid, true));
            w.noWrite();
        }
        for (State changed : new State[]{null, state(UPDATED, false),
                state(OTHER + ":new/.Service", false), state("two/two.Other:one/.Active", false)}) {
            Watch w = new Watch();
            w.latest = changed;
            assertEquals(CHANGED, w.flow.begin(AUTO, true));
            w.noWrite();
        }
    }

    @Test public void connectionBeforeSubmissionDoesNotRequireAnotherWrite() {
        Watch w = new Watch();
        w.latest = state(UPDATED, true);
        assertEquals(CONNECTED, w.flow.begin(AUTO, false));
        w.noWrite();
        Watch bound = new Watch();
        assertEquals(CONNECTED, bound.flow.begin(w.latest, true));
        assertEquals(0, bound.reads);
        bound.noWrite();
    }

    @Test public void noSuccessOnFailedReadbackEvenIfServiceHasConnected() {
        for (State after : new State[]{null, state(OTHER, true), state(SELF, true),
                state(UPDATED + ":new/.Service", true), state(UPDATED + ":" + SELF, true)}) {
            Watch w = new Watch();
            w.after = after;
            assertEquals(CHANGED, w.flow.begin(AUTO, false));
            assertEquals(CHANGED, w.flow.poll(true));
            assertEquals(CHANGED, w.flow.begin(AUTO, true));
            assertEquals(1, w.writes);
        }
    }

    @Test public void refusedWriteCannotClaimConcurrentExternalRecovery() {
        for (State after : new State[]{AUTO, state(UPDATED, true)}) {
            Watch w = new Watch();
            w.accepted = false;
            w.after = after;
            assertEquals(DENIED, w.flow.begin(AUTO, true));
            assertEquals(DENIED, w.flow.begin(AUTO, false));
            assertEquals(1, w.writes);
        }
    }

    @Test public void exceptionsBeforeDuringAndAfterWriteAreTerminal() {
        for (int stage = 0; stage <= 2; stage++) {
            Watch w = new Watch();
            w.throwOnRead = stage;
            w.throwOnWrite = stage == 0;
            assertEquals(DENIED, w.flow.begin(AUTO, false));
            assertEquals(DENIED, w.flow.begin(AUTO, true));
            if (stage == 1) w.noWrite();
            else assertEquals(1, w.writes);
        }
    }

    @Test public void listedServiceOnlyWaitsAndRepeatedChecksCannotExtendEightSeconds() {
        State listed = new State(UPDATED, false, false, false, false, false);
        Watch w = new Watch();
        assertEquals(WAITING, w.flow.begin(listed, false));
        w.now += 7999;
        assertEquals(WAITING, w.flow.poll(false));
        assertEquals(WAITING, w.flow.begin(AUTO, true));
        w.now++;
        assertEquals(TIMEOUT, w.flow.poll(true));
        assertEquals(TIMEOUT, w.flow.poll(true));
        w.noWrite();

        Watch justInTime = new Watch();
        assertEquals(WAITING, justInTime.flow.begin(listed, true));
        justInTime.now += 7999;
        assertEquals(CONNECTED, justInTime.flow.poll(true));
        justInTime.noWrite();
    }

    @Test public void readLatencyCountsAgainstTheSameDeadline() {
        Watch expired = new Watch();
        expired.duringRead = () -> expired.now += 8000;
        assertEquals(TIMEOUT, expired.flow.begin(AUTO, true));
        expired.noWrite();

        Watch w = new Watch();
        w.duringRead = () -> w.now += 7000;
        assertEquals(WAITING, w.flow.begin(AUTO, false));
        w.now += 1000;
        assertEquals(TIMEOUT, w.flow.poll(false));
        assertEquals(1, w.writes);
    }

    @Test public void leavingBeforeWriteOrWhileWaitingCannotReplayTheRequest() {
        for (boolean initiallyVisible : new boolean[]{false, true}) {
            Watch w = new Watch();
            w.visible = initiallyVisible;
            w.duringRead = () -> w.visible = false;
            assertEquals(BLOCKED, w.flow.begin(AUTO, true));
            w.visible = true;
            assertEquals(BLOCKED, w.flow.begin(AUTO, false));
            w.noWrite();
        }
        Watch w = new Watch();
        assertEquals(WAITING, w.flow.begin(AUTO, false));
        w.visible = false;
        assertEquals(CANCELLED, w.flow.poll(true));
        w.visible = true;
        assertEquals(CANCELLED, w.flow.begin(AUTO, true));
        assertEquals(1, w.writes);

        Watch cancelled = new Watch();
        cancelled.flow.cancel();
        assertEquals(CANCELLED, cancelled.flow.begin(AUTO, true));
        cancelled.noWrite();
    }
}
