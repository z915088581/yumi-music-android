package com.bubblewater.audiofx;

/**
 * 5 ms 前瞻限幅：延迟线 + 单调队列取窗口峰值，增益 1 ms 平滑下压、60 ms 缓慢释放。
 * 下压必须在 5 ms 前瞻窗口内平滑过渡，不能在看到峰值的瞬间把增益阶跃；
 * 阶跃会把延迟线里原本连续的波形切出硬棱，听起来就是每个鼓点都“破音”。
 * 尾部再加一级只在 -1 dBFS 附近才介入的软削波兜底，正常电平完全透明。
 */
final class LookaheadLimiter {

    private final int channels;
    private final int window;
    private final float ceiling;
    private final float knee;

    private final float[] delay;    // channels * window
    private int writePos;

    // 延迟线输出的是 window 帧前的样本，峰值窗口必须覆盖「延迟样本 + 当前前瞻」共 window+1 帧。
    private final int ringSize;
    private final float[] peakRing;
    private final long[] deque;
    private long head, tail;
    private long frameIndex;

    private float gain = 1f;
    private final float attack;
    private final float release;
    private final float[] tmpIn;

    LookaheadLimiter(int fs, int channels, float ceilingDb, float releaseMs) {
        this.channels = channels;
        this.window = Math.max(1, (int) Math.round(5.0 * fs / 1000.0));
        this.delay = new float[channels * window];
        this.ringSize = window + 1;
        this.peakRing = new float[ringSize];
        this.deque = new long[ringSize];
        this.tmpIn = new float[channels];
        this.ceiling = (float) Math.pow(10.0, ceilingDb / 20.0);
        this.knee = ceiling * 0.98f;
        // 1 ms 时间常数：5 ms 前瞻窗口足以衰减到目标增益的 0.7%，同时避免增益阶跃爆音
        this.attack = (float) Math.exp(-1.0 / (1.0 * 0.001 * fs));
        this.release = (float) Math.exp(-1.0 / (releaseMs * 0.001 * fs));
    }

    void process(float[] buf, int frames) {
        for (int f = 0; f < frames; f++) {
            int i = f * channels;
            long idx = frameIndex++;

            float peak = 0f;
            for (int c = 0; c < channels; c++) {
                tmpIn[c] = buf[i + c];
                float a = Math.abs(tmpIn[c]);
                if (a > peak) peak = a;
            }

            int ring = (int) (idx % ringSize);
            peakRing[ring] = peak;

            while (tail > head && deque[(int) (head % ringSize)] < idx - window) head++;
            while (tail > head && peakRing[(int) (deque[(int) ((tail - 1) % ringSize)] % ringSize)] <= peak) tail--;
            deque[(int) (tail % ringSize)] = idx;
            tail++;

            float maxPeak = peakRing[(int) (deque[(int) (head % ringSize)] % ringSize)];
            float target = maxPeak > ceiling ? ceiling / maxPeak : 1f;
            if (target < gain) {
                gain = target + (gain - target) * attack;   // 前瞻窗口内平滑压
            } else {
                gain = target + (gain - target) * release;  // 缓慢放
            }

            int d = writePos * channels;
            for (int c = 0; c < channels; c++) {
                float x = delay[d + c] * gain;
                float ax = Math.abs(x);
                if (ax > knee) {
                    // tanh 渐近到 ceiling，任意输入都不会越过天花板；不能再除以 tanh(1)，
                    // 否则超过 ceiling 的部分会被放大到 ceiling 以上。
                    float over = (ax - knee) / (ceiling - knee);
                    x = (x < 0f ? -1f : 1f) * (knee + (ceiling - knee) * (float) Math.tanh(over));
                }
                buf[i + c] = x;
            }
            for (int c = 0; c < channels; c++) delay[d + c] = tmpIn[c];
            writePos = (writePos + 1) % window;
        }
    }

    void reset() {
        java.util.Arrays.fill(delay, 0f);
        java.util.Arrays.fill(peakRing, 0f);
        head = 0;
        tail = 0;
        frameIndex = 0;
        writePos = 0;
        gain = 1f;
    }

    int latencyFrames() {
        return window;
    }
}
