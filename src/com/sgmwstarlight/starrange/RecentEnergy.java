package com.sgmwstarlight.starrange;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayDeque;

/** A rolling distance window. The values include aux loads and retain negative (regen) intervals. */
final class RecentEnergy {
    static final int WINDOW = 50;
    static final int MIN_KM = 3;
    private static final class Bucket {
        double km, kwh, measuredKm;
    }
    private final ArrayDeque<Bucket> bins = new ArrayDeque<>();

    void add(double km, double kwh) {
        if (km < 0 || !Double.isFinite(km)) return;
        boolean measured = Double.isFinite(kwh);
        // A long gap is not a zero-energy journey. Rebuild from the next valid
        // readings instead of hiding recent consumption for an entire 50 km.
        if (!measured && km >= 0.25) {
            bins.clear();
            return;
        }
        if (km >= WINDOW) {
            bins.clear();
            kwh *= WINDOW / km;
            km = WINDOW;
        }
        double remaining = km;
        do {
            Bucket b = bins.peekLast();
            if (b == null || b.km >= 1 - 1e-8) {
                b = new Bucket();
                bins.addLast(b);
                if (bins.size() > WINDOW + 1) bins.removeFirst();
            }
            double part = Math.min(remaining, 1 - b.km);
            b.km += part;
            if (measured) {
                b.kwh += km == 0 ? kwh : kwh * (part / km);
                b.measuredKm += part;
            }
            remaining -= part;
        } while (remaining > 1e-8);
    }

    double distance() {
        double sum = 0;
        for (Bucket b : bins) sum += b.km;
        return Math.min(WINDOW, sum);
    }

    private double recent(boolean returnKm) {
        double left = WINDOW, covered = 0, energy = 0;
        for (java.util.Iterator<Bucket> it = bins.descendingIterator(); it.hasNext() && left > 0;) {
            Bucket b = it.next();
            if (b.km - b.measuredKm >= 0.25) break;
            double fraction = b.km > 0 ? Math.min(left / b.km, 1) : 1;
            left -= b.km * fraction;
            covered += b.measuredKm * fraction;
            energy += b.kwh * fraction;
        }
        if (covered + 1e-6 < MIN_KM || covered < 0.95 * (WINDOW - left)) return Double.NaN;
        return returnKm ? covered : 100 * energy / covered;
    }

    double average() { return recent(false); }

    double measuredDistance() { return recent(true); }

    /** The newest buckets covering up to the given distance, oldest first: km, kWh, measured km. */
    double[][] last(double km) {
        ArrayDeque<double[]> found = new ArrayDeque<>();
        for (java.util.Iterator<Bucket> it = bins.descendingIterator(); it.hasNext() && km > 1e-6;) {
            Bucket b = it.next();
            if (b.km <= 0) continue;
            double part = Math.min(1, km / b.km);
            found.addFirst(new double[]{b.km * part, b.kwh * part, b.measuredKm * part});
            km -= b.km * part;
        }
        return found.toArray(new double[0][]);
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(bins.size());
        for (Bucket b : bins) {
            out.writeDouble(b.km);
            out.writeDouble(b.kwh);
            out.writeDouble(b.measuredKm);
        }
    }

    void read(DataInput in) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > WINDOW + 1) throw new IOException("bad energy window");
        bins.clear();
        while (count-- > 0) {
            Bucket b = new Bucket();
            b.km = in.readDouble();
            b.kwh = in.readDouble();
            b.measuredKm = in.readDouble();
            if (!(b.km >= 0 && b.km <= 1.001 && b.measuredKm >= 0 && b.measuredKm <= b.km + 1e-6)
                    || !Double.isFinite(b.kwh)) throw new IOException("bad energy value");
            bins.addLast(b);
        }
    }
}
