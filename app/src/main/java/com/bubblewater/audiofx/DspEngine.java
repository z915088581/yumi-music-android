package com.bubblewater.audiofx;

import java.util.Arrays;

/**
 * 可移植音效引擎（纯 Java，无 Android 依赖）。
 *
 * 用法：
 *   DspEngine fx = new DspEngine(44100, 2);
 *   fx.setPreset(PresetLibrary.get("studio"));
 *   fx.process(pcm16, frames);       // 原地处理 16-bit PCM
 * 或：
 *   fx.process(floatBuf, frames);    // 原地处理 float PCM（-1..1）
 *
 * 切换预设时内部做 50 ms 交叉淡入，不产生爆音；处理有 5 ms 延迟（前瞻限幅）。
 */
public final class DspEngine {

    private final int sampleRate;
    private final int channels;

    private DspChain chain;
    private DspChain fadingOut;
    private int fadePos;
    private int fadeLen;

    private float userGainDb;
    private float userGain = 1f;
    private float targetUserGain = 1f;
    private float userGainStep;

    private float[] scratch = new float[0];
    private float[] floatBuf = new float[0];

    public DspEngine(int sampleRate, int channels) {
        if (sampleRate < 8000 || sampleRate > 384000) {
            throw new IllegalArgumentException("bad sampleRate: " + sampleRate);
        }
        if (channels != 1 && channels != 2) {
            throw new IllegalArgumentException("only mono/stereo supported");
        }
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.chain = new DspChain(sampleRate, channels, PresetLibrary.get("flat"));
        this.fadeLen = Math.max(1, (int) (0.050 * sampleRate));
    }

    public int getSampleRate() {
        return sampleRate;
    }

    public int getChannelCount() {
        return channels;
    }

    /** 前瞻限幅带来的固定延迟（帧）。 */
    public int getLatencyFrames() {
        return chain.latencyFrames();
    }

    /** 当前生效的预设；交叉淡入期间返回新预设。 */
    public Preset getPreset() {
        return currentPreset;
    }

    private Preset currentPreset = PresetLibrary.get("flat");

    public synchronized void setPreset(Preset p) {
        if (p == null) throw new IllegalArgumentException("preset == null");
        if (currentPreset != null && p.id.equals(currentPreset.id)
                && Arrays.equals(p.bandGainsDb, currentPreset.bandGainsDb)
                && p.preGainDb == currentPreset.preGainDb) {
            return;
        }
        DspChain next = new DspChain(sampleRate, channels, p);
        if (chain != null) {
            fadingOut = chain;
            fadePos = 0;
        }
        chain = next;
        currentPreset = p;
    }

    /** 用户「响度」增益，dB；0 = 不处理（与气泡水文案一致）。 */
    public synchronized void setUserGainDb(float db) {
        if (db < -24f) db = -24f;
        if (db > 18f) db = 18f;
        userGainDb = db;
        targetUserGain = (float) Math.pow(10.0, db / 20.0);
        userGainStep = (targetUserGain - userGain) / Math.max(1, (int) (0.020 * sampleRate));
    }

    public float getUserGainDb() {
        return userGainDb;
    }

    public synchronized void process(float[] buf, int frames) {
        int need = frames * channels;
        if (need > scratch.length) scratch = new float[need];

        // 用户响度做 20 ms 平滑，避免拖动滑杆时跳变
        if (userGain != targetUserGain) {
            if (userGainStep == 0f) userGain = targetUserGain;
            for (int f = 0; f < frames; f++) {
                userGain += userGainStep;
                if ((userGainStep > 0 && userGain > targetUserGain)
                        || (userGainStep < 0 && userGain < targetUserGain)) {
                    userGain = targetUserGain;
                    userGainStep = 0f;
                }
                int i = f * channels;
                for (int c = 0; c < channels; c++) buf[i + c] *= userGain;
            }
            if (userGain == targetUserGain) userGainStep = 0f;
        } else if (userGain != 1f) {
            for (int f = 0; f < frames; f++) {
                int i = f * channels;
                for (int c = 0; c < channels; c++) buf[i + c] *= userGain;
            }
        }

        if (fadingOut != null) {
            System.arraycopy(buf, 0, scratch, 0, need);
            fadingOut.process(scratch, frames);
            chain.process(buf, frames);
            for (int f = 0; f < frames; f++) {
                float t = (float) fadePos++ / fadeLen;
                if (t >= 1f) t = 1f;
                int i = f * channels;
                for (int c = 0; c < channels; c++) {
                    buf[i + c] = scratch[i + c] * (1f - t) + buf[i + c] * t;
                }
            }
            if (fadePos >= fadeLen) fadingOut = null;
        } else {
            chain.process(buf, frames);
        }

        for (int i = 0; i < need; i++) {
            if (buf[i] > 1f) buf[i] = 1f;
            else if (buf[i] < -1f) buf[i] = -1f;
        }
    }

    public synchronized void process(short[] pcm, int frames) {
        int need = frames * channels;
        if (floatBuf.length < need) floatBuf = new float[need];
        for (int i = 0; i < need; i++) floatBuf[i] = pcm[i] / 32768f;
        process(floatBuf, frames);
        for (int i = 0; i < need; i++) {
            int v = Math.round(floatBuf[i] * 32767f);
            if (v > 32767) v = 32767;
            else if (v < -32768) v = -32768;
            pcm[i] = (short) v;
        }
    }

    public synchronized void reset() {
        chain.reset();
        fadingOut = null;
        fadePos = 0;
        userGain = targetUserGain;
        userGainStep = 0f;
    }
}
