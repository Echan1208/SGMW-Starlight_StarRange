package com.sgmwstarlight.starrange;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * Local trip log for road tests: one CSV row per kilometre driven and per event
 * (service start, leaving or entering P, plugging in, charge progress, unplugging).
 * Only vehicle energy and range values, no location. Kept in the app's private
 * directory, rotated at MAX_BYTES with one older file kept. Read with
 * {@code dumpsys activity service com.sgmwstarlight.starrange/.RangeService log [rows]}.
 * State is confined to the sampling thread, except {@link #print}, which only reads files.
 */
final class TripLog {
    static final String HEADER = "time,event,odo,gear,soc,rawSoc,availableKwh,shownKm,targetKm,"
            + "rate,recentAvg,longAvg,fullKm,kw,segKm,segNetWh,segRegenWh,segUnmeasuredKm,minKw,maxKw";
    static final long MAX_BYTES = 1 << 20;
    private final File current, previous;
    private final SimpleDateFormat clock = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
    private boolean started, parked, charging;
    private double rowOdo = Double.NaN, rowSoc = Double.NaN, lastOdo = Double.NaN;
    private double net, regen, unmeasured, minKw = Double.NaN, maxKw = Double.NaN;

    TripLog(File dir) {
        current = new File(dir, "trip.csv");
        previous = new File(dir, "trip.1.csv");
    }

    /** Call after every accepted sample. Returns the row written, or null. */
    String record(Sample s, RangeModel m) {
        double step = Double.isFinite(lastOdo) ? Math.max(0, s.odo - lastOdo) : 0;
        lastOdo = s.odo;
        double segNet = m.flow.net, segRegen = m.flow.recovered;
        if (Double.isFinite(segNet)) net += segNet;
        else unmeasured += step;
        if (Double.isFinite(segRegen)) regen += segRegen;
        if (Double.isFinite(s.kw)) {
            minKw = Double.isNaN(minKw) ? s.kw : Math.min(minKw, s.kw);
            maxKw = Double.isNaN(maxKw) ? s.kw : Math.max(maxKw, s.kw);
        }
        String event = null;
        boolean park = s.gear == 10;
        if (!started) event = "start";
        else if (m.charging != charging) event = m.charging ? "plug" : "unplug";
        else if (m.charging && Math.abs(m.lastSoc - rowSoc) >= 5) event = "charge";
        else if (park != parked && s.gear >= 0) event = park ? "park" : "drive";
        else if (s.odo - rowOdo >= 1) event = "km";
        if (event == null) return null;
        started = true;
        charging = m.charging;
        if (s.gear >= 0) parked = park;
        String row = String.format(Locale.US,
                "%s,%s,%.3f,%d,%.1f,%.1f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.1f,%.2f,%.3f,%.1f,%.1f,%.3f,%.2f,%.2f",
                clock.format(new Date(s.time)), event, s.odo, s.gear, s.soc, s.rawSoc, m.availableKwh,
                m.remainingKm(), m.energyKm(), m.rate(), m.average(), m.history.average(), m.fullKm(), s.kw,
                Double.isFinite(rowOdo) ? s.odo - rowOdo : 0, net * 1000, regen * 1000, unmeasured, minKw, maxKw);
        rowOdo = s.odo;
        rowSoc = m.lastSoc;
        net = regen = unmeasured = 0;
        minKw = maxKw = Double.NaN;
        append(row);
        return row;
    }

    private void append(String row) {
        try {
            if (current.length() > MAX_BYTES) {
                if (previous.exists() && !previous.delete()) throw new IOException("cannot rotate");
                if (!current.renameTo(previous)) throw new IOException("cannot rotate");
            }
            boolean fresh = !current.exists() || current.length() == 0;
            try (Writer w = new OutputStreamWriter(new FileOutputStream(current, true), StandardCharsets.UTF_8)) {
                if (fresh) w.write(HEADER + "\n");
                w.write(row + "\n");
            }
        } catch (IOException | SecurityException e) {
            // A full disk or a missing directory must never stop range sampling.
        }
    }

    /** Print the header and the last {@code rows} rows across the rotated and current file. */
    void print(PrintWriter out, int rows) {
        ArrayDeque<String> tail = new ArrayDeque<>();
        for (File f : new File[]{previous, current}) {
            if (!f.exists()) continue;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                for (String line; (line = r.readLine()) != null;) {
                    if (line.startsWith("time,")) continue;
                    tail.addLast(line);
                    if (tail.size() > rows) tail.removeFirst();
                }
            } catch (IOException e) {
                out.println("# cannot read " + f.getName() + ": " + e);
            }
        }
        out.println(HEADER);
        for (String line : tail) out.println(line);
        out.println("# rows=" + tail.size() + " bytes=" + (current.length() + previous.length()));
    }
}
