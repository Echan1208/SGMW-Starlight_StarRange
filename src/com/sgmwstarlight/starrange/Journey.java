package com.sgmwstarlight.starrange;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Distance, time, energy and a compact curve for two spans: the current trip and
 * the distance since the last charge. Fed after every accepted sample on the
 * sampling thread. No Android dependency, no location.
 */
final class Journey {
    private static final int FIRST = 0x534a0101, MAGIC = 0x534a0102;
    static final int PARK = 10, DRIVE = 12, REVERSE = 14;
    // The head unit suspends when the car is switched off. While it is on, its
    // awake clock and its real-time clock run together, even with the screen off.
    private static final long OFF_MS = 3000;
    private static final long GAP_MS = 120000;
    private static final double AUX_MAX = 12;
    // The speed signal reads 0 below 1 km/h. Creeping into a parking space and the
    // first moment of a launch look like standing still while the motor draws power,
    // so skip the start of each stop and drop its last readings.
    private static final long SETTLE_MS = 3000, LAUNCH_MS = 2000;

    /** One stretch of road: length, part of it with energy data, net kWh, shown range at its end. */
    static final class Bin {
        double km, measured, kwh, range = Double.NaN;
        boolean full(double width) { return km >= width - 1e-6; }
    }

    static final class Span {
        static final int MAX = 240;
        long start, end;
        double km, measuredKm, kwh;      // outside P, as in the recent and long-term averages
        double detailKm, detailKwh, regen, aux, park; // breakdown, may start later than km
        double startSoc = Double.NaN, endSoc = Double.NaN, startRange = Double.NaN;
        double width;
        final List<Bin> bins = new ArrayList<>();

        Span(double width) { this.width = width; }

        void travel(double distance, double net, double range) {
            boolean known = Double.isFinite(net);
            double left = distance;
            do {
                Bin b = bins.isEmpty() ? null : bins.get(bins.size() - 1);
                if (b == null || (left > 0 && b.full(width))) {
                    if (bins.size() >= MAX) { halve(); continue; }
                    bins.add(b = new Bin());
                }
                double part = Math.min(left, Math.max(0, width - b.km));
                b.km += part;
                if (known) {
                    b.kwh += distance > 0 ? net * part / distance : net;
                    b.measured += part;
                }
                b.range = range;
                left -= part;
            } while (left > 1e-9);
            km += distance;
            if (known) {
                kwh += net;
                measuredKm += distance;
            }
        }

        // Keep the file and the drawing bounded on a long journey: join neighbours.
        private void halve() {
            List<Bin> joined = new ArrayList<>();
            for (int i = 0; i < bins.size(); i += 2) {
                Bin a = bins.get(i);
                if (i + 1 < bins.size()) {
                    Bin b = bins.get(i + 1);
                    a.km += b.km; a.measured += b.measured; a.kwh += b.kwh; a.range = b.range;
                }
                joined.add(a);
            }
            bins.clear();
            bins.addAll(joined);
            width *= 2;
        }

        /** Net kWh/100km outside P. NaN until enough distance has been measured. */
        double rate() { return measuredKm >= 0.3 ? 100 * kwh / measuredKm : Double.NaN; }

        void write(DataOutput out) throws IOException {
            out.writeLong(start); out.writeLong(end);
            for (double v : new double[]{km, measuredKm, kwh, detailKm, detailKwh, regen, aux, park,
                    startSoc, endSoc, startRange, width}) out.writeDouble(v);
            out.writeInt(bins.size());
            for (Bin b : bins) {
                out.writeFloat((float)b.km); out.writeFloat((float)b.measured);
                out.writeFloat((float)b.kwh); out.writeFloat((float)b.range);
            }
        }

        static Span read(DataInput in) throws IOException {
            Span s = new Span(0);
            s.start = in.readLong(); s.end = in.readLong();
            s.km = in.readDouble(); s.measuredKm = in.readDouble(); s.kwh = in.readDouble();
            s.detailKm = in.readDouble(); s.detailKwh = in.readDouble(); s.regen = in.readDouble();
            s.aux = in.readDouble(); s.park = in.readDouble();
            s.startSoc = in.readDouble(); s.endSoc = in.readDouble(); s.startRange = in.readDouble();
            s.width = in.readDouble();
            int count = in.readInt();
            if (!(s.km >= 0 && s.km < 2000000 && s.measuredKm >= 0 && s.measuredKm <= s.km + 1e-3
                    && s.detailKm >= 0 && s.width > 0 && s.width < 1e6 && count >= 0 && count <= MAX)
                    || !Double.isFinite(s.kwh + s.detailKwh + s.regen + s.aux + s.park))
                throw new IOException("bad journey");
            while (count-- > 0) {
                Bin b = new Bin();
                b.km = in.readFloat(); b.measured = in.readFloat();
                b.kwh = in.readFloat(); b.range = in.readFloat();
                if (!(b.km >= 0 && b.measured >= 0) || !Double.isFinite(b.kwh)) throw new IOException("bad journey bin");
                s.bins.add(b);
            }
            return s;
        }
    }

    Span trip = new Span(0.1), since = new Span(0.25);
    /** Power of heater, air conditioning and electronics, learned while standing still. */
    double auxKw = Double.NaN;
    private double cltcPerSoc = Double.NaN, chargeSoc = Double.NaN;
    private double lastOdo = Double.NaN;
    private long lastTime, asleepMs;
    private int boot;
    private long stillSince;
    private final ArrayDeque<double[]> stillKw = new ArrayDeque<>(); // time, hours, kW

    /**
     * Call before every sample with the boot counter and the total suspended time
     * since boot. Only switching the car and head unit off clears the trip. Gear
     * changes, stops in P, screen-off and an app restart do not.
     */
    void power(int bootCount, long suspendedMs) {
        if (boot != 0 && (bootCount != boot || suspendedMs - asleepMs > OFF_MS)) trip = new Span(0.1);
        boot = bootCount;
        asleepMs = suspendedMs;
    }

    void record(Sample s, RangeModel m) {
        boolean first = lastTime == 0;
        double distance = first ? 0 : Math.max(0, s.odo - lastOdo);
        long elapsed = first ? 0 : Math.max(0, s.time - lastTime);
        double net = m.flow.net, back = m.flow.recovered, soc = m.preciseSoc(), range = m.remainingKm();
        lastOdo = first ? s.odo : Math.max(lastOdo, s.odo);
        lastTime = s.time;
        if (s.soc >= 20 && Double.isFinite(m.instrumentKm)) cltcPerSoc = m.instrumentKm / s.soc;
        if (m.charging) {
            // Energy from the charger is not range used on the trip.
            if (trip.start != 0) {
                if (soc > trip.endSoc) trip.startSoc += soc - trip.endSoc;
                trip.endSoc = soc;
                trip.end = s.time;
            }
            return;
        }
        boolean active = s.gear > 0 && s.gear != PARK;
        double hours = elapsed <= GAP_MS ? elapsed / 3600000.0 : 0;
        // Standing still, the pack only feeds the heater, cooling and electronics.
        boolean still = distance == 0 && (s.gear == PARK || s.speed == 0);
        learnAux(s, still, hours);

        if (trip.start == 0 && (s.gear == DRIVE || s.gear == REVERSE)) {
            trip.start = trip.end = s.time;
            trip.startSoc = trip.endSoc = soc;
            trip.startRange = range;
            if (elapsed <= GAP_MS) add(trip, distance, net, back, hours, range, soc, true, s.time);
        } else if (trip.start != 0) {
            add(trip, distance, net, back, hours, range, soc, active || distance > 0, s.time);
        }

        // startSoc changes only when the model closes a charge. The distance check
        // also covers a first install and an unclean restart.
        if (since.start == 0 || m.startSoc != chargeSoc || Math.abs(m.sinceKm - since.km - distance) > 0.5) {
            restart(s, m, soc, range);
        } else add(since, distance, net, back, hours, range, soc, active || distance > 0, s.time);
    }

    private void learnAux(Sample s, boolean still, double hours) {
        if (!still || hours <= 0) {
            stillSince = still ? s.time : 0;
            stillKw.clear();
            return;
        }
        if (stillSince == 0) stillSince = s.time;
        if (s.time - stillSince >= SETTLE_MS && s.kw >= 0 && s.kw <= AUX_MAX)
            stillKw.addLast(new double[]{s.time, hours, s.kw});
        while (!stillKw.isEmpty() && s.time - stillKw.peekFirst()[0] >= LAUNCH_MS) {
            double[] v = stillKw.removeFirst();
            double blend = Math.min(1, v[1] * 3600 / 20);
            auxKw = Double.isFinite(auxKw) ? auxKw + blend * (v[2] - auxKw) : v[2];
        }
    }

    private void add(Span x, double distance, double net, double back, double hours, double range,
                     double soc, boolean driving, long time) {
        if (driving) {
            x.travel(distance, net, range);
            if (Double.isFinite(net)) {
                x.detailKm += distance;
                x.detailKwh += net;
                if (Double.isFinite(back)) x.regen += back;
                if (Double.isFinite(auxKw)) x.aux += auxKw * hours;
            }
        } else if (Double.isFinite(net)) x.park += net;
        x.end = time;
        x.endSoc = soc;
    }

    // A new charge starts empty. After an upgrade, take the known part of the
    // rolling 50 km window, so consumption since the charge is not blank.
    private void restart(Sample s, RangeModel m, double soc, double range) {
        since = new Span(0.25);
        since.start = since.end = s.time;
        chargeSoc = m.startSoc;
        since.startSoc = m.sinceKm > 0.5 ? m.startSoc : soc;
        since.endSoc = soc;
        since.startRange = m.sinceKm > 0.5 ? Double.NaN : range;
        if (m.sinceKm <= 0) return;
        double[][] recent = m.energy.last(m.sinceKm);
        double known = 0;
        for (double[] b : recent) known += b[0];
        if (m.sinceKm - known > 1e-6) since.travel(m.sinceKm - known, Double.NaN, Double.NaN);
        for (double[] b : recent) since.travel(b[0], b[2] > 0.75 * b[0] ? b[1] : Double.NaN, Double.NaN);
    }

    /** Immutable copy for the screen. */
    Snapshot snapshot(RangeModel m) { return new Snapshot(this, m); }

    static final class Part {
        final boolean present;
        final long duration;
        final double km, rate, cltcKm, startRange;
        /** Breakdown: kWh for traction, climate and devices (estimated), regeneration, P. */
        final double drive, aux, regen, park, detailKm;
        /** Curve, one entry per bin. */
        final float[] length, use, range;

        Part(Span x, double perSoc) {
            present = x.start != 0;
            km = x.km;
            duration = Math.max(0, x.end - x.start);
            rate = x.rate();
            double drop = x.startSoc - x.endSoc;
            cltcKm = Double.isFinite(drop * perSoc) ? Math.max(0, drop * perSoc) : Double.NaN;
            detailKm = x.detailKm;
            regen = x.regen;
            double gross = Math.max(0, x.detailKwh + x.regen);
            aux = Math.min(x.aux, gross);
            drive = gross - aux;
            park = x.park;
            startRange = x.startRange;
            int n = x.bins.size();
            length = new float[n]; use = new float[n]; range = new float[n];
            for (int i = 0; i < n; i++) {
                Bin b = x.bins.get(i);
                length[i] = (float)b.km;
                use[i] = b.measured > 0.02 && b.measured >= 0.5 * b.km ? (float)(100 * b.kwh / b.measured) : Float.NaN;
                range[i] = (float)b.range;
            }
        }
    }

    static final class Snapshot {
        final Part trip, since;
        /** Long-term average, NaN before 10 km, and the blended rate behind the range. */
        final double average, rate;
        Snapshot(Journey j, RangeModel m) {
            trip = new Part(j.trip, j.cltcPerSoc);
            since = new Part(j.since, j.cltcPerSoc);
            average = m.history.average();
            rate = m.rate();
        }
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(MAGIC);
        out.writeLong(lastTime); out.writeLong(asleepMs); out.writeInt(boot);
        out.writeDouble(lastOdo); out.writeDouble(auxKw);
        out.writeDouble(cltcPerSoc); out.writeDouble(chargeSoc);
        trip.write(out);
        since.write(out);
    }

    static Journey read(DataInput in) throws IOException {
        int version = in.readInt();
        if (version != FIRST && version != MAGIC) throw new IOException("unknown journey version");
        Journey j = new Journey();
        j.lastTime = in.readLong();
        if (version == FIRST) { in.readLong(); in.readBoolean(); } // older trip rule
        else { j.asleepMs = in.readLong(); j.boot = in.readInt(); }
       
        j.lastOdo = in.readDouble(); j.auxKw = in.readDouble();
        j.cltcPerSoc = in.readDouble(); j.chargeSoc = in.readDouble();
        j.trip = Span.read(in);
        j.since = Span.read(in);
        if (j.lastTime != 0 && !(j.lastOdo > 0)) throw new IOException("bad journey odometer");
        return j;
    }
}
