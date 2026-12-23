package com.sgmwstarlight.starrange;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import java.util.Locale;

/** Consumption or remaining range over distance, coloured against the long-term average. */
final class EnergyChart extends View {
    private static final int POINTS = 96;
    private static final float LEFT = 26, RIGHT = 92, TOP = 64, BOTTOM = 46;
    private final MileageUi ui;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private boolean range, labelled;
    private double reference = Double.NaN, total;
    // Resampled curve: position in km, value, and consumption used for the colour.
    private float[] x = new float[0], y = x, use = x;
    private String empty = "";
    // Touched position in km, NaN when nothing is selected.
    private double cursor = Double.NaN;
    private static final long CURSOR_MS = 3000;
    private final Runnable clear = () -> { cursor = Double.NaN; invalidate(); };

    EnergyChart(MileageUi ui) {
        super(ui.c);
        this.ui = ui;
        dash.setStyle(Paint.Style.STROKE);
        dash.setPathEffect(new DashPathEffect(new float[]{5, 5}, 0));
        dash.setStrokeWidth(1.2f);
        dash.setColor(ui.grid);
    }

    void show(Journey.Part part, boolean rangeMode, double average) {
        if (range != rangeMode || part == null || part.length.length == 0) cursor = Double.NaN;
        range = rangeMode;
        labelled = Double.isFinite(average);
        // Before a long-term average exists, compare with this span itself.
        reference = labelled || part == null ? average : part.rate;
        int n = part == null ? 0 : part.length.length;
        total = 0;
        for (int i = 0; i < n; i++) total += part.length[i];
        // Merge bins by distance so short and long journeys draw equally fast.
        int size = Math.min(n, POINTS);
        float[] px = new float[size + 1], py = new float[size + 1], pu = new float[size + 1];
        int count = 0;
        double at = 0;
        for (int i = 0, group = 0; group < size; group++) {
            int end = (int)((long)(group + 1) * n / size);
            double km = 0, kwh = 0, known = 0;
            float last = Float.NaN;
            for (; i < end; i++) {
                km += part.length[i];
                if (!Float.isNaN(part.use[i])) { kwh += part.use[i] * part.length[i]; known += part.length[i]; }
                if (!Float.isNaN(part.range[i])) last = part.range[i];
            }
            float value = known > 0 ? (float)(kwh / known) : Float.NaN;
            at += km;
            float v = range ? last : value;
            if (Float.isNaN(v)) continue;
            if (range && count == 0 && Double.isFinite(part.startRange) && at - km < 1e-6) {
                px[0] = 0; py[0] = (float)part.startRange; pu[0] = value; count = 1;
            }
            px[count] = (float)(range ? at : at - km / 2);
            py[count] = v;
            pu[count++] = value;
        }
        x = java.util.Arrays.copyOf(px, count);
        y = java.util.Arrays.copyOf(py, count);
        use = java.util.Arrays.copyOf(pu, count);
        if (!range) y = smooth(y);
        empty = range && n > 0 ? "行驶后开始记录续航曲线" : "行驶后显示能耗曲线";
        invalidate();
    }

    void clearCursor() {
        removeCallbacks(clear);
        cursor = Double.NaN;
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (x.length < 2) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                getParent().requestDisallowInterceptTouchEvent(true);
                removeCallbacks(clear);
                cursor = Math.max(0, Math.min(total, (e.getX() - LEFT) / (getWidth() - LEFT - RIGHT) * total));
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                postDelayed(clear, CURSOR_MS);
                return true;
            case MotionEvent.ACTION_CANCEL:
                postDelayed(clear, CURSOR_MS);
                return true;
            default: return true;
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        int i = selected();
        if (i >= 0) announceForAccessibility(position(i) + " " + value(i));
        return true;
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(clear);
        super.onDetachedFromWindow();
    }

    /** Nearest point of the curve to the touched position, -1 when none. */
    private int selected() {
        if (Double.isNaN(cursor) || x.length < 2) return -1;
        int best = 0;
        for (int i = 1; i < x.length; i++) if (Math.abs(x[i] - cursor) < Math.abs(x[best] - cursor)) best = i;
        return best;
    }
    private String position(int i) { return String.format(Locale.US, "第 %.1f km", x[i]); }
    private String value(int i) {
        return range ? String.format(Locale.US, "续航 %.0f km", y[i])
                : String.format(Locale.US, "%.1f kWh/100km", y[i]).replace('-', '−');
    }
    private String detail(int i) {
        if (range) return Float.isNaN(use[i]) ? ""
                : String.format(Locale.US, "该段 %.1f kWh/100km", use[i]).replace('-', '−');
        if (!labelled) return "";
        double delta = y[i] - reference;
        return String.format(Locale.US, "%s平均 %.1f", delta >= 0 ? "高于" : "低于", Math.abs(delta));
    }

    private void drawCursor(Canvas c, float bottom, float right) {
        int i = selected();
        if (i < 0) return;
        float at = px(i), level = py(i);
        String[] lines = {position(i), value(i), detail(i)};
        boolean third = !lines[2].isEmpty();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(ui.ink);
        c.drawLine(at, TOP, at, bottom, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(at, level, 10, p);
        p.setColor((range ? over(i) : y[i] > reference) ? ui.above : ui.below);
        c.drawCircle(at, level, 6.5f, p);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTextSize(20);
        float width = Math.max(p.measureText(lines[0]), p.measureText(lines[2]));
        p.setTextSize(27);
        width = Math.max(width, p.measureText(lines[1])) + 40;
        float height = third ? 116 : 88;
        // Beside the line, on the side with room, so a finger does not cover it.
        float left = at + 18 + width <= right ? at + 18 : at - 18 - width, top = TOP + 6;
        p.setColor(ui.popup);
        p.setShadowLayer(14, 0, 4, 0x50000000);
        c.drawRoundRect(left, top, left + width, top + height, 16, 16, p);
        p.clearShadowLayer();
        p.setTextSize(20);
        text(c, lines[0], left + 20, top + 32, ui.muted);
        p.setTextSize(27);
        text(c, lines[1], left + 20, top + 66, ui.ink);
        p.setTextSize(20);
        if (third) text(c, lines[2], left + 20, top + 97, ui.muted);
    }

    // Traffic lights make single 100 m stretches jump. Three points keep hills visible.
    private static float[] smooth(float[] v) {
        if (v.length < 8) return v;
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) {
            float a = v[Math.max(0, i - 1)], b = v[i], c = v[Math.min(v.length - 1, i + 1)];
            out[i] = (a + 2 * b + c) / 4;
        }
        return out;
    }

    private void curve() {
        path.rewind();
        path.moveTo(px(0), py(0));
        for (int i = 1; i < x.length; i++) {
            float middle = (px(i - 1) + px(i)) / 2;
            path.cubicTo(middle, py(i - 1), middle, py(i), px(i), py(i));
        }
    }
    private float low, high;
    private float px(int i) { return LEFT + (float)(x[i] / Math.max(total, 1e-6)) * (getWidth() - LEFT - RIGHT); }
    private float yAt(double v) {
        double f = (Math.max(low, Math.min(high, v)) - low) / (high - low);
        return (float)(getHeight() - BOTTOM - f * (getHeight() - TOP - BOTTOM));
    }
    private float py(int i) { return yAt(y[i]); }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight(), right = w - RIGHT, bottom = h - BOTTOM;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(ui.grid);
        c.drawRoundRect(1, 1, w - 1, h - 1, 18, 18, p);

        float max = 0;
        for (float v : y) max = Math.max(max, v);
        float step;
        if (range) {
            step = max <= 100 ? 25 : max <= 200 ? 50 : max <= 400 ? 100 : 125;
            low = 0;
            high = Math.max(step, (float)Math.ceil(max / step) * step);
        } else {
            low = -20; high = 60; step = 20;
        }
        p.setTypeface(null);
        p.setTextSize(20);
        p.setTextAlign(Paint.Align.LEFT);
        for (float v = low; v <= high + 0.1f; v += step) {
            float level = yAt(v);
            path.rewind(); path.moveTo(LEFT, level); path.lineTo(right, level);
            c.drawPath(path, dash);
            text(c, Integer.toString(Math.round(v)), right + 16, level + 7, ui.muted);
        }
        float legend = text(c, "高于平均", LEFT, 38, ui.ink);
        line(c, legend + 10, ui.above);
        legend = text(c, "低于平均", legend + 58, 38, ui.ink);
        line(c, legend + 10, ui.below);
        if (labelled) text(c, String.format(Locale.US, "平均 %.1f kWh/100km", reference), legend + 66, 38, ui.muted);
        p.setTextAlign(Paint.Align.RIGHT);
        text(c, range ? "续航 (km)" : "kWh/100km", w - 22, 38, ui.muted);

        if (x.length < 2) {
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(25);
            text(c, empty, (LEFT + right) / 2, (TOP + bottom) / 2 + 8, ui.muted);
            return;
        }
        for (int i = 0; i <= 5; i++) {
            float at = LEFT + (right - LEFT) * i / 5;
            p.setTextAlign(i == 0 ? Paint.Align.LEFT : i == 5 ? Paint.Align.RIGHT : Paint.Align.CENTER);
            double km = total * i / 5;
            text(c, i == 0 ? "0 km" : String.format(Locale.US, total < 50 || i == 5 ? "%.1f" : "%.0f", km), at, h - 15, ui.muted);
        }

        float base = range ? bottom : yAt(Double.isFinite(reference) ? reference : 0);
        // Hairline bars between the curve and the average (or the axis for range).
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        int k = 0;
        for (float at = px(0); at <= px(x.length - 1) + 0.5f; at += 6) {
            while (k < x.length - 2 && px(k + 1) < at) k++;
            float a = px(k), b = px(k + 1), t = b > a ? Math.max(0, Math.min(1, (at - a) / (b - a))) : 0;
            t = t * t * (3 - 2 * t);
            float level = py(k) + t * (py(k + 1) - py(k));
            boolean over = range ? over(t < 0.5f ? k : k + 1) : level < base;
            p.setColor((over ? ui.above : ui.below) & 0xffffff | 0x78000000);
            c.drawLine(at, level, at, base, p);
        }
        p.setStrokeWidth(3.4f);
        p.setStrokeJoin(Paint.Join.ROUND);
        curve();
        if (range) {
            for (int i = 0; i < x.length - 1; i++) {
                p.setColor(over(i + 1) ? ui.above : ui.below);
                c.save();
                c.clipRect(px(i) - (i == 0 ? 3 : 0), 0, px(i + 1), h);
                c.drawPath(path, p);
                c.restore();
            }
        } else {
            p.setStrokeWidth(1.5f); p.setColor(ui.muted);
            c.drawLine(LEFT, base, right, base, p);
            p.setStrokeWidth(3.4f);
            for (int side = 0; side < 2; side++) {
                c.save();
                if (side == 0) c.clipRect(0, 0, w, base); else c.clipRect(0, base, w, h);
                p.setColor(side == 0 ? ui.above : ui.below);
                c.drawPath(path, p);
                c.restore();
            }
        }
        int end = x.length - 1;
        p.setStyle(Paint.Style.FILL);
        p.setColor(ui.ink);
        c.drawCircle(px(end), py(end), 9, p);
        p.setColor(ui.bg);
        c.drawCircle(px(end), py(end), 4.5f, p);
        drawCursor(c, bottom, right);
    }

    private boolean over(int i) {
        // Stretches without energy data keep the neutral "above" colour off.
        return !Float.isNaN(use[i]) && use[i] > reference;
    }

    private float text(Canvas c, String s, float at, float line, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawText(s, at, line, p);
        return at + p.measureText(s);
    }

    private void line(Canvas c, float at, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRoundRect(at, 29, at + 26, 33, 2, 2, p);
    }
}
