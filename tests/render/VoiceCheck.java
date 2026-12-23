package com.sgmwstarlight.starrange;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Insets;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import java.lang.reflect.Proxy;
import java.util.HashMap;

/** Exercise the real overlay and its timers without creating any on-screen
 *  windows, changing firmware settings, or activating the microphone. */
final class VoiceCheck extends ContextWrapper {
    private final HashMap<String,View> views = new HashMap<>();
    private final WindowManager windows;
    private Overlay overlay;
    private int opened;
    private int gaugeLayouts;

    VoiceCheck(Context c) {
        super(c);
        windows = (WindowManager) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{WindowManager.class}, (proxy, method, args) -> {
            View v = (View)args[0];
            if (method.getName().equals("removeViewImmediate")) {
                if (!views.values().remove(v)) throw new AssertionError("removing detached view");
            } else {
                WindowManager.LayoutParams p = (WindowManager.LayoutParams)args[1];
                String name = p.getTitle().toString();
                if (method.getName().equals("addView") && views.put(name,v)!=null)
                    throw new AssertionError("duplicate "+name);
                if (name.equals("StarRangeBatteryRail")) {
                    if (p.type!=WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY ||
                            (p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)==0 ||
                            p.x!=0 || p.y!=0 || p.width!=88 || p.height!=990 ||
                            p.getFitInsetsTypes()!=0 || p.alpha>=0.8f || p.alpha<=0f)
                        throw new AssertionError("invalid rail window");
                }
                if (name.equals("StarRangeGauge") && v instanceof SideGauge) {
                    if (p.x+p.width/2!=44 || 236-(p.y+p.height/2)!=116 || p.y<80 || p.y+p.height>192 ||
                            (p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)!=0 ||
                            !views.containsKey("StarRangeBatteryRail"))
                        throw new AssertionError("sidebar button mismatch");
                } else if (name.equals("StarRangeGauge")) {
                    gaugeLayouts++;
                    if (p.x!=124 || p.y!=16 || p.width!=300 || p.height!=48)
                        throw new AssertionError("voice bounds mismatch");
                    if ((p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)!=0 || p.alpha!=1f)
                        throw new AssertionError("system would dim the cover");
                }
            }
            return null;
        });
    }

    @Override public Object getSystemService(String name) {
        return WINDOW_SERVICE.equals(name) ? windows : super.getSystemService(name);
    }

    private void expect(boolean pill,boolean card) {
        if (views.containsKey("StarRangeGauge")!=pill || views.containsKey("StarRangeDetails")!=card)
            throw new AssertionError(overlay.info());
    }

    private void verifyMiniCamera() {
        View chip=views.get("StarRangeGauge");
        int before=gaugeLayouts;
        chip.performClick();
        expect(true,true);
        overlay.sync(true,true,false,BarVisibility.canExpand(false,0,1,0));
        expect(true,false);
        if (chip.isEnabled() || chip.getAlpha()!=1f || chip!=views.get("StarRangeGauge"))
            throw new AssertionError("AVM should only disable interaction");
        long time=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent e=MotionEvent.obtain(time,time,action,100,24,0);
            try {
                if (!chip.dispatchTouchEvent(e)) throw new AssertionError("tap reached hidden voice window");
            } finally { e.recycle(); }
        }
        chip.performClick();
        expect(true,false);
        overlay.sync(true,true,false,true);
        if (!chip.isEnabled() || gaugeLayouts!=before)
            throw new AssertionError("mini camera should not change cover window parameters");
        chip.performClick();
        expect(true,true);
        chip.performClick();
        expect(true,false);
    }

    private void bars(boolean top,int left,int bottom) {
        views.get("StarRangeBarObserver").dispatchApplyWindowInsets(new WindowInsets.Builder()
                .setVisible(WindowInsets.Type.statusBars(),top)
                .setVisible(WindowInsets.Type.navigationBars(),left!=0 || bottom!=0)
                .setInsets(WindowInsets.Type.navigationBars(),Insets.of(left,0,0,bottom)).build());
        overlay.sync(true,true,false,true);
    }

    private void verifySideMode() {
        getSharedPreferences("settings",0).edit().putBoolean("sidebar",true).apply();
        overlay.readSettings();
        overlay.sync(true,true,false,true);
        bars(true,88,88);
        expect(true,false);
        if (overlay.wantsVoicePosition()) throw new AssertionError("sidebar using voice slot");
        View rail=views.get("StarRangeBatteryRail"), dial=views.get("StarRangeGauge");
        bars(false,88,88);
        expect(true,false);
        views.get("StarRangeGauge").performClick();
        expect(true,true);
        bars(true,88,0);
        expect(true,true);
        if (views.get("StarRangeBatteryRail")!=rail || views.get("StarRangeGauge")!=dial)
            throw new AssertionError("unrelated bar change reset the charging animation");
        bars(true,0,88);
        expect(false,false);
        if (views.size()!=1) throw new AssertionError("orphaned rail");
        bars(false,0,0);
        expect(false,false);
        bars(false,88,0);
        expect(true,false);
        bars(true,88,88);
        expect(true,false);
        getSharedPreferences("settings",0).edit().putBoolean("sidebar",false).apply();
        overlay.readSettings();
        overlay.setVoice(BarVisibility.Voice.IDLE);
        expect(true,false);
        if (!overlay.wantsVoicePosition() || views.containsKey("StarRangeBatteryRail"))
            throw new AssertionError("restore cover after sidebar");
    }

    void run(Instrumentation test) {
        test.runOnMainSync(() -> {
            getSharedPreferences("settings",0).edit().putBoolean("coverVoice",true).apply();
            overlay = new Overlay(this,new Handler(Looper.getMainLooper()),()->opened++);
            overlay.setVoice(BarVisibility.Voice.IDLE);
            overlay.sync(true,false,false,true);
            expect(false,false);
            views.get("StarRangeBarObserver").dispatchApplyWindowInsets(new WindowInsets.Builder()
                    .setVisible(WindowInsets.Type.statusBars(),true).build());
        });
        test.runOnMainSync(() -> {
            expect(true,false);
            verifyMiniCamera();
            verifySideMode();
            views.get("StarRangeGauge").performClick();
            expect(true,true);
            overlay.setVoice(BarVisibility.Voice.AWAKE);
            expect(false,false);
            overlay.setVoice(BarVisibility.Voice.IDLE);
            expect(false,false);
            overlay.setVoice(BarVisibility.Voice.AWAKE);
            overlay.sync(true,true,true,false);
        });
        SystemClock.sleep(350);
        test.runOnMainSync(() -> {
            expect(false,false);
            overlay.setVoice(BarVisibility.Voice.IDLE);
        });
        SystemClock.sleep(350);
        test.runOnMainSync(() -> {
            expect(true,false);
            if (opened!=0) throw new AssertionError("voice should never launch mileage");
            if (views.get("StarRangeGauge").isEnabled())
                throw new AssertionError("cover restored while camera is still open");
            overlay.sync(true,true,false,true);
            views.get("StarRangeGauge").performClick();
            views.get("StarRangeDetails").performClick();
            expect(true,false);
            if (opened!=1) throw new AssertionError("card navigation after wake");
            if (views.get("StarRangeGauge").isLongClickable()) throw new AssertionError("unexpected long press");
            views.get("StarRangeGauge").performClick();
            expect(true,true);
            overlay.setCalling(true);
            expect(false,false);
            overlay.setCalling(false);
            expect(true,false);
            overlay.setVoice(BarVisibility.Voice.OCCUPIED);
            overlay.setCalling(true);
            expect(false,false);
        });
        SystemClock.sleep(5300);
        test.runOnMainSync(() -> {
            overlay.setCalling(true);
            overlay.sync(true,true,false,true);
            expect(false,false);
        });
        SystemClock.sleep(5000);
        test.runOnMainSync(() -> {
            expect(true,false);
            overlay.setCalling(true);
            expect(true,false);
            overlay.setVoice(BarVisibility.Voice.AWAKE);
            expect(false,false);
            overlay.release();
            if (!views.isEmpty()) throw new AssertionError("window leak");
        });
    }

    String phoneSdk(Instrumentation test) {
        android.os.Handler main = new android.os.Handler(Looper.getMainLooper());
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        BluetoothCalls calls = new BluetoothCalls(this, main, active -> ready.countDown());
        test.runOnMainSync(() -> calls.refresh(true));
        String[] state = {"off"};
        try {
            ready.await(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            test.runOnMainSync(() -> {
                state[0] = calls.state();
                calls.close();
            });
        }
        return state[0];
    }
}
