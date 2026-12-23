package com.sgmwstarlight.starrange;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public final class Boot extends BroadcastReceiver {
    static void startIfEnabled(Context c) {
        if (!c.getSharedPreferences("settings", 0).getBoolean("enabled", true)) return;
        Intent i = new Intent(c, RangeService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }
    @Override public void onReceive(Context c, Intent i) {
        android.util.Log.i("StarRange", "Startup broadcast " + i.getAction());
        startIfEnabled(c);
    }
}
