package yumi.music;

/** 只在远端整曲明显提前结束时补取一次；正常短曲和本地文件遵循用户的循环设置。 */
enum TrackEnd {
    RETRY, FAILED, REPEAT, NEXT;

    static boolean tooShort(long expectedMs, long actualMs) {
        if (expectedMs <= 0 || actualMs < 0) return false;
        // 容忍音源取整、编码延迟和版本差异；短曲按比例判断，不再按固定试听秒数切分。
        long toleranceMs = Math.max(1_000L, Math.min(10_000L, expectedMs / 10));
        return expectedMs - actualMs > toleranceMs;
    }

    static TrackEnd decide(long expectedMs, long positionMs, boolean local,
                           boolean retried, boolean repeatOne) {
        if (!local && tooShort(expectedMs, positionMs)) return retried ? FAILED : RETRY;
        return repeatOne ? REPEAT : NEXT;
    }
}
