package dev.round.wristback;

/** Main-thread state for one user action. Port numbers never survive this screen. */
final class PairFlow {
    final boolean reconnect;
    private int pair, connection, generation;
    // Read also by queued socket probes. A stopped search has no valid token.
    private volatile int searchToken;
    private boolean manualPair, manualConnection, started, closed;

    PairFlow(boolean reconnect) { this.reconnect = reconnect; }

    int beginDiscovery() {
        if (!closed && !started) {
            if (!manualPair) pair = 0;
            if (!manualConnection) connection = 0;
            searchToken = ++generation;
        }
        return searchToken;
    }

    void stopDiscovery() { searchToken = 0; }

    boolean discovering(int token) { return token != 0 && token == searchToken; }

    boolean discovered(int token, boolean pairing, int port) {
        if (!discovering(token) || (pairing ? pair : connection) != 0) return false;
        return accept(pairing, port, false);
    }

    boolean manual(boolean pairing, int port) { return accept(pairing, port, true); }

    private boolean accept(boolean pairing, int port, boolean manual) {
        if (closed || started || port < 1024 || port > 65535) return false;
        if (pairing) {
            if (reconnect || port == connection) return false;
            pair = port;
            manualPair = manual;
        } else {
            if (port == pair) return false;
            connection = port;
            manualConnection = manual;
        }
        return true;
    }

    int pairingPort() { return pair; }
    int connectionPort() { return connection; }
    boolean ready() { return connection != 0 && (reconnect || pair != 0); }

    boolean beginOperation() {
        if (closed || started || !ready()) return false;
        stopDiscovery();
        started = true;
        return true;
    }

    void close() {
        closed = true;
        stopDiscovery();
    }
}
