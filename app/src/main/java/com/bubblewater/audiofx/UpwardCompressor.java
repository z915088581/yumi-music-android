package com.bubblewater.audiofx;

/**
 * 动态响度：只抬安静段落，不压峰值（向上压缩），随后由限幅器收口。
 * 对应气泡水文案「动态响度压缩 + 软限幅，安全提升整体响度」。
 */
final class UpwardCompressor {

    private final int channels;
    private final float thresholdDb;
    private final float maxBoostDb;
    private final float strength;
    private final float envCoef;
    private final float gainAttack;
    private final float gainRelease;

    private float envPow;
    private float gainDb;

    UpwardCompressor(int fs, int channels, float thresholdDb, float maxBoostDb,
                     float strength, float attackMs, float releaseMs) {
        this.channels = channels;
        this.thresholdDb = thresholdDb;
        this.maxBoostDb = Math.max(0f, maxBoostDb);
        this.strength = strength;
        this.envCoef = coef(30f, fs);
        this.gainAttack = coef(attackMs, fs);
        this.gainRelease = coef(releaseMs, fs);
    }

    private static float coef(float ms, int fs) {
        if (ms <= 0f) return 1f;
        return (float) (1.0 - Math.exp(-1.0 / (ms * 0.001 * fs)));
    }

    void process(float[] buf, int frames) {
        if (maxBoostDb <= 0f) return;
        for (int f = 0; f < frames; f++) {
            int i = f * channels;
            float pow = 0f;
            for (int c = 0; c < channels; c++) {
                float x = buf[i + c];
                pow += x * x;
            }
            pow /= channels;
            envPow += (pow - envPow) * envCoef;

            float levelDb = 10f * (float) Math.log10(envPow + 1e-12f);
            float targetDb = 0f;
            if (envPow > 1e-8f) {                   // -80 dBFS 以下不抬，避免抬底噪
                targetDb = (thresholdDb - levelDb) * strength;
                if (targetDb < 0f) targetDb = 0f;
                if (targetDb > maxBoostDb) targetDb = maxBoostDb;
            }
            gainDb += (targetDb - gainDb) * (targetDb > gainDb ? gainAttack : gainRelease);

            float g = (float) Math.pow(10.0, gainDb / 20.0);
            for (int c = 0; c < channels; c++) buf[i + c] *= g;
        }
    }

    void reset() {
        envPow = 0f;
        gainDb = 0f;
    }
}
