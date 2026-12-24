package org.haruyq.mediasystems.pedalboard.dsp;

import org.haruyq.mediasystems.platform.MsMath;

/** RBJ Audio EQ Cookbook biquad filter in transposed direct form II, reusable across all pedal DSPs. */
public final class BiquadFilter {
    private double b0 = 1, b1, b2, a1, a2, z1, z2;

    public static BiquadFilter highPass(double frequency, int rate) {
        var f = new BiquadFilter();
        f.setHighPass(frequency, rate);
        return f;
    }

    public static BiquadFilter lowPass(double frequency, int rate) {
        var f = new BiquadFilter();
        f.setLowPass(frequency, rate);
        return f;
    }

    public void setHighPass(double frequency, int rate) {
        double angle = 2 * Math.PI * frequency / rate;
        double cos = Math.cos(angle);
        double alpha = Math.sin(angle) / Math.sqrt(2);
        double edge = .5 * (1 + cos);
        set(edge, -2 * edge, edge, 1 + alpha, -2 * cos, 1 - alpha);
    }

    public void setLowPass(double frequency, int rate) {
        double angle = 2 * Math.PI * frequency / rate;
        double cos = Math.cos(angle);
        double alpha = Math.sin(angle) / Math.sqrt(2);
        double edge = .5 * (1 - cos);
        set(edge, 2 * edge, edge, 1 + alpha, -2 * cos, 1 - alpha);
    }

    public void setBandPassPeak(double frequency, double q, int rate) {
        double angle = 2 * Math.PI * MsMath.clamp(frequency, 20, rate * .45) / rate;
        double alpha = Math.sin(angle) / (2 * Math.max(.1, q));
        set(alpha, 0, -alpha, 1 + alpha, -2 * Math.cos(angle), 1 - alpha);
    }

    public void setPeak(double frequency, double q, double db, int rate) {
        double a = Math.pow(10, db / 40);
        double angle = 2 * Math.PI * MsMath.clamp(frequency, 20, rate * .45) / rate;
        double mid = -2 * Math.cos(angle);
        double alpha = Math.sin(angle) / (2 * Math.max(.1, q));
        set(1 + alpha * a, mid, 1 - alpha * a, 1 + alpha / a, mid, 1 - alpha / a);
    }

    public void setShelf(double frequency, double db, boolean high, int rate) {
        double a = Math.pow(10, db / 40);
        double angle = 2 * Math.PI * MsMath.clamp(frequency, 20, rate * .45) / rate;
        double sign = high ? 1 : -1;
        double cos = sign * Math.cos(angle);
        double slope = Math.sqrt(2 * a) * Math.sin(angle);
        double sum = a + 1;
        double diff = a - 1;
        set(a * (sum + diff * cos + slope), -2 * sign * a * (diff + sum * cos),
                a * (sum + diff * cos - slope), sum - diff * cos + slope,
                2 * sign * (diff - sum * cos), sum - diff * cos - slope);
    }

    private void set(double b0, double b1, double b2, double a0, double a1, double a2) {
        this.b0 = b0 / a0;
        this.b1 = b1 / a0;
        this.b2 = b2 / a0;
        this.a1 = a1 / a0;
        this.a2 = a2 / a0;
    }

    public double next(double input) {
        double output = input * b0 + z1;
        z1 = input * b1 - a1 * output + z2;
        z2 = input * b2 - a2 * output;
        return output;
    }

    public void reset() {
        z1 = 0;
        z2 = 0;
    }
}
