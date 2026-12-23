package com.sgmwstarlight.starrange;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;

/** Only the selected range button and its open details card accept touches. */
final class Overlay {
    private final WindowManager wm;
    private final Context context;
    private final Handler main;
    private final Runnable launchMileage;
    private final SharedPreferences prefs;
    private final GaugeView chip, card;
    private final SideGauge dial;
    private final SideGauge.Track rail;
    private boolean railAttached;
    private final Runnable close = this::hideCard;
    private final Runnable clearHint = () -> setHint(false);
    private Reading reading = Reading.MISSING;
    private View observer;
    private int tone = -1;
    private boolean shown, expanded, cltc, onHome, attached, hint;
    private final BarVisibility visibility = new BarVisibility(SystemClock::elapsedRealtime);
    private final Runnable afterCallPreview = this::updateVisibility;
    private static final int TOP = 16, DETAILS_TOP = 80;
    private boolean assist;
    private int left = visibility.left(false);
    private final Runnable returnToSlot = () -> {
        visibility.yielding = false;
        updateVisibility();
    };

    Overlay(Context context, Handler main, Runnable launchMileage) {
        this.context = context;
        this.main = main;
        this.launchMileage = launchMileage;
        prefs = context.getSharedPreferences("settings", 0);
        wm = context.getSystemService(WindowManager.class);
        chip = new GaugeView(context, false);
        dial = new SideGauge(context, false);
        rail = new SideGauge.Track(context);
        card = new GaugeView(context, true);
        View.OnClickListener toggle = v -> { if (expanded) hideCard(); else showCard(); };
        chip.setOnClickListener(toggle);
        dial.setOnClickListener(toggle);
        card.onModeSelected(this::selectMode);
        card.setOnClickListener(v -> openMileage());
        card.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                float x = event.getRawX(), y = event.getRawY();
                int top = visibility.sidebar ? SideGauge.TOP : TOP;
                if (x < left || x >= left + buttonWidth() || y < top || y >= top + buttonHeight())
                    hideCard();
                return true;
            }
            return false;
        });
        readSettings();
    }

    private View button() { return visibility.sidebar ? dial : chip; }
    private int buttonWidth() { return visibility.sidebar ? SideGauge.SIZE : GaugeView.WIDTH; }
    private int buttonHeight() { return visibility.sidebar ? SideGauge.SIZE : GaugeView.HEIGHT; }

    private void openMileage() {
        if (!expanded || !visibility.card()) return;
        hideCard();
        try {
            launchMileage.run();
        } catch (RuntimeException e) {
            Log.w("StarRange", "Cannot open mileage page", e);
        }
    }

    private void selectMode(boolean instrument) {
        if (!expanded || !visibility.card()) return;
        prefs.edit().putBoolean("cltc", instrument).apply();
        // A repeated selection is still a request to see the explanation.
        main.removeCallbacks(clearHint);
        main.removeCallbacks(close);
        setHint(true);
        card.announceForAccessibility(Reading.message(instrument));
        main.postDelayed(clearHint, 5000);
        main.postDelayed(close, 10000);
    }

    private void setHint(boolean visible) {
        if (!expanded || hint == visible) return;
        hint = visible;
        wm.updateViewLayout(card, params(true));
    }

    void readSettings() {
        cltc = prefs.getBoolean("cltc", false);
        chip.setCapsule(prefs.getBoolean("capsule", false));
        boolean sidebar = prefs.getBoolean("sidebar", false);
        boolean cover = !sidebar && prefs.getBoolean("coverVoice", false);
        if (sidebar != visibility.sidebar || cover != visibility.cover) {
            if (sidebar != visibility.sidebar) {
                detachGauge();
                // Set the current level while detached. Switching back after a
                // long absence must not animate from a stale battery reading.
                if (sidebar) rail.update(reading.soc,whiteText(),reading.charging);
            }
            cancelYield();
            visibility.sidebar = sidebar;
            visibility.cover = cover;
            visibility.voice = BarVisibility.Voice.UNKNOWN;
            // RangeService refreshes voice immediately after preferences change.
            // Await that state (or the next sync for an unknown firmware)
            // before attaching a newly selected cover at the wrong position.
            if (!cover || attached) position(false);
        }
        repaint();
    }

    boolean wantsVoicePosition() { return visibility.cover; }

    private void cancelYield() {
        main.removeCallbacks(returnToSlot);
        visibility.yielding = false;
    }

    void setCalling(boolean active) {
        if (!visibility.setCalling(active)) return;
        main.removeCallbacks(afterCallPreview);
        if (active) main.postDelayed(afterCallPreview, visibility.callWait());
        updateVisibility();
    }

    void setVoice(BarVisibility.Voice state) {
        if (!visibility.cover || state == visibility.voice) return;
        BarVisibility.Voice before = visibility.voice;
        visibility.voice = state;
        cancelYield();
        // Let the original window finish its return animation. A new wake
        // cancels this callback without ever flashing the mileage pill.
        if (state == BarVisibility.Voice.IDLE && before != BarVisibility.Voice.UNKNOWN
                && (!visibility.inCall() || before == BarVisibility.Voice.AWAKE)) {
            visibility.yielding = true;
            main.postDelayed(returnToSlot, 250);
        }
        position(false);
    }

    private LayoutParams params(boolean details) {
        LayoutParams p = new LayoutParams(
                details ? GaugeView.CARD_WIDTH : buttonWidth(),
                details ? (hint ? GaugeView.CARD_WITH_HINT : GaugeView.CARD_HEIGHT) : buttonHeight(),
                LayoutParams.TYPE_SYSTEM_ALERT, LayoutParams.FLAG_NOT_FOCUSABLE
                    | LayoutParams.FLAG_NOT_TOUCH_MODAL | LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | LayoutParams.FLAG_LAYOUT_NO_LIMITS | LayoutParams.FLAG_HARDWARE_ACCELERATED
                    | (details ? LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH : 0)
                    | (!details && visibility.passTouchesThrough() ? LayoutParams.FLAG_NOT_TOUCHABLE : 0),
                PixelFormat.TRANSLUCENT);
        p.setTitle(details ? "StarRangeDetails" : "StarRangeGauge");
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (visibility.sidebar) {
            p.x = details ? SideGauge.CARD_LEFT : SideGauge.LEFT;
            p.y = details ? SideGauge.CARD_TOP : SideGauge.TOP;
            p.setFitInsetsTypes(0);
        } else {
            p.x = left;
            p.y = details ? DETAILS_TOP : TOP;
            p.setFitInsetsTypes(WindowInsets.Type.navigationBars() | WindowInsets.Type.captionBar());
            p.setFitInsetsIgnoringVisibility(true);
        }
        return p;
    }

    // Unlike the button, the fill must be *below* the stock shortcuts. Never
    // put a full-height alert above the navigation bar, even as a fallback.
    private LayoutParams railParams() {
        LayoutParams p = new LayoutParams(SideGauge.WIDTH, SideGauge.HEIGHT,
                LayoutParams.TYPE_APPLICATION_OVERLAY, LayoutParams.FLAG_NOT_FOCUSABLE
                    | LayoutParams.FLAG_NOT_TOUCH_MODAL | LayoutParams.FLAG_NOT_TOUCHABLE
                    | LayoutParams.FLAG_LAYOUT_IN_SCREEN | LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        p.setTitle("StarRangeBatteryRail");
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.alpha = SideGauge.TRACK_ALPHA;
        p.setFitInsetsTypes(0);
        return p;
    }

    private void showCard() {
        if (!shown || expanded || !visibility.card()) return;
        try {
            card.setAlpha(0);
            card.setTranslationY(-6);
            wm.addView(card, params(true));
            expanded = true;
            card.animate().alpha(1).translationY(0).setDuration(140).start();
            main.postDelayed(close, 10000);
        } catch (RuntimeException e) { Log.w("StarRange", "Detail window unavailable", e); }
    }

    private void hideCard() {
        main.removeCallbacks(close);
        main.removeCallbacks(clearHint);
        hint = false;
        if (!expanded) return;
        expanded = false;
        card.animate().cancel();
        remove(card);
    }

    private void remove(View v) {
        try { wm.removeViewImmediate(v); }
        catch (IllegalArgumentException ignored) { /* already detached */ }
    }

    private void detachGauge() {
        hideCard();
        if (attached) remove(button());
        if (railAttached) remove(rail);
        shown = attached = railAttached = false;
    }

    // The alert layer lies above SystemUI. Observe insets from an ordinary overlay
    // below SystemUI, which continues receiving changes while the chip is invisible.
    private void observeBar() {
        if (observer != null) return;
        View v = new View(context);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setOnApplyWindowInsetsListener((source, insets) -> {
            if (source == observer) {
                boolean next = insets.isVisible(WindowInsets.Type.statusBars());
                // The bottom dock and the left shortcuts both count as navigation bars.
                int leftInset = insets.getInsets(WindowInsets.Type.navigationBars()).left;
                if (next != visibility.systemBar || leftInset != visibility.leftInset) {
                    visibility.systemBar = next;
                    visibility.leftInset = leftInset;
                    main.post(this::updateVisibility);
                }
            }
            return insets;
        });
        // Cross the inner edge of the shortcut column by one pixel. A point
        // wholly inside it cannot distinguish a left inset from a top inset.
        LayoutParams p = new LayoutParams(SideGauge.WIDTH+1, 1, LayoutParams.TYPE_APPLICATION_OVERLAY,
                LayoutParams.FLAG_NOT_TOUCHABLE | LayoutParams.FLAG_NOT_FOCUSABLE
                    | LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSPARENT);
        p.setFitInsetsTypes(0);
        p.alpha = 0f;
        p.setTitle("StarRangeBarObserver");
        p.gravity = Gravity.LEFT | Gravity.TOP;
        p.y = 540;
        try {
            observer = v;
            wm.addView(v, p);
            v.requestApplyInsets();
        } catch (RuntimeException e) {
            observer = null;
            Log.w("StarRange", "Cannot observe SystemUI", e);
        }
    }

    void sync(boolean show, boolean home, boolean assistantIcon, boolean detailsAllowed) {
        boolean wasPassThrough = visibility.passTouchesThrough();
        visibility.enabled = show;
        visibility.detailsAllowed = detailsAllowed;
        // Disable the click on the view itself. During AVM the cover keeps
        // its original window, solid pixels and 300 x 48 touch bounds.
        chip.setEnabled(detailsAllowed);
        dial.setEnabled(detailsAllowed);
        if (!visibility.card() && expanded) hideCard();
        if (show) observeBar();
        if (home != onHome) {
            onHome = home;
            repaint();
        }
        assist = assistantIcon;
        position(wasPassThrough != visibility.passTouchesThrough());
    }

    private void position(boolean touchChanged) {
        int x = visibility.sidebar ? SideGauge.LEFT : visibility.left(assist);
        chip.setSolidBackground(visibility.overVoice());
        card.setSolidBackground(visibility.overVoice() || visibility.sidebar);
        if (x != left || touchChanged) {
            left = x;
            hideCard();
            if (attached && (visibility.gauge() || !visibility.overVoice()))
                wm.updateViewLayout(button(), params(false));
        }
        updateVisibility();
    }

    void suppress() {
        visibility.enabled = false;
        updateVisibility();
    }

    private void updateVisibility() {
        boolean visible = visibility.gauge();
        if (!visible && (visibility.overVoice() || visibility.sidebar)) {
            // Give the OEM both its pixels and its whole touch target back.
            // The independent status-bar observer stays registered.
            if (attached || railAttached || expanded) detachGauge();
            return;
        }
        if (visible && !attached) {
            try {
                if (visibility.sidebar) {
                    wm.addView(rail, railParams());
                    railAttached = true;
                }
                button().setVisibility(View.VISIBLE);
                wm.addView(button(), params(false));
                attached = true;
            } catch (RuntimeException e) {
                detachGauge();
                Log.w("StarRange", "Gauge unavailable", e);
                return;
            }
        }
        if (shown == visible) return;
        if (!visible) hideCard();
        // Keep the same window and the same independent observer across fullscreen
        // transitions. Camera state never overrides the system status-bar insets.
        button().setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        shown = visible;
    }

    void release() {
        cancelYield();
        main.removeCallbacks(afterCallPreview);
        visibility.setCalling(false);
        visibility.enabled = false;
        detachGauge();
        if (observer != null) {
            observer.setOnApplyWindowInsetsListener(null);
            remove(observer);
            observer = null;
            visibility.systemBar = false;
            visibility.leftInset = 0;
        }
    }

    void setReading(Reading next) {
        reading = next;
        repaint();
    }

    void setTone(int mode) {
        tone = mode;
        repaint();
    }

    private boolean whiteText() {
        int ui = context.getResources().getConfiguration().uiMode;
        if (onHome && tone >= 0) return tone == 1;
        return (ui & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    void repaint() {
        boolean white = whiteText();
        if (visibility.sidebar) {
            dial.update(reading, white, cltc);
            rail.update(reading.soc,white,reading.charging);
        } else {
            chip.update(reading, white, cltc);
        }
        card.update(reading, white, cltc);
    }

    String info() {
        return "visible=" + shown + " expanded=" + expanded + " bar=" + visibility.systemBar
                + " home=" + onHome + " wallpaperMode=" + tone + " white=" + whiteText()
                + " mode=" + (cltc ? "CLTC" : "estimated") + " displayKm=" + reading.distance(cltc)
                + " hint=" + hint
                + " x=" + left + " canExpand=" + visibility.card() + " attached=" + attached
                + " style=" + (visibility.sidebar ? "sidebar" : chip.isCapsule() ? "capsule" : "normal")
                + " rail=" + railAttached + " nav=" + (visibility.leftInset>0)
                + " leftInset=" + visibility.leftInset
                + " coverVoice=" + visibility.cover + " voice=" + visibility.voice
                + " yielding=" + visibility.yielding + " solid=" + visibility.overVoice()
                + " passThrough=" + visibility.passTouchesThrough()
                + " btCall=" + visibility.inCall() + " callWaitMs=" + visibility.callWait();
    }
}
