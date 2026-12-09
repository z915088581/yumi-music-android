package com.bubblewater.audiofx;

/**
 * 一条完整音效曲线的参数。不可变，运行时切换用整对象替换。
 *
 * 结构对应气泡水 Pro 的「品牌调音」：5 段增益 + 前置总增益（响度）
 * + 动态响度压缩 + 软限幅 + 谐波修复 + 立体声宽度。
 */
public final class Preset {

    public final String id;
    public final String name;

    /** 品牌曲线自带的前置增益，dB；与用户「响度」相加后生效。 */
    public final float preGainDb;

    /** 5 段中心频率 Hz。 */
    public final float[] bandFreqs;
    /** 5 段增益 dB。 */
    public final float[] bandGainsDb;
    /** 5 段 Q。 */
    public final float[] bandQ;

    /** 动态响度压缩：低于该电平的段落按 strength 上抬，最多 maxBoostDb。 */
    public final float compThresholdDb;
    public final float compMaxBoostDb;
    public final float compStrength;
    public final float compAttackMs;
    public final float compReleaseMs;

    /** 谐波修复：0 关闭；典型 0.03~0.15。 */
    public final float exciterAmount;
    public final float exciterDrive;
    public final float exciterHpHz;

    /** 1.0 原样；>1 展宽声场；<1 收窄。 */
    public final float stereoWidth;

    /** 输出软限幅天花板，dBFS，典型 -0.3。 */
    public final float ceilingDb;

    public Preset(String id, String name, float preGainDb,
                  float[] bandFreqs, float[] bandGainsDb, float[] bandQ,
                  float compThresholdDb, float compMaxBoostDb, float compStrength,
                  float compAttackMs, float compReleaseMs,
                  float exciterAmount, float exciterDrive, float exciterHpHz,
                  float stereoWidth, float ceilingDb) {
        if (bandFreqs.length != 5 || bandGainsDb.length != 5 || bandQ.length != 5) {
            throw new IllegalArgumentException("bands must have 5 bands");
        }
        this.id = id;
        this.name = name;
        this.preGainDb = preGainDb;
        this.bandFreqs = bandFreqs.clone();
        this.bandGainsDb = bandGainsDb.clone();
        this.bandQ = bandQ.clone();
        this.compThresholdDb = compThresholdDb;
        this.compMaxBoostDb = compMaxBoostDb;
        this.compStrength = compStrength;
        this.compAttackMs = compAttackMs;
        this.compReleaseMs = compReleaseMs;
        this.exciterAmount = exciterAmount;
        this.exciterDrive = exciterDrive;
        this.exciterHpHz = exciterHpHz;
        this.stereoWidth = stereoWidth;
        this.ceilingDb = ceilingDb;
    }

    public Preset withGains(float[] gains) {
        return new Preset(id, name, preGainDb, bandFreqs, gains, bandQ,
                compThresholdDb, compMaxBoostDb, compStrength, compAttackMs, compReleaseMs,
                exciterAmount, exciterDrive, exciterHpHz, stereoWidth, ceilingDb);
    }
}
