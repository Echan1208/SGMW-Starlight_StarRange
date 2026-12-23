package com.sgmwstarlight.starrange;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** Net pack energy for one non-plugged interval, in kWh. Positive means use. */
final class BatteryFlow {
    // Each counter advances in coarse steps. Credit a step only to the extent
    // that it has not already been counted by integrating signed pack power.
    // A negative lead is an advance: later power samples first pay it back.
    private static final class Channel {
        double lead;

        double reconcile(double integral, double counterStep, boolean sampled) {
            double before = Math.max(0, lead);
            if (!sampled) {
                if (counterStep > 0) lead = Math.max(0, lead - counterStep);
                return Math.max(0, counterStep - before);
            }
            // Delta of max(cumulative integral, cumulative meter), not their sum.
            lead += integral - counterStep;
            double delta = counterStep + Math.max(0, lead) - before;
            return Math.max(0, delta);
        }
    }

    private final Channel out = new Channel(), in = new Channel();
    double net = Double.NaN, recovered = Double.NaN;
    boolean awaitingStep, advanced;
    private long lastMeterStep;

    void reset() {
        out.lead = in.lead = 0;
        net = recovered = Double.NaN;
        awaitingStep = advanced = false;
        lastMeterStep = 0;
    }

    private static boolean plausible(double step, long ms) {
        return step >= 0 && step <= 250.0 * ms / 3600000 + 0.11;
    }

    double measure(Sample s, long ms, double previousKw, double lastOut, double lastIn) {
        awaitingStep = advanced = false;
        if (ms <= 0 || ms > 120000) {
            reset();
            return net;
        }
        boolean sampled = ms <= 5000 && Double.isFinite(previousKw) && Double.isFinite(s.kw);
        double hours = ms / 3600000.0;
        // Integrating each polarity separately also handles braking mid-sample.
        double used = sampled ? (Math.max(0, previousKw) + Math.max(0, s.kw)) * hours / 2 : 0;
        double returned = sampled ? (Math.max(0, -previousKw) + Math.max(0, -s.kw)) * hours / 2 : 0;
        double dOut = s.discharge - lastOut, dIn = s.recovery - lastIn;
        if (!plausible(dOut, ms) || !plausible(dIn, ms)) {
            // Counter restart, missing value, or an implausible jump. Keep
            // the independently measured power, never interpret a reset as regen.
            reset();
            if (!sampled) return net;
            recovered = returned;
            net = used - returned;
            return net;
        }
        advanced = dOut > 0 || dIn > 0;
        if (advanced) lastMeterStep = s.time;
        if (!sampled && (lastMeterStep == 0 || s.time - lastMeterStep > 120000)) {
            awaitingStep = true;
            net = recovered = Double.NaN;
            return net;
        }
        used = out.reconcile(used, dOut, sampled);
        recovered = in.reconcile(returned, dIn, sampled);
        net = used - recovered;
        return net;
    }

    void write(DataOutput dst) throws IOException {
        dst.writeDouble(out.lead);
        dst.writeDouble(in.lead);
    }

    void read(DataInput src) throws IOException {
        out.lead = src.readDouble();
        in.lead = src.readDouble();
        if (!Double.isFinite(out.lead) || !Double.isFinite(in.lead))
            throw new IOException("invalid energy balance");
    }
}
