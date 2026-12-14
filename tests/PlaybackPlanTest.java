package yumi.music;

import java.util.List;
import yumi.music.model.Song;

/**
 * javac -d build/test app/src/main/java/yumi/music/{model/Song,PlaybackPlan}.java tests/PlaybackPlanTest.java
 * java -cp build/test yumi.music.PlaybackPlanTest
 */
public final class PlaybackPlanTest {
    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }

    private static Song song(long id) {
        Song song = new Song();
        song.id = id;
        return song;
    }

    public static void main(String[] args) {
        for (int initial = 0; initial <= 3; initial++) {
            PlaybackPlan plan = PlaybackPlan.start(initial, false);
            check(plan.level == initial && !plan.retried && !plan.bypassCache, "first attempt");
            for (int level = initial; level <= 3; level++) {
                plan = plan.retry();
                check(plan.level == level && plan.retried && plan.bypassCache, "retry " + level);
            }
            check(plan.retry() == null, "stop at low");
        }
        PlaybackPlan manual = PlaybackPlan.start(1, true);
        check(manual.level == 1 && manual.bypassCache && !manual.retried, "manual retry");

        Song a = song(1), b = song(2), again = song(1), c = song(1);
        c.source = "qq";
        List<Song> queue = List.of(a, b, again, c);
        PlaybackPlan.setFailed(queue, a, true);
        check(again.failed && !c.failed, "duplicate vs different provider");
        for (boolean shuffle : new boolean[]{false, true}) {
            check(PlaybackPlan.next(queue, 1, shuffle) == 3, "skip failed duplicate");
            check(PlaybackPlan.next(queue, 3, shuffle) == 1, "skip after wrap");
            PlaybackPlan.setFailed(queue, c, true);
            check(PlaybackPlan.next(queue, 1, shuffle) == 1, "last healthy song");
            PlaybackPlan.setFailed(queue, b, true);
            check(PlaybackPlan.next(queue, 1, shuffle) == -1, "all failed");
            PlaybackPlan.setFailed(queue, b, false);
            PlaybackPlan.setFailed(queue, c, false);
            check(a.failed && again.failed, "retry only selected song");
        }
        PlaybackPlan.setFailed(queue, a, false);
        check(PlaybackPlan.next(queue, 3, false) == 0 && !again.failed, "manual retry unblocks");
        System.out.println("PlaybackPlan: OK");
    }
}
