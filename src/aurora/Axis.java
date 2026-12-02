package aurora;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Display limits and transform for one parameter on one axis.
 *
 * <p>Transforms are the same as v0.2 (linear, log, logicle with T/M/W/A, arcsinh). New: the
 * transformed values of every event are cached and only recomputed when the transform settings
 * change, so zooming and panning no longer re-run the logicle root-finder for every event on
 * every repaint.
 */
final class Axis {
    enum Mode {
        LINEAR("Linear"), LOG("Logarithmic"), LOGICLE("Logicle (biexponential)"), ASINH("Arcsinh");
        final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    Mode mode;
    double t, m = 4.5, w = 0.5, a = 0, cofactor = 150, lo, hi;
    final float[] column;
    final int parameter;

    Axis(FcsFile f, int p) {
        column = f.values[p];
        parameter = p;
        t = Math.max(1, f.ranges[p]);
        for (float v : column) if (Double.isFinite(v)) t = Math.max(t, v);
        mode = f.linear[p] ? Mode.LINEAR : Mode.LOGICLE;
        full();
    }

    void copyFrom(Axis o) {
        mode = o.mode;
        t = o.t;
        m = o.m;
        w = o.w;
        a = o.a;
        cofactor = o.cofactor;
        lo = o.lo;
        hi = o.hi;
    }

    static double asinh(double z) {
        return Math.copySign(Math.log(Math.abs(z) + Math.hypot(z, 1)), z);
    }

    /** Logicle (Parks, Roederer & Moore 2006) via the biexponential inverse and bisection. */
    static final class Logicle {
        final double b, d, x1, ratio, k;

        Logicle(double t, double m, double w, double a) {
            b = (m + a) * Math.log(10);
            double wn = w / (m + a);
            x1 = (a + w) / (m + a);
            double x0 = x1 + wn;
            double l = 0, h = b;
            for (int i = 0; i < 80; i++) {
                double mid = (l + h) / 2;
                if (2 * Math.log(mid / b) + wn * (b + mid) > 0) h = mid;
                else l = mid;
            }
            d = (l + h) / 2;
            ratio = Math.exp((x0 - x1) * (b + d));
            k = t / (Math.expm1(b * (1 - x1)) - ratio * Math.expm1(-d * (1 - x1)));
        }

        double inv(double x) {
            double u = Math.abs(x - x1);
            return Math.copySign(k * (Math.expm1(b * u) - ratio * Math.expm1(-d * u)), x - x1);
        }

        // Lookup table of u -> f(u) = inv(x1 + u) for u >= 0, used to seed Newton's method.
        private static final int TABLE = 2048;
        private final double[] tu = new double[TABLE + 1], tf = new double[TABLE + 1];

        private boolean tableReady;

        private void init() {
            double umax = 2 * Math.max(1, 1 - x1);
            for (int i = 0; i <= TABLE; i++) {
                tu[i] = umax * i / TABLE;
                tf[i] = f(tu[i]);
            }
            tableReady = true;
        }

        private double f(double u) {
            return k * (Math.expm1(b * u) - ratio * Math.expm1(-d * u));
        }

        private double df(double u) {
            return k * (b * Math.exp(b * u) + ratio * d * Math.exp(-d * u));
        }

        double scale(double v) {
            if (v == 0) return x1;
            if (!tableReady) init();
            double z = Math.abs(v);
            if (!(z < tf[TABLE])) return bisect(v);
            int lo = 0, hi = TABLE;
            while (hi - lo > 1) {
                int mid = (lo + hi) >>> 1;
                if (tf[mid] < z) lo = mid;
                else hi = mid;
            }
            double a = tu[lo], c = tu[hi];
            double u = a + (c - a) * (z - tf[lo]) / (tf[hi] - tf[lo]);
            for (int it = 0; it < 60; it++) {
                double fu = f(u) - z;
                if (fu == 0) break;
                if (fu > 0) c = u;
                else a = u;
                double nu = u - fu / df(u);
                if (!(nu > a && nu < c)) nu = (a + c) / 2;
                if (nu == u || c - a <= 1e-16) break;
                u = nu;
            }
            return x1 + Math.copySign(u, v);
        }

        /** v0.2 algorithm; used for values beyond the lookup table. */
        double bisect(double v) {
            if (v == 0) return x1;
            double z = Math.abs(v), l = x1, h = Math.max(1, x1 + 1);
            while (inv(h) < z && h < 100) h = x1 + 2 * (h - x1);
            for (int i = 0; i < 55; i++) {
                double mid = (l + h) / 2;
                if (inv(mid) < z) l = mid;
                else h = mid;
            }
            return x1 + Math.copySign((l + h) / 2 - x1, v);
        }
    }

    private Logicle cached;
    private double ct, cm, cw, ca;

    Logicle logicle() {
        if (cached == null || ct != t || cm != m || cw != w || ca != a) {
            cached = new Logicle(t, m, w, a);
            ct = t;
            cm = m;
            cw = w;
            ca = a;
        }
        return cached;
    }

    double tr(double v) {
        switch (mode) {
            case LOG:
                return v > 0 ? Math.log10(v) : Double.NaN;
            case LOGICLE:
                return logicle().scale(v);
            case ASINH:
                return asinh(v / cofactor);
            default:
                return v;
        }
    }

    double inv(double v) {
        switch (mode) {
            case LOG:
                return Math.pow(10, v);
            case LOGICLE:
                return logicle().inv(v);
            case ASINH:
                return cofactor * Math.sinh(v);
            default:
                return v;
        }
    }

    // ---- cached per-event transformed values ----
    private double[] transformed;
    private String transformedKey;

    private String key() {
        return mode + "|" + t + "|" + m + "|" + w + "|" + a + "|" + cofactor;
    }

    /** Transformed value of every event (NaN where undefined). Recomputed only when settings change. */
    double[] transformed() {
        String k = key();
        if (transformed == null || !k.equals(transformedKey)) {
            double[] out = new double[column.length];
            for (int i = 0; i < out.length; i++) out[i] = tr(column[i]);
            transformed = out;
            transformedKey = k;
        }
        return transformed;
    }

    void full() {
        hi = t;
        lo = mode == Mode.LOG ? Math.max(1, t / Math.pow(10, m))
                : mode == Mode.LOGICLE ? logicle().inv(0)
                : mode == Mode.ASINH ? -t / 100 : 0;
    }

    /** Fits the given events (all events if null) with 8% padding. */
    void fit(int[] events) {
        double[] tv = transformed();
        double l = Double.POSITIVE_INFINITY, h = Double.NEGATIVE_INFINITY;
        int n = events == null ? tv.length : events.length;
        for (int i = 0; i < n; i++) {
            double z = tv[events == null ? i : events[i]];
            if (Double.isFinite(z)) {
                l = Math.min(l, z);
                h = Math.max(h, z);
            }
        }
        if (!Double.isFinite(l)) {
            full();
            return;
        }
        double pad = Math.max((h - l) * 0.08, Math.max(1e-6, Math.abs(h) * 0.01));
        lo = inv(l - pad);
        hi = inv(h + pad);
    }

    private boolean accept(double nl, double nh) {
        if (Double.isFinite(nl) && Double.isFinite(nh) && nl < nh && (mode != Mode.LOG || nl > 0)) {
            lo = nl;
            hi = nh;
            return true;
        }
        return false;
    }

    void zoom(double center, double factor) {
        double l = tr(lo), h = tr(hi), mid = l + (h - l) * center;
        accept(inv(mid + (l - mid) * factor), inv(mid + (h - mid) * factor));
    }

    void span(double f0, double f1) {
        double l = tr(lo), h = tr(hi);
        accept(inv(l + (h - l) * f0), inv(l + (h - l) * f1));
    }

    /** Shifts the view by a fraction of its width (for drag-to-pan). */
    void pan(double fraction) {
        double l = tr(lo), h = tr(hi), dlt = (h - l) * fraction;
        accept(inv(l + dlt), inv(h + dlt));
    }

    void validate() {
        if (!Double.isFinite(t) || t <= 0 || !Double.isFinite(m) || m <= 0 || m > 12 || !Double.isFinite(w) || w < 0
                || 2 * w > m || !Double.isFinite(a) || a < 0 || a > m - 2 * w || !Double.isFinite(cofactor) || cofactor <= 0
                || !Double.isFinite(lo) || !Double.isFinite(hi) || lo >= hi || (mode == Mode.LOG && lo <= 0)
                || !Double.isFinite(tr(lo)) || !Double.isFinite(tr(hi)))
            throw new IllegalArgumentException("Invalid settings: T > 0, 0 < M ≤ 12, 0 ≤ W ≤ M/2, 0 ≤ A ≤ M−2W, min < max, log min > 0.");
    }

    double frac(double v) {
        return fracOfTransformed(tr(v));
    }

    double fracOfTransformed(double z) {
        double l = tr(lo), h = tr(hi);
        return (z - l) / (h - l);
    }

    List<Double> ticks() {
        ArrayList<Double> out = new ArrayList<Double>();
        if (mode == Mode.LINEAR) {
            double step = Math.pow(10, Math.floor(Math.log10((hi - lo) / 5)));
            double f = (hi - lo) / 5 / step;
            step *= f > 5 ? 10 : f > 2 ? 5 : f > 1 ? 2 : 1;
            for (double v = Math.ceil(lo / step) * step; v <= hi + step * 1e-9 && out.size() < 20; v += step)
                out.add(Math.abs(v) < step * 1e-9 ? 0.0 : v);
        } else {
            if (lo <= 0 && hi >= 0) out.add(0.0);
            for (int k = -6; k <= 14; k++) {
                double v = Math.pow(10, k);
                if (v >= lo && v <= hi) out.add(v);
                if (mode != Mode.LOG && -v >= lo && -v <= hi) out.add(-v);
            }
            Collections.sort(out);
            ArrayList<Double> keep = new ArrayList<Double>();
            if (out.contains(0.0)) keep.add(0.0);
            for (double v : out) {
                if (v == 0) continue;
                boolean ok = true;
                for (double q : keep) if (Math.abs(frac(v) - frac(q)) < 0.085) ok = false;
                if (ok) keep.add(v);
            }
            out = keep;
            Collections.sort(out);
        }
        if (out.size() < 2) {
            out.clear();
            for (int i = 0; i <= 4; i++) out.add(inv(tr(lo) + (tr(hi) - tr(lo)) * i / 4));
        }
        return out;
    }

    /** Minor tick positions for log-like axes (2..9 × 10^k), raw values. */
    List<Double> minorTicks() {
        ArrayList<Double> out = new ArrayList<Double>();
        if (mode == Mode.LINEAR) return out;
        for (int k = -3; k <= 12; k++)
            for (int j = 2; j <= 9; j++) {
                double v = j * Math.pow(10, k);
                if (v >= lo && v <= hi) out.add(v);
                if (mode != Mode.LOG && -v >= lo && -v <= hi) out.add(-v);
            }
        return out;
    }
}
