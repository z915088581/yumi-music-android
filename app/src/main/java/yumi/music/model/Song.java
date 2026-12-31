package yumi.music.model;

/** 歌曲数据模型 */
public class Song {
    public long id;
    /** 音源：netease / kugou / kuwo / qq / soda */
    public String source = "netease";
    /** 平台原始 ID（酷狗 hash、QQ songmid、酷我 rid、汽水 track_id）；为空时用 id */
    public String sid = "";
    public String name = "";
    public String artist = "";
    public String album = "";
    public String picUrl = "";
    public long durationMs = 0;
    /** 搜索/歌单接口标记的 VIP 或付费曲目：优先走洛雪音源取链，非 VIP 仍优先官方 */
    public boolean vip = false;
    public boolean failed = false;
    public boolean loading = false;
    /** 本地文件路径（非空时直接播放本地文件，不走网络音源） */
    public String localPath = "";
    /** v389：导入歌曲标记。播放时按 source 走对应官方接口 */
    public boolean forceUnlock = false;
    /** 收藏时间戳（用于删除标记与重新收藏的先后判断） */
    public long addedAt = 0;
    /** 最近播放时间戳（用于双端合并排序） */
    public long playedAt = 0;

    public String sourceName() {
        if ("kugou".equals(source)) return "酷狗";
        if ("kuwo".equals(source)) return "酷我";
        if ("qq".equals(source)) return "QQ";
        if ("soda".equals(source)) return "汽水";
        if ("custom".equals(source)) return "自填";
        return "网易云";
    }

    /** 播放/收藏用的稳定键：音源 + 平台 ID */
    public String playId() {
        return sid != null && sid.length() > 0 ? sid : String.valueOf(id);
    }

    public String durationText() {
        if (durationMs <= 0) return "0:00";
        int totalSec = (int) (durationMs / 1000);
        int m = totalSec / 60;
        int s = totalSec % 60;
        return m + ":" + (s < 10 ? "0" + s : String.valueOf(s));
    }
}
