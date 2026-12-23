package com.sgmwstarlight.starrange;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Process;
import android.provider.Settings;

/** Only use foreground information for tint, never to gate visibility or store app history. */
final class StatusContext {
    static final String[] KEYS = {"start_launcher_page", "launcher_edit_mode", "avm_state",
            "gear_state", "isInApaActivity"};
    static final String[] VOICE_KEYS = {"VOICE_IS_WAKE_UP", "VOICE_UI_IS_SHOWING", "hide_voice_systemuibar"};
    private static final String HOME = "com.sgmw.launcher";
    private final UsageStatsManager usage;
    private final Context context;
    private long previous;
    private boolean home;

    StatusContext(Context c) {
        context = c;
        usage = c.getSystemService(UsageStatsManager.class);
    }

    static boolean access(Context c) {
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        try {
            return ops != null && ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (SecurityException unavailable) {
            return false;
        }
    }

    private int setting(String key, int fallback) {
        return Settings.Global.getInt(context.getContentResolver(), key, fallback);
    }

    BarVisibility.Voice voiceState() {
        try {
            return BarVisibility.voice(setting(VOICE_KEYS[0], -1), setting(VOICE_KEYS[1], -1),
                    setting(VOICE_KEYS[2], -1));
        } catch (RuntimeException unavailable) {
            return BarVisibility.Voice.UNKNOWN;
        }
    }

    // The AVM can be a small floating window while SystemUI is still fully visible.
    // Vehicle state only protects the area BELOW the status bar from an open card.
    boolean canExpand(boolean reversing) {
        return BarVisibility.canExpand(reversing, setting(KEYS[2], 1), setting(KEYS[3], 1), setting(KEYS[4], 0));
    }

    boolean onHomePage() {
        if (usage == null || !access(context)) {
            previous = 0;
            return false;
        }
        long now = System.currentTimeMillis();
        boolean initial = previous == 0 || now < previous || now - previous > 60000;
        long from = initial ? now - 86400000 : previous - 2000;
        if (initial) home = false;
        UsageEvents events = usage.queryEvents(from, now + 1);
        if (events == null) return false;
        UsageEvents.Event event = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            if (event.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) {
                home = HOME.equals(event.getPackageName())
                        && (HOME + ".MainActivity").equals(event.getClassName());
            } else if (event.getEventType() == UsageEvents.Event.ACTIVITY_PAUSED
                    && HOME.equals(event.getPackageName())
                    && (HOME + ".MainActivity").equals(event.getClassName())) {
                home = false;
            }
        }
        previous = now;
        return home && setting(KEYS[0], 0) == 0 && setting(KEYS[1], 0) == 0;
    }
}
