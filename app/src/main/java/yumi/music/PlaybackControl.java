package yumi.music;

import java.util.function.BooleanSupplier;

/** 仅主线程读写。用户的播放意图不等于此刻解码器是否正在出声。 */
final class PlaybackControl {
    private enum State { PLAY, PAUSE, STOP }

    private State state = State.STOP;
    // 准备、重试或已停止时，播放器可能已 reset；保留尚未交给播放器的进度。
    private int pendingPosition = -1;

    boolean wantsPlay() { return state == State.PLAY; }
    boolean isStopped() { return state == State.STOP; }

    void select(boolean play, int position) {
        state = play ? State.PLAY : State.PAUSE;
        pendingPosition = position;
    }

    void play() { state = State.PLAY; }

    void pause() {
        if (!isStopped()) state = State.PAUSE;
    }

    void stop(int position) {
        state = State.STOP;
        pendingPosition = position;
    }

    void seek(int position) { pendingPosition = Math.max(0, position); }
    int pendingPosition() { return pendingPosition; }

    int takePosition() {
        int position = pendingPosition;
        pendingPosition = -1;
        return position;
    }

    /** 失焦/暂停/停止后，迟到的就绪回调不能再申请焦点。拒绝焦点后等下一次明确播放。 */
    boolean allowStart(BooleanSupplier requestFocus) {
        if (!wantsPlay()) return false;
        if (!requestFocus.getAsBoolean()) pause();
        return wantsPlay();
    }
}
