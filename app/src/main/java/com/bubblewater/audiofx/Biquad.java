package com.bubblewater.audiofx;

/**
 * 二阶 IIR（RBJ Audio EQ Cookbook 系数），转置直接 II 型。
 * 只做 peaking 与 high-pass 两种，够 5 段 EQ 和谐波修复用。
 */
final class Biquad {

    private double b0, b1, b2, a1, a2;
    private final float[] z1;
    private final float[] z2;

    Biquad(int channels) {
        z1 = new float[channels];
        z2 = new float[channels];
    }

    /** 峰值/凹陷滤波器，gainDb 正为提升、负为衰减。 */
    void setPeaking(double fs, double f0, double gainDb, double q) {
        double A = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * f0 / fs;
        double alpha = Math.sin(w0) / (2.0 * q);
        double cosw0 = Math.cos(w0);
        double a0 = 1.0 + alpha / A;
        b0 = (1.0 + alpha * A) / a0;
        b1 = (-2.0 * cosw0) / a0;
        b2 = (1.0 - alpha * A) / a0;
        a1 = (-2.0 * cosw0) / a0;
        a2 = (1.0 - alpha / A) / a0;
    }

    /** 二阶高通，用于谐波修复的两级分频。 */
    void setHighPass(double fs, double f0, double q) {
        double w0 = 2.0 * Math.PI * f0 / fs;
        double alpha = Math.sin(w0) / (2.0 * q);
        double cosw0 = Math.cos(w0);
        double a0 = 1.0 + alpha;
        b0 = ((1.0 + cosw0) * 0.5) / a0;
        b1 = (-(1.0 + cosw0)) / a0;
        b2 = b0;
        a1 = (-2.0 * cosw0) / a0;
        a2 = (1.0 - alpha) / a0;
    }

    float process(int ch, float x) {
        float y = (float) (b0 * x + z1[ch]);
        z1[ch] = (float) (b1 * x - a1 * y + z2[ch]);
        z2[ch] = (float) (b2 * x - a2 * y);
        return y;
    }

    void reset() {
        java.util.Arrays.fill(z1, 0f);
        java.util.Arrays.fill(z2, 0f);
    }
}
