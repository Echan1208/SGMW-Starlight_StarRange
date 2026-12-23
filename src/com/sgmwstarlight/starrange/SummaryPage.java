package com.sgmwstarlight.starrange;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import static com.sgmwstarlight.starrange.MileageUi.*;

/** 行程汇总: range line, current trip, since charge, lifetime, recent use, today and month. */
final class SummaryPage extends LinearLayout {
    interface Open { void energy(boolean sinceCharge); }
    private final MileageUi ui;
    private final TextView estimate, instrument, date;
    private final Big tripKm, tripTime, tripRate;
    private final Small sinceKm, sinceRate, total, recent, today, month, used;
    private final Badge badge;
    private final SimpleDateFormat calendar = new SimpleDateFormat("yyyy年M月d日  EEEE", Locale.CHINA);
    private long dateMinute = -1;

    SummaryPage(MileageUi ui, Open open, View resume) {
        super(ui.c);
        this.ui = ui;
        setOrientation(VERTICAL);
        LinearLayout top = ui.line(false);
        top.setPadding(6, 0, 8, 0);
        top.addView(ui.mark(BATTERY, ui.good), lp(34, 34));
        ui.gap(top, 14, 1);
        estimate = ui.text("", 32, ui.ink, false);
        top.addView(estimate, lp(WRAP, MATCH));
        ui.gap(top, 40, 1);
        top.addView(ui.mark(FLAG, ui.icon), lp(30, 30));
        ui.gap(top, 14, 1);
        instrument = ui.text("", 32, ui.ink, false);
        top.addView(instrument, lp(WRAP, MATCH));
        top.addView(new View(ui.c), weighted(0, 1, 1));
        top.addView(resume, lp(210, 54));
        date = ui.text("", 23, ui.muted, false);
        date.setPadding(24, 0, 0, 0);
        top.addView(date, lp(WRAP, MATCH));
        addView(top, lp(MATCH, 58));
        ui.gap(this, 1, 18);

        LinearLayout trip = card("本次行程", NAVIGATE, ui.blue, true);
        trip.setOnClickListener(v -> open.energy(false));
        LinearLayout values = ui.line(false);
        trip.addView(values, weighted(MATCH, 0, 1));
        values.addView(tripKm = new Big("总里程"), weighted(0, MATCH, 1));
        values.addView(tripTime = new Big("总时长"), weighted(0, MATCH, 1));
        values.addView(tripRate = new Big("行驶电耗"), weighted(0, MATCH, 1.15f));
        addView(trip, weighted(MATCH, 0, 1.22f));
        ui.gap(this, 1, 22);

        LinearLayout middle = ui.line(false);
        LinearLayout since = card("自上次充电后", CHARGED, ui.good, true);
        since.setOnClickListener(v -> open.energy(true));
        values = row(since);
        values.addView(sinceKm = new Small("总里程", "km"), weighted(0, MATCH, 1));
        values.addView(sinceRate = new Small("行驶电耗", "kWh/100km"), weighted(0, MATCH, 1.25f));
        middle.addView(since, weighted(0, MATCH, 1));
        ui.gap(middle, 22, 1);
        LinearLayout life = card("生涯总计", STAR, ui.warm, false);
        values = row(life);
        values.addView(total = new Small("总里程", "km"), weighted(0, MATCH, 1));
        values.addView(badge = new Badge(ui.c), lp(74, 82));
        ui.gap(values, 8, 1);
        middle.addView(life, weighted(0, MATCH, 1));
        addView(middle, weighted(MATCH, 0, 1));
        ui.gap(this, 1, 22);

        LinearLayout bottom = ui.line(false);
        LinearLayout box = card("近期电耗", PULSE, ui.blue, false);
        row(box).addView(recent = new Small("最近 50 km", "kWh/100km"), weighted(0, MATCH, 1));
        bottom.addView(box, weighted(0, MATCH, 1));
        ui.gap(bottom, 22, 1);
        box = card("当日里程", CALENDAR, ui.blue, false);
        row(box).addView(today = new Small("今日行驶", "km"), weighted(0, MATCH, 1));
        bottom.addView(box, weighted(0, MATCH, 1));
        ui.gap(bottom, 22, 1);
        box = card("本月统计", MONTH, ui.blue, false);
        values = row(box);
        values.addView(month = new Small("本月里程", "km"), weighted(0, MATCH, 1));
        values.addView(used = new Small("本月消耗电量", "kWh"), weighted(0, MATCH, 1));
        bottom.addView(box, weighted(0, MATCH, 1.35f));
        addView(bottom, weighted(MATCH, 0, 1));
        update(Reading.MISSING, null);
    }

    private LinearLayout card(String name, int glyph, int color, boolean more) {
        LinearLayout body = ui.line(true);
        body.setBackground(more ? touch(ui.sheet, 20) : round(ui.sheet, 20));
        body.setPadding(34, 0, 30, 0);
        LinearLayout head = ui.line(false);
        head.addView(ui.mark(glyph, color), lp(31, 31));
        ui.gap(head, 15, 1);
        head.addView(ui.text(name, 27, ui.ink, false), weighted(0, MATCH, 1));
        if (more) head.addView(ui.mark(MORE, ui.muted), lp(28, 28));
        body.addView(head, lp(MATCH, 76));
        ui.rule(body, 0);
        return body;
    }

    private LinearLayout row(LinearLayout card) {
        LinearLayout row = ui.line(false);
        card.addView(row, weighted(MATCH, 0, 1));
        return row;
    }

    void update(Reading r, Journey.Snapshot j) {
        long now = System.currentTimeMillis();
        if (dateMinute != now / 60000) {
            dateMinute = now / 60000;
            date.setText(calendar.format(new Date(now)));
        }
        set(estimate, "预估续航  ", r.remaining, "km");
        set(instrument, "CLTC续航  ", r.instrument, "km");
        Journey.Part trip = j == null ? null : j.trip, since = j == null ? null : j.since;
        boolean known = trip != null && trip.present;
        tripKm.bind(trip == null ? "—" : known ? decimal(trip.km) : "0.0", "km");
        tripTime.duration(trip == null ? -1 : known ? trip.duration : 0);
        tripRate.bind(known ? decimal(trip.rate) : "—", "kWh/100km");
        sinceKm.bind(r.since);
        sinceRate.bind(since == null ? "—" : decimal(since.rate));
        total.bind(r.odometer);
        recent.bind(r.avg);
        today.bind(r.today);
        month.bind(r.monthly);
        used.bind(r.used);
        badge.set(r.odometer);
    }

    static String decimal(double x) {
        return Double.isFinite(x) ? String.format(Locale.US, "%.1f", x) : "—";
    }

    private void set(TextView view, String name, String value, String unit) {
        String text = name + value + " " + unit;
        if (text.contentEquals(view.getText())) return;
        SpannableStringBuilder label = new SpannableStringBuilder(text);
        int a = name.length(), b = a + value.length(), flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        label.setSpan(new AbsoluteSizeSpan(23), 0, a, flags);
        label.setSpan(new ForegroundColorSpan(ui.muted), 0, a, flags);
        label.setSpan(new AbsoluteSizeSpan(23), b, text.length(), flags);
        view.setText(label);
    }

    /** A large number with its unit above its name, as in the current trip card. */
    private final class Big extends LinearLayout {
        private final TextView number, unit;
        private String last;
        Big(String name) {
            super(ui.c);
            setGravity(Gravity.CENTER_VERTICAL);
            number = ui.text("", 76, ui.ink, false);
            number.setTypeface(NUMBER);
            addView(number, lp(WRAP, WRAP));
            ui.gap(this, 14, 1);
            LinearLayout side = ui.line(true);
            unit = ui.text("", 22, ui.muted, false);
            side.addView(unit, lp(WRAP, 29));
            side.addView(ui.text(name, 23, ui.muted, false), lp(WRAP, 31));
            addView(side, lp(WRAP, WRAP));
        }
        void bind(CharSequence value, String suffix) {
            if ((value + suffix).equals(last)) return;
            last = value + suffix;
            number.setText(value);
            unit.setText(suffix);
        }
        void duration(long ms) {
            if (ms < 0) { bind("—", "min"); return; }
            long minutes = ms / 60000, hours = minutes / 60;
            if (hours == 0) { bind(Long.toString(minutes), "min"); return; }
            SpannableStringBuilder text = new SpannableStringBuilder(hours + " h " + minutes % 60);
            int a = Long.toString(hours).length();
            text.setSpan(new AbsoluteSizeSpan(28), a, a + 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(ui.muted), a, a + 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            bind(text, "min");
        }
    }

    private final class Small extends LinearLayout {
        private final TextView number;
        private final String unit;
        private String last;
        Small(String name, String unit) {
            super(ui.c);
            this.unit = unit;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_VERTICAL);
            number = ui.text("", 42, ui.ink, false);
            number.setTypeface(NUMBER);
            addView(number, lp(WRAP, 54));
            addView(ui.text(name, 21, ui.muted, false), lp(WRAP, 32));
            bind("—");
        }
        void bind(String value) {
            if (value.equals(last)) return;
            last = value;
            SpannableStringBuilder text = new SpannableStringBuilder(value + " " + unit);
            text.setSpan(new AbsoluteSizeSpan(22), value.length(), text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(ui.muted), value.length(), text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            number.setText(text);
        }
    }

    /** Milestone badge: the last full 5,000 km. */
    private static final class Badge extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private String text = "";
        Badge(Context c) { super(c); setVisibility(INVISIBLE); }
        void set(String odometer) {
            int km = 0;
            try { km = (int)(Double.parseDouble(odometer.replace(",", "")) / 5000) * 5000; }
            catch (NumberFormatException waiting) { /* no odometer yet */ }
            String next = km == 0 ? "" : Integer.toString(km);
            if (next.equals(text)) return;
            text = next;
            setVisibility(km == 0 ? INVISIBLE : VISIBLE);
            invalidate();
        }
        private void hexagon(Canvas c, float r, int color) {
            path.rewind();
            for (int i = 0; i < 6; i++) {
                double a = Math.toRadians(60 * i - 90);
                float x = getWidth() / 2f + r * (float)Math.cos(a), y = getHeight() / 2f + r * (float)Math.sin(a);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
            p.setColor(color);
            c.drawPath(path, p);
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float r = Math.min(getWidth() / 1.74f, getHeight() / 2f);
            hexagon(c, r, 0xffd8343a);
            hexagon(c, r * 0.88f, 0xffe9b56a);
            hexagon(c, r * 0.80f, 0xff2a1a14);
            p.setColor(0xffffe3b3);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(NUMBER);
            p.setTextSize(r * 0.46f);
            c.drawText(text, getWidth() / 2f, getHeight() / 2f - (p.ascent() + p.descent()) / 2, p);
        }
    }
}
