package com.sgmwstarlight.starrange;

import android.car.Car;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import android.content.Context;
import android.os.Handler;
import android.util.Log;

/** Read-only F511C properties. Generic Android EV levels and PERF_ODOMETER are placeholders here. */
final class VehicleReader {
    private Car car;
    private volatile CarPropertyManager properties;
    private boolean warned;
    private volatile boolean closed;
    private double lastFactory = Double.NaN;
    private double ratedKwh = Double.NaN;
    private long lastCheck;

    void connect(Context context, Handler handler) {
        if (closed || car != null) return;
        try {
            car = Car.createCar(context, handler, 0, (c, ready) -> {
                if (closed) return;
                properties = ready ? (CarPropertyManager)c.getCarManager(Car.PROPERTY_SERVICE) : null;
                Log.i("StarRange", "Vehicle data service ready=" + ready);
            });
        } catch (RuntimeException | LinkageError e) {
            warn(e);
        }
    }

    void close() {
        closed = true;
        if (car != null) car.disconnect();
        properties = null;
    }

    private void warn(Throwable e) {
        if (!warned) Log.w("StarRange", "Vehicle read unavailable", e);
        warned = true;
    }

    private double read(int id, double lo, double hi) {
        CarPropertyManager p = properties;
        if (p == null) return Double.NaN;
        try {
            CarPropertyValue<?> v = p.getProperty(id, 0);
            if (v != null && v.getStatus() == CarPropertyValue.STATUS_AVAILABLE
                    && v.getValue() instanceof Number) {
                double n = ((Number)v.getValue()).doubleValue();
                if (n >= lo && n <= hi) return n;
            }
        } catch (RuntimeException e) {
            warn(e);
        }
        return Double.NaN;
    }

    private int state(int id, int max) {
        double value = read(id, 0, max);
        return Double.isNaN(value) ? -1 : (int)value;
    }

    Sample sample() {
        Sample s = new Sample();
        s.time = System.currentTimeMillis();
        s.gear = state(557842502, 14);
        // Same indicator conditions used by the OEM status bar in its 440..622 slot.
        s.assistantIcon = state(557843376, 7) == 1 || state(557843377, 7) == 2
                || state(557843381, 7) == 2 || state(557843380, 7) == 2;
        s.instrumentKm = read(559939673, 0, 700); // EV_REMAINING_ODOMETER
        if (properties == null || state(557842587, 1) != 0) return s;
        s.odo = read(559939738, 0, 2000000);
        s.soc = read(559939647, 0, 100);   // POWER_BATTERY_SOC, same value as vehicle settings
        s.rawSoc = read(559939602, 0, 100);
        if (!Double.isFinite(s.soc)) s.soc = s.rawSoc;
        if (s.soc == 0 && s.rawSoc > 8) s.soc = Double.NaN; // bus initialization
        s.chargeState = state(557842451, 3);
        s.chargeLamp = state(557842501, 2);
        s.cc = state(557842559, 3);
        if (state(557842445, 1) == 0 && state(557842447, 1) == 0) {
            s.kw = read(559939598, -900, 900) * read(559939600, 100, 600) / 1000;
        }
        // VEHICLE_SPEED_AVERAGE_DRIVEN_ABS, the only live speed on this car.
        if (s.gear > 0 && s.gear != 10) s.speed = read(559940320, 0, 400);
        s.discharge = read(559939606, 0, 10000);
        s.recovery = read(559939607, 0, 10000);
        if (s.time - lastCheck > 15000 || s.time < lastCheck) {
            lastFactory = read(559939700, 0.1, 99.9);
            ratedKwh = read(559939605, 10, 120);
            lastCheck = s.time;
        }
        s.ratedKwh = ratedKwh;
        s.availableKwh = read(559939601, 0, 120);
        s.factoryAvg = lastFactory;
        return s;
    }
}
