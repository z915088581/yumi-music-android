package yumi.music;

/**
 * 仅需 JDK：
 * javac -d build/test app/src/main/java/yumi/music/{PlaybackControl,LatestRequest}.java tests/PlaybackControlTest.java
 * java -cp build/test yumi.music.PlaybackControlTest
 */
public final class PlaybackControlTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        PlaybackControl state = new PlaybackControl();
        LatestRequest requests = new LatestRequest();
        int[] starts = {0};
        int[] focus = {0};
        Runnable ready = () -> {
            if (state.allowStart(() -> { focus[0]++; return true; })) starts[0]++;
        };
        state.select(true, -1);
        Runnable prepared = requests.begin().guard(ready);
        state.pause();
        state.pause();
        prepared.run();
        check(starts[0] == 0 && focus[0] == 0, "paused preparation reclaimed focus");
        state.play();
        state.play();
        prepared.run();
        check(starts[0] == 1 && state.wantsPlay(), "explicit resume");

        state.seek(51_542);
        state.stop(state.pendingPosition());
        requests.cancel();
        check(state.isStopped() && !state.allowStart(() -> true), "stopped");
        state.play();
        requests.begin();
        prepared.run();
        check(starts[0] == 1 && focus[0] == 1, "old READY crossed STOP + PLAY");
        check(state.takePosition() == 51_542 && state.pendingPosition() == -1, "checkpoint");

        state.select(false, 48_231);
        ready.run();
        check(focus[0] == 1 && state.takePosition() == 48_231, "paused restore");
        state.play();
        check(!state.allowStart(() -> false) && !state.wantsPlay(), "focus denied");
        state.play();
        check(!state.allowStart(() -> { state.pause(); return true; }), "loss during grant");
        state.select(true, -1);
        ready.run();
        check(starts[0] == 2, "new selection inherited pause");
        System.out.println("PlaybackControl: OK");
    }
}
