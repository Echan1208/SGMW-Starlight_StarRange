package com.sgmwstarlight.starrange;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.EOFException;
import java.io.IOException;
import java.util.Calendar;

/** State is confined to the sampling thread. No Android dependency. */
final class RangeModel {
    // Full range assumed until the cluster reports its CLTC range. The first valid
    // reading replaces it with CLTC_SHARE of that, so other packs start right too.
    static final double INITIAL_KM = 380, CLTC_SHARE = 0.75;
    private static final double ANCHOR_SOC = 50;
    private static final int FIRST = 0x53520101, PREVIOUS = 0x53520102;
    private static final int ENERGY_VERSION = 0x53520103, HISTORY_VERSION = 0x53520104;
    // 1.8.0 keeps the 1.7.x layout, so a downgrade can still read its statistics.
    private static final int MONTH_VERSION = 0x53520105, MAGIC = 0x53520106;
    final RecentEnergy energy = new RecentEnergy();
    final EnergyHistory history = new EnergyHistory();
    final BatteryFlow flow = new BatteryFlow();
    long lastTime;
    double lastOdo, lastSoc, lastRaw, lastOut, lastIn;
    private double lastPower = Double.NaN; // never integrate across a process restart
    // Pending distance before the first verified counter step when the pack
    // power signal is missing. Never carry an unverified gap across restarts.
    private double pendingKm, pendingDebit;
    private long pendingMs;
    int day, cycles, month;
    double monthlyKm, monthlyKwh;
    boolean monthMeasured;
    double dailyKm, sinceKm, startSoc, learnedKm = INITIAL_KM;
    double initialKm = INITIAL_KM;
    private double initialSoc = Double.NaN; // SOC at which initialKm was taken
    boolean hasCharge, charging, finished, important;
    int installDay;
    private double estimate, odoAtStep;
    private double parkedSoc = Double.NaN, parkedRaw = Double.NaN;
    private long parkedAt;
    private double factoryAvg = Double.NaN;
    double instrumentKm = Double.NaN, availableKwh = Double.NaN, ratedKwh = Double.NaN;
    double lastFullKwh = Double.NaN;
    private double energyOdo;
    // Set on restore, cleared by the first accepted sample. Not persisted.
    private boolean restored;

    private static int date(Calendar c) {
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
    }

    private static int month(Calendar c) {
        return c.get(Calendar.YEAR) * 100 + c.get(Calendar.MONTH) + 1;
    }

    // Split short samples at local midnight. Never assign an entire overnight gap
    // to a new day/month when its distribution is unknown.
    private double periods(Calendar now, double distance, long elapsed, boolean first) {
        int d = date(now), m = month(now);
        if (first) installDay = d;
        double fraction = 1;
        if (day != d || month != m) {
            important = true;
            long after = now.get(Calendar.HOUR_OF_DAY) * 3600000L + now.get(Calendar.MINUTE) * 60000L
                    + now.get(Calendar.SECOND) * 1000L + now.get(Calendar.MILLISECOND);
            double share = !first && elapsed > 0 && elapsed <= 120000
                    ? clip((double)after / elapsed, 0, 1) : 0;
            if (day != d) {
                day = d;
                dailyKm = share * distance;
            }
            if (month != m) {
                month = m;
                monthlyKm = monthlyKwh = 0;
                monthMeasured = false;
                fraction = share;
            }
        } else dailyKm += distance;
        monthlyKm += distance * fraction;
        return fraction;
    }

    private static double clip(double x, double low, double high) {
        return Math.max(low, Math.min(high, x));
    }

    /**
     * Starting full range from the cluster's CLTC range. A hybrid keeps a reserve and
     * shows few or no electric kilometres at a low SOC, so a value taken below 50% is
     * replaced by one from a higher SOC while the starting value still counts.
     * Returns true when the shown range must be set again.
     */
    private boolean anchor() {
        boolean first = Double.isNaN(initialSoc);
        if (!first && (priorKm() == 0 || initialSoc >= ANCHOR_SOC || lastSoc < initialSoc)) return false;
        if (lastSoc < 5 || !Double.isFinite(instrumentKm)) return false;
        if (instrumentKm == 0 && lastSoc >= 30) return false; // the bus is still starting
        double km = clip(CLTC_SHARE * 100 * instrumentKm / lastSoc, 20, 700);
        boolean corrected = !first && lastSoc == initialSoc;
        if (corrected && km <= initialKm) return false;
        initialKm = km;
        initialSoc = lastSoc;
        if (cycles == 0) learnedKm = km;
        important = true;
        return (first || corrected) && priorKm() > 0;
    }

    /** Lowest plausible full range: 100 km, less for a hybrid's small pack. */
    private double floorKm() { return Math.min(100, initialKm / 2); }

    // Partial trips inform the live SOC estimate. Only deep cycles update learnedKm.
    private double observed() {
        double drop = startSoc - lastSoc;
        if (drop < 8 || sinceKm < 12) return Double.NaN;
        double value = sinceKm * 100 / drop;
        return value >= floorKm() && value <= 700 ? value : Double.NaN;
    }

    // The starting value (75% of CLTC) is a guess. It counts as this many kilometres
    // of evidence on a new install, one less for each kilometre learned, and
    // no longer counts at all once that many kilometres have been learned.
    static final double PRIOR_KM = 50;
    // Share of the last 50 km in the blended rate once the window is full.
    static final double RECENT_SHARE = 0.5;
    // Kilometres of driving over which the shown value closes a gap to its target.
    private static final double CATCHUP_KM = 10, DOWN_PER_KM = 1.5, DOWN_LOW = 2.5;

    /**
     * Usable energy of a full pack in kWh. The latest completed 100% charge wins:
     * the smoothed history value keeps an old outlier for many fills. Before the
     * first one, scale the current BMS energy by SOC so that the prior
     * means initialKm at 100% on this pack, not on the larger nameplate rating.
     */
    double capacityKwh() {
        if (lastFullKwh > 0) return lastFullKwh;
        if (Double.isFinite(availableKwh) && lastSoc >= 20) return 100 * availableKwh / lastSoc;
        return ratedKwh;
    }

    /** Weight of the starting value in kilometres: 50 on a new install, 0 from 50 km learned. */
    double priorKm() { return Math.max(0, PRIOR_KM - history.distance()); }

    /** Consumption assumed when nothing has been measured yet, from initialKm per full pack. */
    double priorRate() {
        double capacity = capacityKwh();
        return capacity > 0 ? 100 * capacity / initialKm : Double.NaN;
    }

    /**
     * Blended kWh/100km used for range. The long-term average is weighed
     * against the fading prior by distance, then the recent window pulls it
     * towards current conditions (heating, speed, season) by up to RECENT_SHARE.
     */
    double rate() {
        double prior = priorRate(), longRate = history.average(), longKm = history.evidence();
        double priorKm = priorKm(), base;
        if (Double.isFinite(prior) && longKm > 0) base = (priorKm * prior + longKm * longRate) / (priorKm + longKm);
        else if (longKm > 0) base = longRate;
        else base = prior;
        // The factory average is only displayed. Some variants report it, and mixing it
        // in would move a new install away from 75% of CLTC before driving.
        double recent = energy.average();
        if (Double.isFinite(recent)) {
            double share = RECENT_SHARE * Math.min(1, energy.measuredDistance() / RecentEnergy.WINDOW);
            if (!Double.isFinite(base)) return recent >= 3 && recent <= 100 ? recent : Double.NaN;
            // A descent or a single motorway stretch must not swing the whole estimate.
            base += share * (clip(recent, 0.6 * base, 1.6 * base) - base);
        }
        return base >= 3 && base <= 100 ? base : Double.NaN;
    }

    double fullKm() {
        double capacity = capacityKwh(), rate = rate();
        if (capacity > 0 && Double.isFinite(rate)) return clip(100 * capacity / rate, floorKm(), 700);
        return distanceFullKm();
    }

    // Fallback without energy readings: the SOC drop over the distance since charging.
    private double distanceFullKm() {
        double candidate = observed();
        if (Double.isNaN(candidate) || charging) return learnedKm;
        double confidence = clip((startSoc - lastSoc - 8) / 72, 0, 1);
        return learnedKm + confidence * 0.65 * (candidate - learnedKm);
    }

    // The BMS "available energy" follows pack temperature: after a night at 0 C it
    // read 2.5 kWh less for 0.44 kWh used, and came back in a warm garage without
    // charging. The precise SOC matched measured use, so it sets the target. Near
    // empty the cold limit is real, so a lower BMS value counts fully from 15% down.
    static final double GUARD_FROM = 30, GUARD_FULL = 15;

    /** 0.1% BMS SOC, or the instrument's whole percent when it is missing or disagrees. */
    double preciseSoc() {
        return lastRaw >= 0 && lastRaw <= 100 && Math.abs(lastRaw - lastSoc) <= 3 ? lastRaw : lastSoc;
    }

    /** Energy left for the range target in kWh. NaN when unknown. */
    double remainingKwh() {
        // A frozen BMS energy field is not evidence of zero consumption.
        double bms = lastOdo - energyOdo > 15 ? Double.NaN : availableKwh;
        if (!(lastFullKwh > 0)) return bms;
        double left = lastFullKwh * preciseSoc() / 100;
        double guard = clip((GUARD_FROM - lastSoc) / (GUARD_FROM - GUARD_FULL), 0, 1);
        return bms < left ? left - guard * (left - bms) : left;
    }

    /** Remaining energy divided by the blended rate. NaN when either is unreliable. */
    double energyKm() { return 100 * remainingKwh() / rate(); }

    /** 1 when the target comes from remaining energy, 0 for the SOC fallback. */
    double energyWeight() { return Double.isFinite(energyKm()) ? 1 : 0; }

    double remainingKm() { return estimate; }

    private double targetKm(double bySoc) {
        double byEnergy = energyKm();
        return Double.isFinite(byEnergy) ? byEnergy : bySoc;
    }

    private void updateEnergy(Sample s, boolean rebase, boolean ended) {
        instrumentKm = s.instrumentKm >= 0 && s.instrumentKm <= 700 ? s.instrumentKm : Double.NaN;
        ratedKwh = s.ratedKwh > 0 && s.ratedKwh <= 120 ? s.ratedKwh : Double.NaN;
        double kwh = s.availableKwh;
        if (!(kwh >= 0 && kwh <= 120) || (kwh == 0 && lastSoc > 0)
                || (Double.isFinite(ratedKwh) && (kwh > 1.05 * ratedKwh
                || Math.abs(100 * kwh / ratedKwh - lastSoc) > 25))) kwh = Double.NaN;
        if (kwh != availableKwh || rebase) energyOdo = lastOdo;
        availableKwh = kwh;
        // Store only a directly observed charge-end reading. A partial SOC does
        // not establish the usable full-pack capacity or battery health.
        boolean filled = ended && lastSoc >= 100 && Double.isFinite(kwh) && kwh > 0;
        if (filled) lastFullKwh = kwh;
        history.capacity(ratedKwh, filled ? kwh : Double.NaN);
    }

    private void updateEstimate(double distance, double previousSoc, boolean rebase, double net) {
        double full = fullKm(), bySoc = full * lastSoc / 100;
        double target = lastSoc <= 0 ? 0 : targetKm(bySoc);
        // After an upgrade or a restart, a parked car may take the new target at once.
        boolean realign = restored && distance == 0;
        restored = false;
        if (rebase || realign || lastSoc <= 0) {
            estimate = target;
            odoAtStep = lastOdo;
            return;
        }
        boolean measured = Double.isFinite(net);
        boolean changed = lastSoc != previousSoc;
        boolean stationary = lastOdo - odoAtStep < 0.10 && distance == 0;
        if (changed) odoAtStep = lastOdo;
        double rate = rate();
        double kmPerKwh = Double.isFinite(rate) ? 100 / rate : 100.0 / 15;
        // Only one debit per interval. Regeneration can add range before the
        // instrument SOC or the coarse available-energy reading changes.
        double next = estimate - (measured ? net * kmPerKwh : distance);
        if (changed && ((stationary && !measured) || Math.abs(lastSoc - previousSoc) >= 3)) {
            next = target;
        } else if (!measured && changed) {
            double weight = clip(0.38 + (15 - lastSoc) / 20, 0.38, 1);
            next += weight * (target - next);
            if (lastSoc > previousSoc) next = Math.max(estimate, next);
        } else if (distance > 0 && (!measured || net > 0) && (measured || energyWeight() > 0)) {
            // Adapt per kilometre, never per UI refresh or SOC percentage. An
            // overestimate may fall up to 2.5 km per km driven (3.5 km at 20% or
            // less); an underestimate may only slow the debit, so the value never
            // rises while using energy.
            double debit = estimate - next;
            double down = (lastSoc <= 20 ? DOWN_LOW : DOWN_PER_KM) * distance;
            double up = Math.min(0.5 * distance, 0.5 * Math.max(0, debit));
            next += clip((target - next) * distance / CATCHUP_KM, -down, up);
        }
        // Do not extrapolate a descent into hundreds of kilometres of new range.
        // The limit only stops increases: a higher blended rate lowers the
        // target at once, and the shown value follows per kilometre, not in a jump.
        double upper = Math.min(full, target + Math.min(0.05 * full, 0.20 * target));
        if (next > upper) next = Math.max(upper, Math.min(next, estimate));
        estimate = Math.max(0, next);
    }

    double average() {
        double measured = energy.average();
        return Double.isFinite(measured) ? measured : factoryAvg;
    }

    private void beginCharge() {
        double measured = observed();
        if (startSoc >= 90 && lastSoc <= 15 && startSoc - lastSoc >= 75 && Double.isFinite(measured)) {
            double weight = cycles == 0 ? 0.65 : 0.35;
            learnedKm += weight * (measured - learnedKm);
            cycles++;
        }
        important = true;
    }

    private void resetCharge(double soc) {
        startSoc = soc;
        sinceKm = 0;
        hasCharge = true;
        important = true;
    }

    private void parkedBaseline(Sample s) {
        parkedAt = s.time;
        parkedSoc = s.soc;
        parkedRaw = s.rawSoc;
    }

    // Recover a charge missed while the head unit slept. Require a sustained stationary
    // interval and corroboration by both gauges when the high-resolution one is present.
    private boolean missedCharge(Sample s, double distance, long elapsed) {
        if (s.charging() || charging) return false;
        if (distance > 0.08) {
            return elapsed > 180000 && s.soc >= lastSoc + 5
                    && (!Double.isFinite(s.rawSoc - lastRaw) || s.rawSoc > lastRaw + 3);
        }
        if (s.gear != 10 && elapsed < 60000) return false;
        double rise = s.soc - parkedSoc;
        double riseRaw = s.rawSoc - parkedRaw;
        return s.time - parkedAt >= 30000 && rise >= 2
                && (Double.isFinite(riseRaw) ? riseRaw >= 1.5 : rise >= 3);
    }

    private void finishGap(boolean confirmed) {
        if (confirmed) estimate += pendingDebit;
        else if (pendingKm > 0) energy.add(pendingKm, Double.NaN);
        pendingKm = pendingDebit = 0;
        pendingMs = 0;
    }

    private double consume(Sample s, double distance, long elapsed, double monthShare) {
        double kwh = flow.measure(s, elapsed, lastPower, lastOut, lastIn);
        // Coarse meters may take tens of seconds to move. Only promote those
        // metres to measured distance once a real increment confirms the meter.
        if (pendingMs > 0 && (pendingMs + elapsed > 120000 || monthShare < 1))
            finishGap(false);
        if (flow.awaitingStep) {
            pendingKm += distance;
            pendingMs += elapsed;
            return Double.NaN;
        }
        if (pendingMs > 0) {
            if (flow.advanced) distance += pendingKm;
            finishGap(flow.advanced);
        }
        // Time spent in P (screen, heater while waiting) is not per-kilometre use.
        // It still lowers the SOC, so the range target already includes it.
        boolean park = s.gear == 10;
        if (distance > 0 || !park) energy.add(distance, kwh);
        history.add(distance, kwh, park);
        if (monthShare > 0 && Double.isFinite(kwh)) {
            monthlyKwh += kwh * monthShare;
            monthMeasured = true;
        }
        return kwh;
    }

    boolean accept(Sample s) {
        if (!s.valid()) return false;
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(s.time);
        boolean first = lastTime == 0;
        long elapsed = s.time - lastTime;
        double distance = first ? 0 : s.odo - lastOdo;
        // Ignore transient bus resets, counter reversals and impossible jumps.
        if (distance < -0.01 || distance > 0.25 + Math.max(0, elapsed) * 240.0 / 3600000) return false;
        if (!first && elapsed >= 0 && elapsed < 30000 && lastSoc - s.soc > 12) return false;
        distance = Math.max(0, distance);
        important = first;
        double monthShare = periods(now, distance, elapsed, first);
        if (first) {
            startSoc = s.soc;
            parkedBaseline(s);
        }

        // A driving vehicle cannot be plugged in. A lamp or a rising SOC
        // alone during braking must never start a new charging cycle.
        boolean driving = (distance > 0 && elapsed > 0 && elapsed <= 120000)
                || (s.gear > 0 && s.gear != 10 && s.chargeState == 0 && s.cc != 2);
        boolean active = !driving && (s.charging() || (charging && !s.chargeKnown() && distance == 0));
        boolean completed = !driving && s.finished() && !finished;
        boolean inferred = !first && !driving && missedCharge(s, distance, elapsed);
        boolean boundary = active || completed || charging || inferred;
        double net = Double.NaN;
        if (boundary) {
            finishGap(false);
            flow.reset();
            history.chargeBoundary();
            if (!charging && !first) beginCharge();
            if (!active) {
                resetCharge(s.soc);
                // If power came on while already moving, retain the known post-charge distance.
                if (charging || inferred) sinceKm = distance;
            }
            // Preserve the previous trip while plugged in. Only the end of a charge
            // establishes the next trip's zero point and its actual starting SOC.
            parkedBaseline(s);
        } else {
            sinceKm += distance;
            if (!first) net = consume(s, distance, elapsed, monthShare);
            if (distance > 0 || s.gear != 10 || s.soc < parkedSoc || s.time < parkedAt) parkedBaseline(s);
        }
        boolean ended = !active && (charging || completed || inferred);
        charging = active;
        if (s.chargeState >= 0) finished = s.finished();
        double previousSoc = lastSoc;
        lastTime = s.time;
        lastSoc = s.soc;
        lastRaw = s.rawSoc;
        lastOdo = first ? s.odo : Math.max(lastOdo, s.odo);
        updateEnergy(s, boundary || first, ended);
        double before = estimate;
        boolean seeded = anchor();
        updateEstimate(distance, previousSoc, first || boundary || seeded, net);
        // A new install starts at exactly 75% of the CLTC range now on the cluster.
        if (seeded && history.distance() == 0) estimate = CLTC_SHARE * instrumentKm;
        if (flow.awaitingStep) {
            if (lastSoc == previousSoc) pendingDebit += Math.max(0, before-estimate);
            else pendingDebit = 0; // the SOC step is already a new reference
        }
        lastPower = active ? Double.NaN : s.kw;
        lastOut = s.discharge;
        lastIn = s.recovery;
        factoryAvg = s.factoryAvg;
        return true;
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(MAGIC);
        out.writeLong(lastTime);
        out.writeDouble(lastOdo); out.writeDouble(lastSoc); out.writeDouble(lastRaw);
        out.writeDouble(lastOut); out.writeDouble(lastIn);
        out.writeInt(day); out.writeInt(installDay); out.writeInt(cycles);
        out.writeDouble(dailyKm); out.writeDouble(sinceKm);
        out.writeDouble(startSoc); out.writeDouble(learnedKm);
        out.writeBoolean(hasCharge); out.writeBoolean(charging); out.writeBoolean(finished);
        out.writeLong(parkedAt); out.writeDouble(parkedSoc); out.writeDouble(parkedRaw);
        energy.write(out);
        out.writeDouble(estimate); out.writeDouble(odoAtStep);
        out.writeDouble(lastFullKwh);
        out.writeDouble(availableKwh); out.writeDouble(energyOdo);
        history.write(out);
        out.writeInt(month);
        out.writeDouble(monthlyKm); out.writeDouble(monthlyKwh);
        out.writeBoolean(monthMeasured);
        flow.write(out);
        // Appended without a new version: older releases ignore it and still read the rest.
        out.writeDouble(initialKm); out.writeDouble(initialSoc);
    }

    private void importMonth() {
        Calendar end = Calendar.getInstance();
        end.setTimeInMillis(lastTime);
        month = month(end);
        monthlyKm = dailyKm;
        // A legacy distance window has no individual dates. Only use it if the
        // entire install lies within this month. Overlapping counters are not additive.
        if (installDay < day - end.get(Calendar.DAY_OF_MONTH) + 1 || installDay > day) return;
        monthlyKm = Math.max(monthlyKm, Math.max(sinceKm, Math.max(history.distance(), energy.distance())));
        double covered = energy.measuredDistance();
        if (Double.isFinite(covered) && monthlyKm - covered < 0.01) {
            monthlyKwh = covered * energy.average() / 100;
            monthMeasured = true;
        }
    }

    static RangeModel read(DataInput in) throws IOException {
        int version = in.readInt();
        if (version < FIRST || version > MAGIC) throw new IOException("unknown version");
        RangeModel m = new RangeModel();
        m.lastTime = in.readLong();
        m.lastOdo = in.readDouble(); m.lastSoc = in.readDouble(); m.lastRaw = in.readDouble();
        m.lastOut = in.readDouble(); m.lastIn = in.readDouble();
        m.day = in.readInt(); m.installDay = in.readInt(); m.cycles = in.readInt();
        m.dailyKm = in.readDouble(); m.sinceKm = in.readDouble();
        m.startSoc = in.readDouble(); m.learnedKm = in.readDouble();
        m.hasCharge = in.readBoolean(); m.charging = in.readBoolean(); m.finished = in.readBoolean();
        m.parkedAt = in.readLong(); m.parkedSoc = in.readDouble(); m.parkedRaw = in.readDouble();
        m.energy.read(in);
        m.estimate = version >= PREVIOUS ? in.readDouble() : m.fullKm() * m.lastSoc / 100;
        m.odoAtStep = version >= PREVIOUS ? in.readDouble() : m.lastOdo;
        if (version >= ENERGY_VERSION) {
            m.lastFullKwh = in.readDouble();
            m.availableKwh = in.readDouble();
            m.energyOdo = in.readDouble();
        }
        if (version >= HISTORY_VERSION) {
            m.history.read(in);
        } else {
            // Import the one existing window only once. Earlier trips are unknown.
            double km = m.energy.measuredDistance();
            m.history.add(km, km * m.energy.average() / 100, false);
            m.history.capacity(Double.NaN, m.lastFullKwh);
        }
        if (version >= MONTH_VERSION) {
            m.month = in.readInt();
            m.monthlyKm = in.readDouble(); m.monthlyKwh = in.readDouble();
            m.monthMeasured = in.readBoolean();
        } else m.importMonth();
        if (version >= MAGIC) {
            m.flow.read(in);
            try {
                double km = in.readDouble(), soc = in.readDouble();
                if (km >= 20 && km <= 700 && soc >= 0 && soc <= 100) {
                    m.initialKm = km;
                    m.initialSoc = soc;
                }
            } catch (EOFException older) {
                // Written by v0.1.0: taken from the next cluster reading.
            }
        }
        m.restored = true;
        if (!(m.lastOdo > 0 && m.lastSoc >= 0 && m.lastSoc <= 100 && m.sinceKm >= 0
                && m.month % 100 >= 1 && m.month % 100 <= 12 && m.monthlyKm >= 0
                && m.monthlyKm <= 2000000 && Double.isFinite(m.monthlyKwh)
                && m.dailyKm >= 0 && m.learnedKm >= 20 && m.learnedKm <= 700
                && m.estimate >= 0 && m.estimate <= 700 && m.odoAtStep <= m.lastOdo)) {
            throw new IOException("bad stored values");
        }
        return m;
    }
}
