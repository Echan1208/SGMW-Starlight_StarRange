package com.sgmwstarlight.starrange;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** Distance-weighted consumption across trips. Only scalar state is persisted. */
final class EnergyHistory {
    static final double MEMORY_KM = 1000;
    private static final double MIN_KM = 10;
    private double km, netKwh, waitingKwh;
    private double fullKwh = Double.NaN, ratedKwh = Double.NaN;

    double distance() { return km; }
    double average() {
        if (km < MIN_KM) return Double.NaN;
        double rate = 100 * netKwh / Math.min(km, MEMORY_KM);
        return rate >= 3 && rate <= 100 ? rate : Double.NaN;
    }

    void add(double travel, double net, boolean park) {
        if (!Double.isFinite(travel) || travel < 0 || !Double.isFinite(net)) return;
        if (travel == 0) {
            // Include traffic lights and auxiliary loads with the next moving sample.
            // Time spent in P (e.g. using the screen while parked) is not driving.
            if (!park) waitingKwh += net;
            return;
        }
        double covered = Math.min(km, MEMORY_KM) + travel;
        netKwh += net + waitingKwh;
        waitingKwh = 0;
        // Gradually retire older observations so changes in season or driving style
        // still matter after many years. Never count overlapping 50 km windows.
        if (covered > MEMORY_KM) netKwh *= MEMORY_KM / covered;
        km += travel;
    }

    void chargeBoundary() { waitingKwh = 0; }

    void capacity(double rated, double justFilled) {
        if (validCapacity(rated)) ratedKwh = rated;
        if (validCapacity(justFilled)) {
            fullKwh = Double.isFinite(fullKwh)
                    ? fullKwh + 0.25 * (justFilled - fullKwh) : justFilled;
        }
    }

    /** Usable energy at a completed 100% charge, smoothed over fills. NaN until observed. */
    double fullKwh() { return fullKwh; }

    /** Distance that backs average(), capped at the fading memory. 0 while too short. */
    double evidence() { return Double.isFinite(average()) ? Math.min(km, MEMORY_KM) : 0; }

    private static boolean validCapacity(double value) { return value > 0 && value <= 120; }

    void write(DataOutput out) throws IOException {
        out.writeDouble(km); out.writeDouble(netKwh); out.writeDouble(waitingKwh);
        out.writeDouble(fullKwh); out.writeDouble(ratedKwh);
    }

    void read(DataInput in) throws IOException {
        km = in.readDouble(); netKwh = in.readDouble(); waitingKwh = in.readDouble();
        fullKwh = in.readDouble(); ratedKwh = in.readDouble();
        if (!(km >= 0 && km <= 2000000 && Double.isFinite(netKwh) && Double.isFinite(waitingKwh))
                || !(Double.isNaN(fullKwh) || validCapacity(fullKwh))
                || !(Double.isNaN(ratedKwh) || validCapacity(ratedKwh))) {
            throw new IOException("bad energy history");
        }
    }
}
