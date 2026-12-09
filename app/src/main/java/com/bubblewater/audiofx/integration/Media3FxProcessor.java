package com.bubblewater.audiofx.integration;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;

import com.bubblewater.audiofx.DspEngine;
import com.bubblewater.audiofx.Preset;
import com.bubblewater.audiofx.PresetLibrary;

import java.nio.ByteBuffer;

/**
 * media3 / ExoPlayer 适配器（ExoPlayer 1.2.1 验证编译）。
 *
 * 接入：
 *   AudioProcessor fx = new Media3FxProcessor().setPreset("studio");
 *   DefaultAudioSink sink = new DefaultAudioSink.Builder(context)
 *       .setAudioProcessors(new AudioProcessor[]{fx}).build();
 *   ExoPlayer player = new ExoPlayer.Builder(context)
 *       .setRenderersFactory(new DefaultRenderersFactory(context)
 *           .setEnableAudioTrackPlaybackParams(true))
 *       ...
 *
 * 只接受 16-bit PCM / 单双声道；其它格式抛 UnhandledAudioFormatException，
 * media3 会自动插软解/重采样。
 */
public final class Media3FxProcessor extends BaseAudioProcessor {

    private DspEngine engine;
    private volatile String presetId = "studio";
    private volatile float userGainDb = 0f;

    public Media3FxProcessor setPreset(String id) {
        this.presetId = id;
        DspEngine e = engine;
        if (e != null) e.setPreset(PresetLibrary.getOrDefault(id));
        return this;
    }

    public Media3FxProcessor setUserGainDb(float db) {
        this.userGainDb = db;
        DspEngine e = engine;
        if (e != null) e.setUserGainDb(db);
        return this;
    }

    public Preset getPreset() {
        return PresetLibrary.getOrDefault(presetId);
    }

    @Override
    protected AudioFormat onConfigure(AudioFormat inputAudioFormat)
            throws AudioProcessor.UnhandledAudioFormatException {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw new AudioProcessor.UnhandledAudioFormatException(inputAudioFormat);
        }
        if (inputAudioFormat.channelCount != 1 && inputAudioFormat.channelCount != 2) {
            throw new AudioProcessor.UnhandledAudioFormatException(inputAudioFormat);
        }
        engine = new DspEngine(inputAudioFormat.sampleRate, inputAudioFormat.channelCount);
        engine.setPreset(PresetLibrary.getOrDefault(presetId));
        engine.setUserGainDb(userGainDb);
        return inputAudioFormat;
    }

    @Override
    public boolean isActive() {
        return true;
    }

    @Override
    public void queueInput(ByteBuffer inputBuffer) {
        DspEngine e = engine;
        if (e == null) return;
        int channels = e.getChannelCount();
        int frameBytes = channels * 2;
        int frames = inputBuffer.remaining() / frameBytes;
        if (frames == 0) return;
        int bytes = frames * frameBytes;

        ByteBuffer out = replaceOutputBuffer(bytes);
        short[] pcm = new short[frames * channels];
        inputBuffer.asShortBuffer().get(pcm);
        inputBuffer.position(inputBuffer.position() + bytes);

        e.process(pcm, frames);
        out.asShortBuffer().put(pcm);
    }

    @Override
    protected void onFlush() {
        if (engine != null) engine.reset();
    }

    @Override
    protected void onReset() {
        engine = null;
    }
}
