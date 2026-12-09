package com.bubblewater.audiofx;

/**
 * 一条预设对应的串联处理链：
 * 前置增益 → 5 段 EQ → 谐波修复 → 立体声宽度 → 动态响度 → 前瞻限幅。
 */
final class DspChain {

    private final int channels;
    private final float preGain;
    private final Biquad[] eq;
    private final Exciter exciter;
    private final UpwardCompressor compressor;
    private final LookaheadLimiter limiter;
    private final float width;

    DspChain(int fs, int channels, Preset p) {
        this.channels = channels;
        this.preGain = (float) Math.pow(10.0, p.preGainDb / 20.0);
        this.eq = new Biquad[5];
        for (int k = 0; k < 5; k++) {
            Biquad b = new Biquad(channels);
            // 采样率低于 31 kHz 时 14 kHz 段会越过奈奎斯特，直接置零避免滤波器发散
            double f = Math.min(p.bandFreqs[k], fs * 0.45);
            double g = p.bandFreqs[k] >= fs * 0.45 ? 0.0 : p.bandGainsDb[k];
            b.setPeaking(fs, f, g, p.bandQ[k]);
            eq[k] = b;
        }
        this.exciter = p.exciterAmount > 0f
                ? new Exciter(fs, channels, p.exciterAmount, p.exciterDrive, p.exciterHpHz)
                : null;
        this.compressor = new UpwardCompressor(fs, channels, p.compThresholdDb,
                p.compMaxBoostDb, p.compStrength, p.compAttackMs, p.compReleaseMs);
        this.limiter = new LookaheadLimiter(fs, channels, p.ceilingDb, 60f);
        this.width = p.stereoWidth;
    }

    void process(float[] buf, int frames) {
        for (int f = 0; f < frames; f++) {
            int i = f * channels;
            for (int c = 0; c < channels; c++) {
                float x = buf[i + c] * preGain;
                x = eq[0].process(c, x);
                x = eq[1].process(c, x);
                x = eq[2].process(c, x);
                x = eq[3].process(c, x);
                x = eq[4].process(c, x);
                buf[i + c] = x;
            }
        }

        if (exciter != null) exciter.process(buf, frames);

        if (channels == 2 && Math.abs(width - 1f) > 0.001f) {
            for (int f = 0; f < frames; f++) {
                int i = f * 2;
                float l = buf[i];
                float r = buf[i + 1];
                float m = (l + r) * 0.5f;
                float s = (l - r) * 0.5f * width;
                buf[i] = m + s;
                buf[i + 1] = m - s;
            }
        }

        compressor.process(buf, frames);
        limiter.process(buf, frames);
    }

    void reset() {
        for (Biquad b : eq) b.reset();
        if (exciter != null) exciter.reset();
        compressor.reset();
        limiter.reset();
    }

    int latencyFrames() {
        return limiter.latencyFrames();
    }

    /** 高频激励：两级高通夹一个 tanh 非线性，只补 2.5 kHz 以上的谐波。 */
    private static final class Exciter {
        private final Biquad hpIn;
        private final Biquad hpOut;
        private final int channels;
        private final float amount;
        private final float drive;

        Exciter(int fs, int channels, float amount, float drive, float hpHz) {
            this.channels = channels;
            this.amount = amount;
            this.drive = drive;
            this.hpIn = new Biquad(channels);
            this.hpIn.setHighPass(fs, hpHz, 0.707);
            this.hpOut = new Biquad(channels);
            this.hpOut.setHighPass(fs, hpHz, 0.707);
        }

        void process(float[] buf, int frames) {
            for (int f = 0; f < frames; f++) {
                int i = f * channels;
                for (int c = 0; c < channels; c++) {
                    float x = buf[i + c];
                    float s = hpIn.process(c, x);
                    float d = (float) Math.tanh(drive * s) - s;
                    float h = hpOut.process(c, d);
                    buf[i + c] = x + amount * h;
                }
            }
        }

        void reset() {
            hpIn.reset();
            hpOut.reset();
        }
    }
}
