package com.sgmwstarlight.starrange;

import java.util.function.LongSupplier;

/** View-independent policy. A small camera view can coexist with the status bar. */
final class BarVisibility {
    private static final long CALL_PREVIEW_MS = 10000;
    private final LongSupplier elapsed;
    private long phoneUntil;

    BarVisibility(LongSupplier elapsed) { this.elapsed = elapsed; }

    // One monotonic deadline per call, independent of voice animations,
    // repeated samples, status-bar visibility and opening the details card.
    boolean inCall() { return phoneUntil != 0; }
    long callWait() { return Math.max(0, phoneUntil - elapsed.getAsLong()); }
    boolean setCalling(boolean active) {
        if (active == inCall()) return false;
        phoneUntil = active ? elapsed.getAsLong() + CALL_PREVIEW_MS : 0;
        return true;
    }

    // F511C has a shared 300 x 48 slot. Calls, charging and other system
    // cards can take it over even when the status bar is still visible.
    enum Voice { UNKNOWN, IDLE, AWAKE, OCCUPIED }
    static Voice voice(int wake, int showing, int hidden) {
        if (wake == 1) return Voice.AWAKE;
        if (hidden == 1 || showing == 0) return Voice.OCCUPIED;
        return wake == 0 && showing == 1 && hidden == 0 ? Voice.IDLE : Voice.UNKNOWN;
    }

    boolean enabled, systemBar, sidebar, detailsAllowed;
    int leftInset;
    boolean cover, yielding;
    Voice voice = Voice.UNKNOWN;

    // If the firmware doesn't publish a usable wake state, stay beside voice.
    boolean overVoice() { return !sidebar && cover && voice != Voice.UNKNOWN; }
    // Android 13 dims non-touchable system alert windows to 0.8 opacity.
    // A solid cover must also prevent taps from reaching the hidden voice UI.
    boolean passTouchesThrough() { return !sidebar && !detailsAllowed && !overVoice(); }
    int left(boolean assist) { return overVoice() ? 124 : assist ? 642 : 444; }
    boolean gauge() {
        if (!enabled) return false;
        if (sidebar) return leftInset>0;
        if (!systemBar) return false;
        if (!overVoice()) return true;
        if (voice == Voice.AWAKE || yielding) return false;
        // The OEM can keep its phone card in the same slot for the entire
        // call. Ignore that occupancy only after a confirmed call's preview.
        return inCall() ? callWait() == 0 : voice == Voice.IDLE;
    }
    boolean card() { return gauge() && detailsAllowed; }

    static boolean canExpand(boolean reversing, int avm, int gear, int parking) {
        return !reversing && avm == 1 && gear == 1 && parking == 0;
    }
}
