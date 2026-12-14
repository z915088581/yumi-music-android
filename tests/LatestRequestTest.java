package yumi.music;

import java.util.ArrayList;
import java.util.List;

/**
 * 从仓库根目录运行，无需手机、网络或 Android SDK：
 * javac -d build/test app/src/main/java/yumi/music/LatestRequest.java tests/LatestRequestTest.java
 * java -cp build/test yumi.music.LatestRequestTest
 */
public final class LatestRequestTest {
    public static void main(String[] args) {
        // 连点 A[0] → B[0] → A[0]：无论网络按哪种顺序返回，只能采纳第二次 A。
        int[][] orders = {{0,1,2}, {0,2,1}, {1,0,2}, {1,2,0}, {2,0,1}, {2,1,0}};
        for (int[] order : orders) {
            LatestRequest queue = new LatestRequest();
            List<String> delivered = new ArrayList<>();
            Runnable[] results = {
                    queue.begin().guard(() -> delivered.add("A-old")),
                    queue.begin().guard(() -> delivered.add("B")),
                    queue.begin().guard(() -> delivered.add("A-new"))
            };
            for (int i : order) results[i].run();
            if (!delivered.equals(List.of("A-new"))) throw new AssertionError(delivered);
        }

        LatestRequest playback = new LatestRequest();
        LatestRequest detail = new LatestRequest();
        LatestRequest.Ticket old = playback.begin();
        Runnable delayedRetry = old.guard(() -> { throw new AssertionError("stale retry"); });
        Runnable completion = old.guard(() -> { throw new AssertionError("stale completion"); });
        LatestRequest.Ticket current = playback.begin();
        delayedRetry.run();
        completion.run();
        if (old.isCurrent() || !current.isCurrent()) throw new AssertionError("switch");

        // 退出详情或打开本地歌单后，旧歌单不能回填；浏览不应打断仍在进行的播放。
        LatestRequest.Ticket remote = detail.begin();
        detail.cancel();
        if (remote.isCurrent() || !current.isCurrent()) throw new AssertionError("detail");
        playback.cancel();
        current.guard(() -> { throw new AssertionError("cleared queue"); }).run();
        System.out.println("LatestRequest: OK");
    }
}
