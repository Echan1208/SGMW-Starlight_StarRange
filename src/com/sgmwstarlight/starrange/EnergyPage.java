package com.sgmwstarlight.starrange;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import java.util.Locale;
import static com.sgmwstarlight.starrange.MileageUi.*;

/** 行程能耗: headline figures, curve and breakdown for the trip or since the last charge. */
final class EnergyPage extends LinearLayout {
    private static final String[] SPANS = {"本次行程", "自上次充电后"};
    private static final String[] ITEMS = {"驱动", "空调与设备", "动能回收", "驻车用电"};
    private static final int[] GLYPHS = {WHEEL, THERMO, RECOVER, PARKED};
    private final MileageUi ui;
    private final SharedPreferences prefs;
    private final TextView span, perHead, note;
    private final TextView[] modes = new TextView[2];
    private final Figure used, driven, rate;
    private final EnergyChart chart;
    private final Row[] rows = new Row[ITEMS.length];
    private boolean sinceCharge, range;
    private Journey.Snapshot snapshot;

    EnergyPage(MileageUi ui, SharedPreferences prefs, Runnable info) {
        super(ui.c);
        this.ui = ui;
        this.prefs = prefs;
        range = prefs.getBoolean("rangeChart", false);
        sinceCharge = prefs.getBoolean("sinceCharge", false);
        setOrientation(VERTICAL);
        LinearLayout head = ui.line(false);
        LinearLayout pick = ui.line(false);
        pick.setPadding(8, 0, 14, 0);
        pick.setBackground(touch(0, 14));
        pick.setContentDescription("选择统计范围");
        span = ui.text("", 30, ui.ink, false);
        pick.addView(span, lp(WRAP, MATCH));
        ui.gap(pick, 12, 1);
        pick.addView(ui.mark(DOWN, ui.ink), lp(26, 26));
        pick.setOnClickListener(this::choose);
        head.addView(pick, lp(WRAP, MATCH));
        ui.gap(head, 10, 1);
        Mark about = ui.mark(INFO, ui.muted);
        about.setPadding(12, 12, 12, 12);
        about.setBackground(touch(0, 27));
        about.setContentDescription("能耗说明");
        about.setOnClickListener(v -> info.run());
        head.addView(about, lp(54, 54));
        addView(head, lp(MATCH, 58));

        LinearLayout figures = ui.line(false);
        figures.setPadding(8, 0, 0, 0);
        figures.addView(used = new Figure("km", "消耗续航"), lp(WRAP, MATCH));
        ui.gap(figures, 58, 1);
        figures.addView(driven = new Figure("km", "实际行驶"), lp(WRAP, MATCH));
        ui.gap(figures, 58, 1);
        figures.addView(rate = new Figure("kWh/100km", "行驶能耗"), lp(WRAP, MATCH));
        figures.addView(new View(ui.c), weighted(0, 1, 1));
        LinearLayout segment = ui.line(false);
        segment.setPadding(5, 5, 5, 5);
        segment.setBackground(round(ui.track, 18));
        for (int i = 0; i < 2; i++) {
            boolean value = i == 0;
            TextView option = modes[i] = ui.text(value ? "续航" : "能耗", 23, ui.ink, false);
            option.setGravity(Gravity.CENTER);
            option.setOnClickListener(v -> {
                range = value;
                prefs.edit().putBoolean("rangeChart", value).apply();
                bind();
            });
            segment.addView(option, weighted(0, MATCH, 1));
        }
        figures.addView(segment, lp(292, 70));
        addView(figures, lp(MATCH, 100));
        ui.gap(this, 1, 10);
        chart = new EnergyChart(ui);
        addView(chart, weighted(MATCH, 0, 1));
        ui.gap(this, 1, 20);

        LinearLayout table = ui.line(true);
        table.setBackground(round(ui.sheet, 20));
        table.setPadding(34, 8, 34, 10);
        LinearLayout titles = ui.line(false);
        titles.addView(ui.text("能耗项", 22, ui.muted, false), weighted(0, MATCH, 3));
        perHead = ui.text("", 22, ui.muted, false);
        titles.addView(perHead, weighted(0, MATCH, 2));
        titles.addView(ui.text("电量 (kWh)", 22, ui.muted, false), weighted(0, MATCH, 2));
        titles.addView(ui.text("占比", 22, ui.muted, false), weighted(0, MATCH, 3.2f));
        table.addView(titles, lp(MATCH, 50));
        for (int i = 0; i < rows.length; i++) table.addView(rows[i] = new Row(i), lp(MATCH, 51));
        note = ui.text("", 19, ui.muted, false);
        note.setVisibility(GONE);
        table.addView(note, lp(MATCH, 32));
        addView(table, lp(MATCH, WRAP));
        bind();
    }

    void select(boolean charge) {
        if (sinceCharge != charge) chart.clearCursor();
        sinceCharge = charge;
        prefs.edit().putBoolean("sinceCharge", charge).apply();
        bind();
    }

    private void choose(View anchor) {
        LinearLayout list = ui.line(true);
        list.setBackground(round(ui.popup, 18));
        list.setPadding(8, 8, 8, 8);
        PopupWindow menu = new PopupWindow(list, 300, WRAP, true);
        menu.setElevation(18);
        menu.setBackgroundDrawable(round(ui.popup, 18));
        for (int i = 0; i < SPANS.length; i++) {
            boolean charge = i == 1;
            TextView item = ui.text(SPANS[i], 25, ui.ink, charge == sinceCharge);
            item.setPadding(24, 0, 24, 0);
            item.setBackground(touch(charge == sinceCharge ? ui.track : 0, 12));
            item.setOnClickListener(v -> { menu.dismiss(); select(charge); });
            list.addView(item, lp(MATCH, 68));
        }
        menu.showAsDropDown(anchor, 0, 6);
    }

    void update(Journey.Snapshot next) {
        if (next == snapshot) return;
        snapshot = next;
        bind();
    }

    private static String signed(double v, int digits) {
        if (!Double.isFinite(v)) return "—";
        String text = String.format(Locale.US, "%." + digits + "f", Math.abs(v));
        return v < 0 && Double.parseDouble(text) != 0 ? "−" + text : text;
    }

    private void bind() {
        span.setText(SPANS[sinceCharge ? 1 : 0]);
        for (int i = 0; i < 2; i++) {
            boolean on = (i == 0) == range;
            modes[i].setSelected(on);
            modes[i].setBackground(touch(on ? ui.pick : 0, 14));
            modes[i].setTextColor(on ? ui.ink : ui.muted);
            modes[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        Journey.Part part = snapshot == null ? null : sinceCharge ? snapshot.since : snapshot.trip;
        if (part != null && !part.present) part = null;
        used.bind(snapshot == null ? "—" : part == null ? "0.0" : SummaryPage.decimal(part.cltcKm));
        driven.bind(snapshot == null ? "—" : part == null ? "0.0" : SummaryPage.decimal(part.km));
        rate.bind(part == null ? "—" : SummaryPage.decimal(part.rate));
        chart.show(part, range, snapshot == null ? Double.NaN : snapshot.average);

        perHead.setText(range ? "折合续航 (km)" : "kWh/100km");
        boolean detail = part != null && part.detailKm + part.park > 0.02;
        double[] kwh = detail ? new double[]{part.drive, part.aux, -part.regen, part.park} : null;
        boolean drove = detail && part.detailKm >= 0.1;
        double gross = detail ? part.drive + part.aux + Math.max(0, part.park) : 0;
        for (int i = 0; i < rows.length; i++) {
            // Parked use alone says nothing about how driving splits up.
            if (!detail || !drove && i < 3) { rows[i].bind("—", "—", Double.NaN); continue; }
            // Parked use has no distance of its own, so it gets no per-100-km figure.
            double per = range ? kwh[i] * 100 / snapshot.rate
                    : i == 3 || part.detailKm < 0.3 ? Double.NaN : 100 * kwh[i] / part.detailKm;
            rows[i].bind(signed(per, 1), signed(kwh[i], 2), drove && gross > 0 ? kwh[i] / gross : Double.NaN);
        }
        boolean partial = detail && part.km - part.detailKm > 0.5;
        note.setVisibility(partial ? VISIBLE : GONE);
        if (partial) note.setText(!drove ? "驱动等分项从下次行驶开始统计" : String.format(Locale.US, "分项来自其中最近 %.1f km", part.detailKm));
    }

    private final class Figure extends LinearLayout {
        private final TextView number;
        Figure(String unit, String name) {
            super(ui.c);
            setGravity(Gravity.CENTER_VERTICAL);
            number = ui.text("", 66, ui.ink, false);
            number.setTypeface(NUMBER);
            addView(number, lp(WRAP, WRAP));
            ui.gap(this, 12, 1);
            LinearLayout side = ui.line(true);
            side.addView(ui.text(unit, 20, ui.muted, false), lp(WRAP, 27));
            side.addView(ui.text(name, 21, ui.muted, false), lp(WRAP, 29));
            addView(side, lp(WRAP, WRAP));
        }
        void bind(String value) { if (!value.contentEquals(number.getText())) number.setText(value); }
    }

    private final class Row extends LinearLayout {
        private final TextView per, energy, share;
        private final Bar bar;
        private final int color;
        Row(int i) {
            super(ui.c);
            setGravity(Gravity.CENTER_VERTICAL);
            color = i == 2 ? ui.below : i == 0 ? ui.above : i == 1 ? ui.blue : ui.muted;
            LinearLayout name = ui.line(false);
            name.addView(ui.mark(GLYPHS[i], ui.icon), lp(28, 28));
            ui.gap(name, 16, 1);
            name.addView(ui.text(ITEMS[i], 24, ui.ink, false), lp(WRAP, MATCH));
            if (i == 1) {
                TextView hint = ui.text("估算", 18, ui.muted, false);
                hint.setPadding(12, 0, 0, 0);
                name.addView(hint, lp(WRAP, MATCH));
            }
            addView(name, weighted(0, MATCH, 3));
            per = value(); addView(per, weighted(0, MATCH, 2));
            energy = value(); addView(energy, weighted(0, MATCH, 2));
            LinearLayout part = ui.line(false);
            share = value();
            share.setTextColor(color == ui.muted ? ui.ink : color);
            part.addView(share, lp(92, MATCH));
            part.addView(bar = new Bar(ui.c, color, ui.track), weighted(0, 8, 1));
            addView(part, weighted(0, MATCH, 3.2f));
        }
        private TextView value() {
            TextView v = ui.text("", 25, ui.ink, false);
            v.setTypeface(NUMBER);
            return v;
        }
        void bind(String a, String b, double part) {
            per.setText(a);
            energy.setText(b);
            boolean known = Double.isFinite(part);
            share.setText(known ? signed(100 * part, 0) + "%" : "—");
            bar.set(known ? (float)Math.min(1, Math.abs(part)) : 0);
        }
    }

    private static final class Bar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color, track;
        private float share;
        Bar(Context c, int color, int track) { super(c); this.color = color; this.track = track; }
        void set(float value) { if (share != value) { share = value; invalidate(); } }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float h = getHeight();
            p.setColor(track);
            c.drawRoundRect(0, 0, getWidth(), h, h / 2, h / 2, p);
            if (share <= 0) return;
            p.setColor(color);
            c.drawRoundRect(0, 0, Math.max(h, getWidth() * share), h, h / 2, h / 2, p);
        }
    }
}
