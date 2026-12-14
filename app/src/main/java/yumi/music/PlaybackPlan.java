package yumi.music;

import java.util.List;
import yumi.music.model.Song;

/** 每次取流使用不可变快照；换音质、重新取流和手动重试都不能复用失败的 URL 或文件。 */
final class PlaybackPlan {
    final int level;
    final boolean bypassCache;
    final boolean retried;

    private PlaybackPlan(int level, boolean bypassCache, boolean retried) {
        this.level = level;
        this.bypassCache = bypassCache;
        this.retried = retried;
    }

    static PlaybackPlan start(int preferred, boolean wasFailed) {
        return new PlaybackPlan(preferred, wasFailed, false);
    }

    /** 同档补取一次，然后逐档降至 low。提前结束是否允许重取另由 TrackEnd 判断。 */
    PlaybackPlan retry() {
        if (retried && level >= 3) return null;
        return new PlaybackPlan(retried ? level + 1 : level, true, true);
    }

    /** 同一首歌可能在队列里出现多次。手动重试也只解除这一首的标记。 */
    static void setFailed(List<Song> songs, Song selected, boolean failed) {
        for (Song song : songs) {
            if (song == null) continue;
            if (song == selected || sameTrack(selected, song)) song.failed = failed;
        }
    }

    private static boolean sameTrack(Song a, Song b) {
        if (a.localPath != null && !a.localPath.isEmpty()) return a.localPath.equals(b.localPath);
        return (b.localPath == null || b.localPath.isEmpty())
                && a.source != null && a.source.equals(b.source)
                && (a.id != 0 || (a.sid != null && !a.sid.isEmpty())) && a.playId().equals(b.playId());
    }

    /** 仅自动换歌跳过失败项；只剩当前一首可播时，列表/随机循环仍可继续。 */
    static int next(List<Song> songs, int current, boolean shuffle) {
        int selected = -1;
        int eligible = 0;
        for (int offset = 1; offset < songs.size(); offset++) {
            int index = (current + offset) % songs.size();
            Song song = songs.get(index);
            if (song == null || song.failed) continue;
            if (!shuffle) return index;
            // 蓄水池抽样：无需分配候选列表，也不会在只剩一首时反复随机。
            eligible++;
            if (Math.random() * eligible < 1) selected = index;
        }
        if (selected >= 0) return selected;
        return songs.get(current).failed ? -1 : current;
    }
}
