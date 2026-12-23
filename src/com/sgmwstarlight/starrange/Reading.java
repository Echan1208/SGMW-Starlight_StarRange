package com.sgmwstarlight.starrange;

import java.util.Locale;

/** Immutable values for both modes so switching never waits for another vehicle sample. */
final class Reading {
    final String remaining, instrument, percent, avg, today, since;
    final String monthly, used, odometer, full, learned, longRate, cycles, available, rated;
    final int soc;
    final boolean charging;
    static final Reading MISSING = new Reading(null);

    private static String decimal(double x) {
        return Double.isFinite(x) ? String.format(Locale.US, "%.1f", x) : "—";
    }

    Reading(RangeModel m) {
        soc = m == null ? -1 : (int)Math.round(m.lastSoc);
        percent = m == null ? "—" : Integer.toString(soc);
        remaining = m == null ? "—" : Long.toString(Math.round(m.remainingKm()));
        instrument = m == null || !Double.isFinite(m.instrumentKm) ? "—" : Integer.toString((int)m.instrumentKm);
        charging = m != null && m.charging;
        avg = m == null ? "—" : decimal(m.average());
        today = m == null ? "—" : decimal(m.dailyKm);
        since = m == null ? "—" : decimal(m.sinceKm);
        monthly = m == null ? "—" : decimal(m.monthlyKm);
        used = m == null || !m.monthMeasured ? "—" : decimal(Math.max(0,m.monthlyKwh));
        odometer = m == null ? "—" : String.format(Locale.US, "%,.1f", m.lastOdo);
        full = m == null ? "—" : Long.toString(Math.round(m.fullKm()));
        learned = m == null ? "—" : decimal(m.history.distance());
        longRate = m == null ? "—" : decimal(m.history.average());
        cycles = m == null ? "—" : Integer.toString(m.cycles);
        available = m == null ? "—" : decimal(m.availableKwh);
        rated = m == null ? "—" : decimal(m.ratedKwh);
    }

    String distance(boolean cltc) { return cltc ? instrument : remaining; }
    static String title(boolean cltc) { return cltc ? "CLTC续航" : "预估续航"; }
    static String message(boolean cltc) {
        return cltc ? "将显示车辆仪表屏续航里程" : "将根据车辆实时状态显示预估续航里程";
    }

    boolean matches(Reading other) {
        return other != null && soc == other.soc && charging == other.charging
                && remaining.equals(other.remaining) && avg.equals(other.avg)
                && today.equals(other.today) && since.equals(other.since)
                && instrument.equals(other.instrument);
    }
}
