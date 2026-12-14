package yumi.music;

/** 只在远端整曲明显提前结束时补取一次；正常短曲和本地文件遵循用户的循环设置。 */
enum TrackEnd {
    RETRY, FAILED, REPEAT, NEXT;

    static boolean tooShort(long expectedMs, long actualMs) {
        return expectedMs > 60_000 && actualMs >= 0 && actualMs < 45_000;
    }

    static TrackEnd decide(long expectedMs, long positionMs, boolean local,
                           boolean retried, boolean repeatOne) {
        if (!local && tooShort(expectedMs, positionMs)) return retried ? FAILED : RETRY;
        return repeatOne ? REPEAT : NEXT;
    }
}
