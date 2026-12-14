package com.github.stenzek.duckstation;

/**
 * PS1App: hands a pre-game netplay lobby decision to the emulation layer.
 *
 * The lobby (NetplayLobbyDialogFragment, shown from the game launcher before
 * any game is booted) connects the two players first. When the host presses
 * "start game" (or the guest receives GO), each side stores a Pending here and
 * boots the game; EmulationActivity consumes it once emulation is running and
 * starts the real GGPO session automatically.
 */
public final class NetplayAutoStart {

    public static final class Pending {
        public final boolean host;
        public final String nickname;
        public final String address; // host IP (guest only)
        public final String password;
        public final int port;
        public final int inputDelay;
        /** Online play: relay announce target for the host (netlobby UDP port). */
        public final String relayAddr;
        public final int relayPort;
        /** Join as watch-only spectator. */
        public final boolean spectator;

        public Pending(boolean host, String nickname, String address, String password,
                       int port, int inputDelay) {
            this(host, nickname, address, password, port, inputDelay, null, 0, false);
        }

        public Pending(boolean host, String nickname, String address, String password,
                       int port, int inputDelay, String relayAddr, int relayPort, boolean spectator) {
            this.host = host;
            this.nickname = nickname;
            this.address = address;
            this.password = password;
            this.port = port;
            this.inputDelay = inputDelay;
            this.relayAddr = relayAddr;
            this.relayPort = relayPort;
            this.spectator = spectator;
        }
    }

    private static volatile Pending sPending;

    /** Last known role label for the HUD (e.g. «میزبان» / «مهمان»). */
    private static volatile String sRoleLabel = "";

    public static void setRoleLabel(String label) {
        sRoleLabel = label == null ? "" : label;
    }

    public static String roleLabel() {
        return sRoleLabel;
    }

    public static void set(Pending pending) {
        sPending = pending;
    }

    /** Atomically takes the pending request (null if none). */
    public static Pending consume() {
        final Pending p = sPending;
        sPending = null;
        return p;
    }
}
