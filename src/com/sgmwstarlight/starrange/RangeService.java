package com.sgmwstarlight.starrange;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.Locale;

public final class RangeService extends Service {
    private static final String TAG = "StarRange";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("RangeSampler");
    private final VehicleReader car = new VehicleReader();
    private Handler worker;
    private WallpaperTone wallpaper;
    private StatusContext status;
    private BluetoothCalls calls;
    private Overlay overlay;
    private TripStore store;
    private TripLog trips;
    private RangeModel model;
    private Journey journey;
    private PowerManager power;
    private Reading published;
    private volatile boolean stopped;
    private boolean reversing, foreground, assistantIcon, driveSampling;
    private double sessionRecovered;
    private long saved, goodAt, nextSample;
    private volatile String diagnostics = "waiting for vehicle";
    static volatile Reading latest = Reading.MISSING;
    // Copied for the open app window only. The overlay does not need the curve.
    static volatile Journey.Snapshot journeys;
    static volatile boolean watched;
    private SharedPreferences prefs;
    private volatile boolean widgetEnabled;
    private static final String CHANNEL = "range";

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "里程记录", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, CHANNEL).setContentTitle("里程记录")
                .setContentText("正在本机统计电耗和里程").setSmallIcon(R.drawable.ic_range)
                .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true).build();
        startForeground(27, n);
        power = getSystemService(PowerManager.class);
        thread.start();
        worker = new Handler(thread.getLooper());
        status = new StatusContext(this);
        overlay = new Overlay(this, main, () -> startActivity(new Intent(this, MainActivity.class)
                .setAction(MainActivity.SHOW_MILEAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        calls = new BluetoothCalls(this, main, overlay::setCalling);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        widgetEnabled = prefs.getBoolean("widget", true);
        prefs.registerOnSharedPreferenceChangeListener(changes);
        store = new TripStore(this);
        trips = new TripLog(getFilesDir());
        wallpaper = new WallpaperTone(this, main, worker, overlay::setTone);
        wallpaper.bind();
        for (String key : StatusContext.KEYS)
            getContentResolver().registerContentObserver(Settings.Global.getUriFor(key), false, observer);
        try {
            for (String key : StatusContext.VOICE_KEYS)
                getContentResolver().registerContentObserver(Settings.Global.getUriFor(key), false, voiceObserver);
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Voice state notifications unavailable", unavailable);
        }
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_DATE_CHANGED);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_SHUTDOWN);
        registerReceiver(screen, f);
        worker.post(() -> {
            model = store.load();
            journey = store.loadJourney();
            AutoGrant.cleanUp();
            car.connect(this, worker);
            tick.run();
        });
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    private void sample() {
        car.connect(this, worker);
        Sample s = car.sample();
        driveSampling = s.gear > 0 && s.gear != 10;
        reversing = s.gear == 14;
        assistantIcon = s.assistantIcon;
        long uptime = SystemClock.elapsedRealtime();
        if (model.accept(s)) {
            goodAt = uptime;
            if (Double.isFinite(model.flow.recovered)) sessionRecovered += model.flow.recovered;
            try {
                trips.record(s, model);
            } catch (RuntimeException e) {
                Log.w(TAG, "Trip log row skipped", e);
            }
            try {
                journey.power(Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, 1),
                        SystemClock.elapsedRealtime() - SystemClock.uptimeMillis());
                journey.record(s, model);
            } catch (RuntimeException e) {
                Log.w(TAG, "Trip statistics skipped", e);
            }
            if (watched || journeys == null) journeys = journey.snapshot(model);
            boolean save = model.important || uptime - saved > 30000;
            if (save) {
                store.save(model, journey);
                saved = uptime;
            }
            Reading next = new Reading(model);
            latest = next;
            if (!next.matches(published)) {
                published = next;
                main.post(() -> { if (!stopped) overlay.setReading(next); });
            }
            double average = model.history.average();
            diagnostics = String.format(Locale.US,
                    "soc=%.1f rawSoc=%.1f odo=%.4f gear=%d charge=%d/%d/%d power=%.3fkW out=%.2f in=%.2f " +
                    "remaining=%.2f full=%.2f learned=%.2f cycles=%d dayKm=%.3f sinceKm=%.3f hasCharge=%b " +
                    "windowKm=%.3f avg=%.2f sampleTime=%d cltc=%.1f available=%.2f rated=%.2f " +
                    "lastFull=%.2f usable=%.2f energyKm=%.2f rate=%.2f factory=%.2f historyKm=%.3f historyAvg=%.2f " +
                    "month=%d monthKm=%.3f monthKWh=%.3f widget=%b " +
                    "netWh=%.3f recoveredWh=%.3f sessionRecoveredKWh=%.4f plugged=%b",
                    s.soc, s.rawSoc, s.odo, s.gear, s.chargeState, s.chargeLamp, s.cc, s.kw, s.discharge, s.recovery,
                    model.remainingKm(), model.fullKm(), model.learnedKm, model.cycles, model.dailyKm,
                    model.sinceKm, model.hasCharge, model.energy.distance(), model.average(), s.time,
                    model.instrumentKm, model.availableKwh, model.ratedKwh, model.lastFullKwh, model.remainingKwh(),
                    model.energyKm(), model.rate(), s.factoryAvg, model.history.distance(), average,
                    model.month, model.monthlyKm, model.monthMeasured ? model.monthlyKwh : Double.NaN, widgetEnabled,
                    model.flow.net*1000, model.flow.recovered*1000, sessionRecovered, model.charging)
                    + String.format(Locale.US, "\n    trip km=%.3f minutes=%.1f kWh=%.3f regen=%.3f aux=%.3f park=%.3f bins=%d"
                    + " | since km=%.3f measured=%.3f kWh=%.3f detailKm=%.3f bins=%d | auxKw=%.2f speed=%.1f",
                    journey.trip.km, (journey.trip.end - journey.trip.start) / 60000.0, journey.trip.kwh,
                    journey.trip.regen, journey.trip.aux, journey.trip.park, journey.trip.bins.size(),
                    journey.since.km, journey.since.measuredKm, journey.since.kwh, journey.since.detailKm,
                    journey.since.bins.size(), journey.auxKw, s.speed)
                    + String.format(Locale.US, " | initial=%.1f prior=%.1f", model.initialKm, model.priorKm());
        } else if (uptime - goodAt > 5000) {
            diagnostics = "no valid sample, gear=" + s.gear + " odo=" + s.odo + " soc=" + s.soc;
            publishMissing();
        }
    }

    private void publishMissing() {
        latest = Reading.MISSING;
        if (published != Reading.MISSING) {
            published = Reading.MISSING;
            main.post(() -> { if (!stopped) overlay.setReading(Reading.MISSING); });
        }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            worker.removeCallbacks(this);
            boolean awake = power.isInteractive();
            boolean show = awake && widgetEnabled && Settings.canDrawOverlays(RangeService.this);
            boolean isHome = false, canExpand = false;
            try {
                long now = SystemClock.elapsedRealtime();
                if (now >= nextSample) {
                    // Sample short braking events on each awake tick outside Park.
                    nextSample = now + (awake ? (driveSampling ? 450 : 950) : 10000);
                    sample();
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "Sample failed", e);
                publishMissing();
            }
            if (show) {
                try {
                    canExpand = status.canExpand(reversing);
                    isHome = status.onHomePage();
                } catch (RuntimeException e) {
                    // A missing OEM setting or inaccessible usage data cannot hide the gauge.
                    Log.w(TAG, "Status context unavailable", e);
                }
            }
            boolean useWallpaper = isHome, shift = assistantIcon, details = canExpand;
            main.post(() -> {
                if (stopped) return;
                if (!foreground && useWallpaper) wallpaper.refresh();
                foreground = useWallpaper;
                // Check again after screen-on or missed firmware notifications.
                // Read on the same looper as voiceObserver so an older queued
                // vehicle sample can never undo a newer wake event.
                if (show && widgetEnabled) refreshVoice(false);
                overlay.sync(show && widgetEnabled, useWallpaper, shift, details);
            });
            if (!stopped) worker.postDelayed(this, awake ? 495 : 10000);
        }
    };

    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (p, key) -> {
        if (stopped) return;
        widgetEnabled = p.getBoolean("widget", true);
        if (!widgetEnabled) overlay.release();
        overlay.readSettings();
        if (!widgetEnabled || !overlay.wantsVoicePosition()) calls.stop();
        else refreshVoice(true);
        worker.post(tick);
    };

    private void refreshVoice(boolean urgent) {
        if (!overlay.wantsVoicePosition()) return;
        overlay.setVoice(status.voiceState());
        calls.refresh(urgent);
    }

    // Wake events must not wait behind the vehicle property sampler.
    private final ContentObserver voiceObserver = new ContentObserver(main) {
        @Override public void onChange(boolean self) {
            if (!stopped && widgetEnabled && power.isInteractive()) refreshVoice(true);
        }
    };

    private final ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean self) {
            if (!stopped) worker.post(tick);
        }
    };

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (stopped) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction()) || Intent.ACTION_SHUTDOWN.equals(intent.getAction())) {
                overlay.suppress();
                worker.post(() -> store.save(model, journey));
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) wallpaper.refresh();
            worker.post(() -> { nextSample = 0; tick.run(); });
        }
    };

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        overlay.repaint();
    }
    @Override protected void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
        if (args != null && args.length > 0 && "log".equals(args[0])) {
            int rows = 300;
            try {
                if (args.length > 1) rows = Math.max(1, Math.min(20000, Integer.parseInt(args[1])));
            } catch (NumberFormatException ignored) {
            }
            trips.print(writer, rows);
            return;
        }
        writer.println(overlay.info() + " phoneService=" + calls.state());
        writer.println(diagnostics);
    }
    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onDestroy() {
        stopped = true;
        prefs.unregisterOnSharedPreferenceChangeListener(changes);
        latest = Reading.MISSING;
        unregisterReceiver(screen);
        getContentResolver().unregisterContentObserver(observer);
        getContentResolver().unregisterContentObserver(voiceObserver);
        main.removeCallbacksAndMessages(null);
        worker.removeCallbacks(tick);
        overlay.release();
        calls.close();
        wallpaper.close();
        worker.post(() -> {
            store.save(model, journey);
            car.close();
            thread.quitSafely();
        });
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
