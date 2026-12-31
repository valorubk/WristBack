package dev.round.wristback;

import static org.junit.Assert.*;
import org.junit.Test;

/** Synthetic announcements only. No discovery, sockets or watch settings. */
public class PairFlowTest {
    private static final int PAIR = 37111, CONNECT = 38112, NEW_CONNECT = 39113;

    @Test public void firstPairRequiresDistinctPortsInEitherOrder() {
        for (boolean pairingFirst : new boolean[]{true, false}) {
            PairFlow flow = new PairFlow(false);
            int token = flow.beginDiscovery();
            int first = pairingFirst ? PAIR : CONNECT;
            assertFalse(flow.ready());
            assertTrue(flow.discovered(token, pairingFirst, first));
            assertFalse(flow.discovered(token, !pairingFirst, first));
            assertFalse(flow.manual(!pairingFirst, first));
            assertFalse(flow.beginOperation());
            assertTrue(flow.discovered(token, !pairingFirst, pairingFirst ? CONNECT : PAIR));
            assertEquals(PAIR, flow.pairingPort());
            assertEquals(CONNECT, flow.connectionPort());
            assertTrue(flow.ready());
            assertTrue(flow.beginOperation());
            assertFalse(flow.beginOperation());
        }
    }

    @Test public void reconnectRequiresOnlyTheCurrentConnectionPort() {
        PairFlow flow = new PairFlow(true);
        int token = flow.beginDiscovery();
        assertTrue(flow.reconnect);
        assertTrue(flow.discovering(token));
        assertFalse(flow.discovered(token, true, PAIR));
        assertFalse(flow.manual(true, PAIR));
        assertFalse(flow.ready());
        assertFalse(flow.beginOperation());
        assertTrue(flow.discovered(token, false, CONNECT));
        assertEquals(0, flow.pairingPort());
        assertTrue(flow.ready());
        assertTrue(flow.beginOperation());
        assertFalse(flow.discovering(token));
        assertFalse(flow.discovering(flow.beginDiscovery()));
        // A second tap or a queued result must not change an in-flight connection.
        assertFalse(flow.beginOperation());
        assertFalse(flow.discovered(token, false, NEW_CONNECT));
        assertFalse(flow.manual(false, NEW_CONNECT));
        assertEquals(CONNECT, flow.connectionPort());
    }

    @Test public void unreachableWatchDoesNotTriggerPairingOrReuseAStalePort() {
        PairFlow flow = new PairFlow(true);
        int first = flow.beginDiscovery();
        assertTrue(flow.discovered(first, false, CONNECT));
        int retry = flow.beginDiscovery();
        assertFalse(flow.discovering(first));
        assertTrue(flow.discovering(retry));
        assertEquals(0, flow.connectionPort());
        assertFalse(flow.discovered(first, false, CONNECT));
        assertFalse(flow.beginOperation());
        flow.stopDiscovery();
        assertFalse(flow.discovering(retry));
        assertFalse(flow.discovered(retry, false, CONNECT));
        assertTrue(flow.reconnect);
        assertTrue(flow.manual(false, NEW_CONNECT));
        assertEquals(NEW_CONNECT, flow.connectionPort());
        assertTrue(flow.beginOperation());
    }

    @Test public void rediscoveryKeepsManualEntryAndReplacesOnlyAutomaticResults() {
        PairFlow flow = new PairFlow(false);
        int first = flow.beginDiscovery();
        assertTrue(flow.manual(true, PAIR));
        assertTrue(flow.discovered(first, false, CONNECT));
        int next = flow.beginDiscovery();
        assertEquals(PAIR, flow.pairingPort());
        assertEquals(0, flow.connectionPort());
        assertFalse(flow.discovered(next, true, PAIR + 1));
        assertFalse(flow.discovered(first, false, CONNECT));
        assertTrue(flow.discovered(next, false, NEW_CONNECT));
        flow.stopDiscovery();
        assertEquals(PAIR, flow.pairingPort());
        assertEquals(NEW_CONNECT, flow.connectionPort());
        assertTrue(flow.beginOperation());
    }

    @Test public void invalidPortCannotStartPairingOrReconnect() {
        for (boolean reconnect : new boolean[]{false, true}) {
            PairFlow flow = new PairFlow(reconnect);
            int token = flow.beginDiscovery();
            for (int invalid : new int[]{-1, 0, 1023, 65536, Integer.MAX_VALUE}) {
                for (boolean pairing : new boolean[]{false, true}) {
                    assertFalse(flow.manual(pairing, invalid));
                    assertFalse(flow.discovered(token, pairing, invalid));
                }
            }
            assertFalse(flow.beginOperation());
            assertEquals(0, flow.pairingPort());
            assertEquals(0, flow.connectionPort());
        }
    }

    @Test public void cancelOrExpiryInvalidatesCallbacksAndPendingConfirmation() {
        for (boolean reconnect : new boolean[]{false, true}) {
            PairFlow flow = new PairFlow(reconnect);
            int token = flow.beginDiscovery();
            if (!reconnect) assertTrue(flow.manual(true, PAIR));
            assertTrue(flow.manual(false, CONNECT));
            assertTrue(flow.ready());
            flow.close();
            flow.close();
            assertFalse(flow.discovering(token));
            assertFalse(flow.discovering(flow.beginDiscovery()));
            assertFalse(flow.discovered(token, false, NEW_CONNECT));
            assertFalse(flow.manual(false, NEW_CONNECT));
            assertFalse(flow.beginOperation());
        }
    }
}
