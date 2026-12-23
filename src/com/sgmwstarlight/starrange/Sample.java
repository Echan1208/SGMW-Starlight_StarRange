package com.sgmwstarlight.starrange;

final class Sample {
    // All distances in km, power in kW (+ discharge), counters in kWh, SOC in percent.
    long time;
    double odo, soc, rawSoc = Double.NaN, kw = Double.NaN;
    double discharge = Double.NaN, recovery = Double.NaN, factoryAvg = Double.NaN;
    double speed = Double.NaN; // km/h, only read outside P
    double instrumentKm = Double.NaN, availableKwh = Double.NaN, ratedKwh = Double.NaN;
    boolean assistantIcon;
    int gear, chargeState = -1, chargeLamp = -1, cc = -1;
    boolean charging() { return chargeState == 1 || chargeState == 3 || chargeLamp == 1 || cc == 2; }
    boolean finished() { return chargeState == 2 && !charging(); }
    boolean chargeKnown() { return chargeState >= 0 || chargeLamp >= 0 || cc >= 0; }

    boolean valid() {
        return soc >= 0 && soc <= 100 && odo > 0 && odo < 2000000 && time > 0;
    }
}
