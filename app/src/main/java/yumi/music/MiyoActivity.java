package yumi.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import yumi.music.model.Song;
import yumi.music.store.PlaybackStateStore;

/**
 * v363 MIYO：YUMI 的音乐交友小广场。
 * 纯原生 View：发现（偏好匹配）/ 广场（发帖分享音乐）/ 私信 / 好友。
 * 数据走自建 YUMI 云服务 /api/yumi/miyo；未配置时仅本地可用。
 */
public class MiyoActivity extends Activity {

    private static final String API = Api.BASE + "/api/yumi/miyo";
    private static final int BG = 0xFF0C1116;
    private static final int CARD = 0xFF151D25;
    private static final int CARD2 = 0xFF101821;
    private static final int TEXT = 0xFFF2F6FA;
    private static final int DIM = 0x99FFFFFF;
    private static final int ACCENT = 0xFF35E0B0;
    private static final int ACCENT2 = 0xFFFF8A5B;
    private static final int[] AV_COLORS = {0xFF35E0B0, 0xFFFF8A5B, 0xFF6EA8FF,
            0xFFE07BFF, 0xFFFFC857, 0xFF5DD39E};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences acct;
    private String uid = "";
    private String nick = "音乐好友";
    private int tabIndex = 0;
    private int squareScrollY = 0;
    private ScrollView squareScrollView;
    private SharedPreferences miyoUi;
    private static final long MIYO_RETURN_WINDOW_MS = 10 * 60 * 1000L;
    private boolean loading = false;
    private boolean destroyed = false;
    private String loadError = "";
    private boolean hasBootstrapData = false;
    private int pendingScrollRestore = -1;
    private long lastReloadAt = 0L;
    private long lastBotScheduleTs = 0L;
    private Runnable botScheduleTick;
    private static final String CACHE_VERSION = "v377";

    private FrameLayout pageHost;
    private TextView[] tabs;
    private LinearLayout contentColumn;

    private List<JSONObject> profiles = new ArrayList<JSONObject>();
    private List<JSONObject> feed = new ArrayList<JSONObject>();
    private List<JSONObject> friends = new ArrayList<JSONObject>();
    private List<JSONObject> requests = new ArrayList<JSONObject>();
    private List<JSONObject> conversations = new ArrayList<JSONObject>();
    private List<String> myPrefs = new ArrayList<String>();
    private JSONObject pendingComposeSong;
    private static final int REQ_IMAGE = 7101;
    private ImageView composerImagePreview;
    private ImageView composerEmojiPreview;
    private Dialog composerDialog;
    private String composerImageData = "";
    private String composerEmojiData = "";

    private static final String[] PREFS = {"流行", "摇滚", "民谣", "电子", "古典",
            "爵士", "说唱", "纯音乐", "R&B", "ACG"};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        acct = getSharedPreferences("yumi_account", MODE_PRIVATE);
        uid = acct.getString("user", "");
        miyoUi = getSharedPreferences("yumi_miyo_ui", MODE_PRIVATE);
        // v377：标签页选择也要保存；从广场播放返回时优先回广场原位。
        int savedTab = miyoUi.getInt("tab_" + uid, 0);
        if (savedTab < 0 || savedTab > 3) savedTab = 0;
        tabIndex = savedTab;
        if (miyoUi.getBoolean("return_square_" + uid, false)) {
            long at = miyoUi.getLong("return_at_" + uid, 0L);
            if (System.currentTimeMillis() - at < MIYO_RETURN_WINDOW_MS) {
                tabIndex = 1;
                squareScrollY = miyoUi.getInt("square_y_" + uid, 0);
                pendingScrollRestore = squareScrollY;
            }
            miyoUi.edit().putBoolean("return_square_" + uid, false).apply();
        }
        String share = getIntent() == null ? "" : getIntent().getStringExtra("compose_song");
        if (share != null && share.length() > 0) {
            try { pendingComposeSong = new JSONObject(share); } catch (Throwable ignored) { }
        }
        String n = acct.getString("nick_" + uid, "");
        nick = n.length() == 0 ? (uid.length() == 0 ? "音乐好友" : uid) : n;
        buildShell();
        reload();
        startBotSchedule();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 已经回到 MIYO 本页，清除一次性的“回广场原位”标记，避免下次冷启动误跳广场。
        if (miyoUi != null) {
            miyoUi.edit().putBoolean("return_square_" + uid, false).apply();
        }
        // v377：从大播放页返回时，页面可能还在，直接补一次精确滚动。
        if (pendingScrollRestore >= 0) {
            final int y = pendingScrollRestore;
            pendingScrollRestore = -1;
            if (squareScrollView != null) {
                squareScrollView.post(new Runnable() {
                    public void run() { squareScrollView.scrollTo(0, y); }
                });
            } else {
                squareScrollY = y;
            }
        }
    }

    @Override
    protected void onPause() {
        captureSquareScroll();
        if (miyoUi != null) {
            miyoUi.edit().putInt("square_y_" + uid, squareScrollY)
                    .putInt("tab_" + uid, tabIndex).apply();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    /** 记住广场 ScrollView 当前滚动位置；切 Tab 或离开页面都不会跳回顶部。 */
    private void captureSquareScroll() {
        if (squareScrollView != null) squareScrollY = squareScrollView.getScrollY();
    }

    private void buildShell() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        LinearLayout board = new LinearLayout(this);
        board.setOrientation(LinearLayout.VERTICAL);
        root.addView(board, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(8), dp(12), dp(6));
        top.setMinimumHeight(dp(52));
        board.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView back = text("‹", 30, TEXT, false);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(4), 0, dp(12), 0);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        top.addView(back, new LinearLayout.LayoutParams(dp(36), dp(44)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("MIYO", 20, ACCENT, true);
        if (android.os.Build.VERSION.SDK_INT >= 21) title.setLetterSpacing(0.08f);
        TextView sub = text("音乐交友 · 广场 · 私信", 10, DIM, false);
        titles.addView(title);
        titles.addView(sub);
        top.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView search = pill("搜索", 0x16FFFFFF, 0xCCFFFFFF, 0x33FFFFFF);
        search.setTextSize(11);
        search.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showUserSearch(); }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(58), dp(34));
        slp.rightMargin = dp(6);
        top.addView(search, slp);

        TextView refresh = pill("刷新", 0x14FFFFFF, 0xCCFFFFFF, 0x33FFFFFF);
        refresh.setTextSize(11);
        refresh.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { loadError = ""; loading = true; renderCurrent(); reload(); }
        });
        top.addView(refresh, new LinearLayout.LayoutParams(dp(62), dp(34)));

        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setGravity(Gravity.CENTER_VERTICAL);
        tabBar.setPadding(dp(12), dp(2), dp(12), dp(8));
        // v377：横屏/大字体下不再固定 44dp，避免四个标签上下被裁。
        tabBar.setMinimumHeight(dp(40));
        board.addView(tabBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        String[] labels = {"发现", "广场", "私信", "好友"};
        tabs = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView tab = new TextView(this);
            tab.setText(labels[i]);
            tab.setTextSize(12);
            tab.setSingleLine(true);
            tab.setIncludeFontPadding(false);
            tab.setGravity(Gravity.CENTER);
            tab.setClickable(true);
            tabs[i] = tab;
            tab.setMinHeight(dp(34));
            tab.setPadding(0, dp(6), 0, dp(6));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) tlp.leftMargin = dp(6);
            tabBar.addView(tab, tlp);
            tab.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    tabIndex = idx;
                    if (miyoUi != null) miyoUi.edit().putInt("tab_" + uid, tabIndex).apply();
                    renderCurrent();
                }
            });
        }
        paintTabs();

        pageHost = new FrameLayout(this);
        board.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        applyImmersiveBars(root);
    }

    /** MIYO 页也做透明沉浸状态栏：底色铺到屏幕顶，内容避让状态栏/导航栏。 */
    private void applyImmersiveBars(final FrameLayout root) {
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                getWindow().setStatusBarColor(0x00000000);
                getWindow().setNavigationBarColor(0x00000000);
                getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
                if (Build.VERSION.SDK_INT >= 29) {
                    getWindow().setStatusBarContrastEnforced(false);
                    getWindow().setNavigationBarContrastEnforced(false);
                }
                root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                    @Override
                    public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                        v.setPadding(0, insets.getSystemWindowInsetTop(), 0,
                                insets.getSystemWindowInsetBottom());
                        return insets;
                    }
                });
            }
        } catch (Throwable ignored) { }
    }

    private void paintTabs() {
        if (tabs == null) return;
        for (int i = 0; i < tabs.length; i++) {
            boolean on = i == tabIndex;
            tabs[i].setTextColor(on ? 0xFF062018 : 0xAAFFFFFF);
            tabs[i].setBackgroundDrawable(pillBg(on ? ACCENT : 0x0DFFFFFF,
                    on ? 0 : 0x22FFFFFF, 10));
            tabs[i].setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void reload() {
        if (uid == null || uid.length() == 0) return;
        loading = true;
        lastReloadAt = System.currentTimeMillis();
        // v377：先用上一次拉取的缓存秒开，再后台静默刷新；首屏不再干等 KV。
        if (!hasBootstrapData) {
            JSONObject cached = readBootstrapCache();
            // 第一次装、还没来得及预热时，先用内置种子帖秒开，网络回来再覆盖。
            if (cached == null) cached = readSeedBundle();
            if (cached != null) applyBundle(cached);
        }
        if (!hasBootstrapData) renderCurrent();
        new Thread(new Runnable() {
            public void run() {
                JSONObject got = null;
                String err = "";
                try { got = MiyoApi.bootstrap(uid); }
                catch (Throwable t) { err = friendly(t); }
                final JSONObject fg = got;
                final String fe = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (destroyed) return;
                        loading = false;
                        if (fg == null) {
                            if (!hasBootstrapData) loadError = fe;
                        } else {
                            loadError = "";
                            applyBundle(fg);
                            saveBootstrapCache(fg);
                        }
                        renderCurrent();
                        if (pendingComposeSong != null && fg != null && !destroyed) {
                            JSONObject shareSong = pendingComposeSong;
                            pendingComposeSong = null;
                            showComposer(shareSong);
                        }
                    }
                });
            }
        }).start();
    }

    private File chatCacheFile(String peer) {
        return new File(getFilesDir(), "miyo_" + CACHE_VERSION + "_chat_" + uid + "_"
                + (peer == null ? "unknown" : peer) + ".json");
    }

    private List<JSONObject> readChatCache(String peer) {
        File f = chatCacheFile(peer);
        if (!f.isFile() || f.length() <= 0 || f.length() > 4 * 1024 * 1024L) return null;
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            InputStreamReader r = new InputStreamReader(in, "UTF-8");
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
            JSONArray a = new JSONArray(sb.toString());
            List<JSONObject> out = new ArrayList<JSONObject>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) out.add(o);
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    private void saveChatCache(final String peer, final List<JSONObject> rows) {
        if (rows == null) return;
        new Thread(new Runnable() {
            public void run() {
                FileOutputStream out = null;
                try {
                    JSONArray a = new JSONArray();
                    for (int i = 0; i < rows.size(); i++) a.put(rows.get(i));
                    String body = a.toString();
                    if (body.length() > 4 * 1024 * 1024) return;
                    File f = chatCacheFile(peer);
                    File tmp = new File(f.getAbsolutePath() + "." + System.nanoTime() + ".tmp");
                    out = new FileOutputStream(tmp);
                    OutputStreamWriter w = new OutputStreamWriter(out, "UTF-8");
                    w.write(body);
                    w.flush();
                    out.close();
                    out = null;
                    if (!tmp.renameTo(f)) {
                        try { f.delete(); } catch (Throwable ignored) { }
                        tmp.renameTo(f);
                    }
                } catch (Throwable ignored) {
                } finally {
                    try { if (out != null) out.close(); } catch (Throwable ignored) { }
                }
            }
        }, "yumi-chat-cache").start();
    }

    private void applyBundle(JSONObject fg) {
        try {
            profiles = array(fg, "profiles");
            mergeLocalBots();
            feed = array(fg, "feed");
            mergeLocalBotFeed();
            sortFeedNewest();
            friends = array(fg, "friends");
            requests = array(fg, "requests");
            conversations = array(fg, "conversations");
            JSONObject me = findProfile(uid);
            if (me != null) myPrefs = strings(me, "prefs");
            hasBootstrapData = true;
        } catch (Throwable ignored) { }
    }

    // ================= v378：99 个音乐同好，全天 24 小时轮排（v379 文案去模板化） =================

    private static final int BOT_COUNT = 160;
    private static final int BOT_SLOTS = BOT_COUNT * 2;
    private static final String[] BOT_PREFIX = {
            "晚风", "海边", "旧磁", "电音", "民谣", "爵士", "星野", "小满", "白噪", "午后",
            "雨巷", "北岛", "南音", "雾灯", "银河", "潮汐", "纸飞机"
    };
    private static final String[] BOT_SUFFIX = {
            "电台", "唱片", "耳机", "手记", "散步", "汽水", "邮局", "花园", "旅人", "夜航"
    };
    private static final String[][] BOT_PREFS = {
            {"流行", "华语"}, {"摇滚", "现场"}, {"民谣", "吉他"}, {"电子", "氛围"},
            {"爵士", "钢琴"}, {"纯音乐", "雨声"}, {"日系", "动画"}, {"说唱", "节奏"},
            {"古典", "弦乐"}, {"R&B", "治愈"}
    };
    private static final String[][] BOT_SONGS = {
            {"晴天", "周杰伦"}, {"海阔天空", "Beyond"}, {"后来", "刘若英"},
            {"夜空中最亮的星", "逃跑计划"}, {"董小姐", "宋冬野"},
            {"Fly Me to the Moon", "Frank Sinatra"}, {"打上花火", "DAOKO / 米津玄师"},
            {"稻香", "周杰伦"}, {"Experience", "Ludovico Einaudi"},
            {"Hotel California", "Eagles"}, {"七里香", "周杰伦"}, {"平凡之路", "朴树"},
            {"十年", "陈奕迅"}, {"Wake Me Up", "Avicii"}, {"南山南", "马頔"},
            {"Autumn Leaves", "Chet Baker"}, {"前前前世", "RADWIMPS"}, {"童年", "罗大佑"},
            {"River Flows in You", "Yiruma"}, {"Wish You Were Here", "Pink Floyd"},
            {"小幸运", "田馥甄"}, {"突然好想你", "五月天"}, {"演员", "薛之谦"},
            {"光年之外", "邓紫棋"}, {"成都", "赵雷"}, {"起风了", "买辣椒也用券"},
            {"晴天雨", "孙燕姿"}, {"如果云知道", "许茹芸"}, {"红豆", "王菲"},
            {"匆匆那年", "王菲"}, {"夜曲", "周杰伦"}, {"以父之名", "周杰伦"},
            {"烟花易冷", "周杰伦"}, {"山丘", "李宗盛"}, {"晚风", "陈婧霏"},
            {"New Boy", "朴树"}, {"蓝莲花", "许巍"}, {"故乡", "许巍"},
            {"曾经的你", "许巍"}, {"南方姑娘", "赵雷"}, {"理想", "赵雷"},
            {"玫瑰", "贰佰"}, {"斑马斑马", "宋冬野"}, {"安和桥", "宋冬野"},
            {"风吹麦浪", "李健"}, {"贝加尔湖畔", "李健"}, {"传奇", "王菲"},
            {"因为爱情", "陈奕迅 / 王菲"}, {"好久不见", "陈奕迅"}, {"浮夸", "陈奕迅"},
            {"K歌之王", "陈奕迅"}, {"富士山下", "陈奕迅"}, {"岁月如歌", "陈奕迅"},
            {"慢慢喜欢你", "莫文蔚"}, {"很爱很爱你", "刘若英"}, {"为爱痴狂", "刘若英"},
            {"勇气", "梁静茹"}, {"宁夏", "梁静茹"}, {"暖暖", "梁静茹"},
            {"可惜不是你", "梁静茹"}, {"情歌", "梁静茹"}, {"会呼吸的痛", "梁静茹"},
            {"遇见", "孙燕姿"}, {"天黑黑", "孙燕姿"}, {"我怀念的", "孙燕姿"},
            {"开始懂了", "孙燕姿"}, {"绿光", "孙燕姿"}, {"尚好的青春", "孙燕姿"},
            {"泡沫", "邓紫棋"}, {"喜欢你", "邓紫棋"}, {"倒数", "邓紫棋"},
            {"句号", "邓紫棋"}, {"来自天堂的魔鬼", "邓紫棋"}, {"差不多姑娘", "邓紫棋"},
            {"平凡天使", "邓紫棋"}, {"一路向北", "周杰伦"}, {"搁浅", "周杰伦"},
            {"枫", "周杰伦"}, {"告白气球", "周杰伦"}, {"等你下课", "周杰伦"},
            {"说好不哭", "周杰伦"}, {"Mojito", "周杰伦"}, {"花海", "周杰伦"},
            {"兰亭序", "周杰伦"}, {"青花瓷", "周杰伦"}, {"东风破", "周杰伦"},
            {"后来遇见的他", "刘若英"}, {"亲爱的路人", "刘若英"}, {"成全", "刘若英"},
            {"一路生花", "温奕心"}, {"漠河舞厅", "柳爽"}, {"海底", "一支榴莲"},
            {"云烟成雨", "房东的猫"}, {"晚安", "颜人中"}, {"水星记", "郭顶"},
            {"化身孤岛的鲸", "周深"}, {"这世界那么多人", "莫文蔚"},
            {"萱草花", "张小斐"}, {"挪威的森林", "伍佰 & China Blue"}
    };
    // v379：广场文案不再是同一个句式复制 99 份，按「安静 / 热情 / 冷淡 / 提问 / 场景」
    // 五种口吻分组，再叠加时段、歌曲和不同结尾，每个人说话方式不一样。
    // 99 条结尾对应 99 个同好，每人当天分到一条，不互相重复。
    private static final String[] BOT_LINES = {
            "前奏一响就舍不得切", "副歌还是会起鸡皮疙瘩", "适合在路上循环",
            "夜里听特别安静", "像把一段时间折好收起来", "今天单曲循环了很久",
            "随机播放到它，突然停了一下", "适合配一杯热饮", "听完想给老朋友发条消息",
            "旋律不复杂，但很耐听", "越听越像在讲自己的事", "听完心里空了一小块",
            "副歌没记住，前奏记住了", "适合边走路边听", "今天靠它撑过下午",
            "音量开得很小，刚刚好", "听到一半去倒了杯水", "想起第一次听它的时候",
            "歌词没全懂，情绪懂了", "放在歌单里很久，今天才点开", "循环到第五遍还没腻",
            "适合一个人待着的时候", "不适合说话，适合听着", "听完把手机放下了",
            "有点像旧电影的背景", "听得太熟，反而说不出哪里好", "今天第一次听，已经收藏了",
            "耳机里只剩下它", "听到某一句突然走神", "适合收尾的一首",
            "不是新歌，但今天很想听", "听完才发现外面天黑了", "副歌一起，心情就好了点",
            "适合在等车的时候听", "听着听着把房间收拾完了", "今天循环它，没什么理由",
            "旋律一慢下来，人也静了", "听完想去很远的地方", "不算惊喜，但很稳",
            "放在最后，刚好", "听了很多年，还是会点开", "前奏比记忆里更长",
            "副歌没有想象中高", "适合把灯关掉听", "今天第一次认真看歌词",
            "听到一半才发现听过", "像有人把话说得很轻", "旋律绕了一圈又回来",
            "适合在回家的路上", "听完没有立刻切歌", "这首歌今天出现得刚好",
            "耳机音量只开了一格", "副歌之前有一小段很安静", "听到结尾还坐着没动",
            "适合在不想说话的时候", "今天没有快进", "听完想起一个很久没联系的人",
            "歌单里最旧的一首", "听到第二遍才喜欢", "适合配窗外的雨",
            "这一刻突然不想换歌", "旋律比歌词先记住", "副歌之后还有一段",
            "听完觉得房间更静了", "今天一直在重复这一首", "适合在睡前留到最后",
            "听完没有马上关掉", "有点像某年夏天的背景", "听到这句时刚好抬头",
            "适合一个人走夜路", "今天没舍得切", "旋律很慢，时间也慢",
            "听完想把歌单翻一遍", "副歌没有特别用力", "适合在忙完之后听",
            "耳机里只剩这一首", "今天第一次听完整", "听到一半想起电视剧",
            "适合把声音调低", "旋律一出来就认出来了", "听完才注意到时间",
            "今天反反复复都是它", "适合在车上放", "听完觉得今天没那么糟",
            "这首歌不新，但很稳", "听到结尾才舍得切", "适合在发呆的时候",
            "今天单曲循环到忘记时间", "旋律有点像老朋友说话", "听完把窗口打开了",
            "放在歌单最前面", "今天只想听这一首", "听到副歌才想起来听过",
            "适合在晚饭后", "听完没有立刻起身", "旋律很轻，歌词很近",
            "今天听到它就停了", "适合留到夜里", "听完觉得还可以再听一遍"
    };
    // 五种口吻，每组 20 个句式，共 100 个模板；99 个同好每天分到不同模板。
    private static final String[][] BOT_POST_TEMPLATES = {
            { // 安静
                    "耳机里是《%s》，%l。",
                    "《%s》听完了，%l。",
                    "这个点还在放《%s》。%l。",
                    "没有切歌，《%s》一直循环着。",
                    "今天只留了这一首，《%s》。%l。",
                    "把《%s》放到最后，%l。",
                    "%t，随机到《%s》。%l。",
                    "《%s》的声音很小，%l。",
                    "《%s》循环了一下午，%l。",
                    "刚才又点开《%s》，%l。",
                    "最近总觉得《%s》很耐听，%l。",
                    "把《%s》放进常听歌单了，%l。",
                    "听到《%s》的时候，正好在想事情。%l。",
                    "《%s》前奏很长，%l。",
                    "今天没怎么说话，只听《%s》。",
                    "《%s》播完，房间又安静下来。",
                    "调低音量，放《%s》。%l。",
                    "《%s》适合现在，%l。",
                    "循环列表里只剩《%s》。%l。",
                    "听《%s》的时候，时间过得很快。"
            },
            { // 热情
                    "挖到一首能循环一整天的，《%s》！%l。",
                    "《%s》真的越听越上头，%l。",
                    "今天必须把《%s》推给你们，%l。",
                    "前奏一响我人就没了，《%s》。%l。",
                    "谁还没听《%s》？%l。",
                    "《%s》加进今晚的歌单，%l。",
                    "%t，听到《%s》一下子精神了。%l。",
                    "这首《%s》我能听一整年，%l。",
                    "《%s》太上头了，%l。",
                    "这首歌我必须再发一次，《%s》。%l。",
                    "今天的好心情是《%s》给的，%l。",
                    "《%s》一响，整个人都活了。%l。",
                    "把《%s》推荐给所有人，%l。",
                    "真的别切《%s》，%l。",
                    "《%s》听完还想再来一遍。",
                    "今天循环最多的一首，《%s》。%l。",
                    "《%s》值得占一个歌单位置，%l。",
                    "听到《%s》就想分享，%l。",
                    "这首《%s》太适合当背景了，%l。",
                    "《%s》听完，心情好了不少。%l。"
            },
            { // 冷淡
                    "《%s》还行，%l。",
                    "今天歌单很杂，唯一没切的是《%s》。%l。",
                    "随机到《%s》。%l。",
                    "没什么特别的，就是《%s》听了很多遍。",
                    "《%s》，%l。没了。",
                    "下午到现在都在放《%s》，%l。",
                    "%t，翻到《%s》。%l。",
                    "不推荐别的，就《%s》。%l。",
                    "循环了几遍《%s》，%l。",
                    "歌单里翻到《%s》，%l。",
                    "今天没什么想说的，《%s》还可以。%l。",
                    "《%s》不算新，但还能听。%l。",
                    "就听《%s》，别的没动。%l。",
                    "《%s》放在列表里，没切。%l。",
                    "《%s》适合当背景，%l。",
                    "听完《%s》，没什么特别的感觉。%l。",
                    "《%s》先留着，%l。",
                    "今天只点开了《%s》，%l。",
                    "《%s》听到一半，%l。",
                    "没什么歌单计划，放着《%s》。%l。"
            },
            { // 提问
                    "有人也喜欢《%s》吗？%l。",
                    "《%s》你们听的是哪个版本？%l。",
                    "如果今天只能推荐一首，我选《%s》。%l。",
                    "最近老刷到《%s》，%l。你们呢？",
                    "有没有人和我一样，一听到《%s》就停下来？",
                    "《%s》适合分享给谁？%l。",
                    "%t，你们在听什么？我这边是《%s》。",
                    "《%s》和今天的心情，哪个更先到？",
                    "《%s》有人听过吗？%l。",
                    "你们今天在循环什么？我这边是《%s》。",
                    "《%s》适合夜里听吗？%l。",
                    "如果把《%s》放进歌单，你会放第几首？",
                    "《%s》这个前奏，有人认得吗？",
                    "最近在听《%s》，你们呢？%l。",
                    "《%s》听完会想起谁？%l。",
                    "有没有一首歌，像《%s》一样让你停下来？",
                    "今天推荐《%s》，会不会太晚？%l。",
                    "《%s》听几遍才会腻？我还没腻。",
                    "有人把《%s》当睡前歌吗？%l。",
                    "你们会为《%s》停下手里的歌吗？"
            },
            { // 场景
                    "%t，放一首《%s》。%l。",
                    "%t，耳机里是《%s》。%l。",
                    "今天的背景音是《%s》。%l。",
                    "把《%s》调到很小声，%l。",
                    "一边收拾房间一边听《%s》，%l。",
                    "《%s》放到一半，突然想停一下。%l。",
                    "窗外没什么声音，只有《%s》。%l。",
                    "《%s》是%a的歌，%l。",
                    "下班路上听《%s》，%l。",
                    "屋里只开着灯，放《%s》。%l。",
                    "《%s》配今天的天气，%l。",
                    "一边等车一边听《%s》，%l。",
                    "窗外有风，放着《%s》。%l。",
                    "今天走路的背景音是《%s》。%l。",
                    "《%s》刚好接上现在的心情，%l。",
                    "把《%s》留在耳机里，%l。",
                    "夜里走路听《%s》，%l。",
                    "《%s》放到一半，去开了窗。%l。",
                    "今天的房间很安静，只有《%s》。",
                    "《%s》和窗外的声音混在一起，%l。"
            }
    };
    private static final String[][] BOT_TIME_LINES = {
            {"这个点还没睡", "夜里很安静", "刚关掉灯", "窗外没什么声音"},
            {"天刚亮", "早起通勤", "刚起床", "早上好"},
            {"上午忙完一阵", "刚坐下喝口水", "窗边有光", "还没到午饭"},
            {"午休", "刚吃完午饭", "午后犯困", "阳光有点晃"},
            {"下午有点走神", "快下班了", "阳光斜进来", "刚开完会"},
            {"刚下班", "晚饭后", "天黑了", "路灯刚亮"},
            {"睡前", "夜里", "忙完一天", "准备关灯"}
    };
    private static final String[] BOT_PLAIN_POSTS = {
            "今天没听新歌，翻来覆去还是那几首。",
            "歌单越积越多，真正听完的没几个。",
            "刚把一首歌听完整，没切。",
            "外面很安静，适合把音量关小一点。",
            "今天不推荐歌，想问问你们最近在听什么。",
            "存了一堆歌，结果一整天都在听同一首。",
            "随机播放真是个玄学。",
            "晚饭后把旧歌单从头翻到尾。",
            "耳机戴久了，耳朵有点热。",
            "今天唯一的娱乐是听歌。",
            "有点想听现场了。",
            "打开歌单又关掉，不知道听什么。",
            "最近听歌越来越慢，一首能放很久。",
            "把收藏夹清了一遍，删掉了几首。",
            "今天没有单曲循环，难得。",
            "下雨天最适合听歌，可惜今天没下。",
            "忙到没时间听歌，只能睡前补一首。",
            "歌单里的歌比朋友还多。",
            "今天听到一首很熟的歌，想不起名字。",
            "有点累，不想说话，放点音乐就好。"
    };

    private void mergeLocalBots() {
        List<JSONObject> clean = new ArrayList<JSONObject>();
        for (int i = 0; i < profiles.size(); i++) {
            JSONObject p = profiles.get(i);
            String id = p == null ? "" : p.optString("id", "");
            if (id.startsWith("miyo_seed_") || isClientBot(id)) continue; // 旧种子/本轮本地角色不重复
            clean.add(p);
        }
        for (int i = 0; i < BOT_COUNT; i++) clean.add(localBotProfile(i));
        profiles = clean;
    }

    /** v435：给主界面搜索用户复用；本地同好与服务器真实用户一起参与搜索。 */
    public static List<JSONObject> localBots() {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (int i = 0; i < BOT_COUNT; i++) out.add(localBotProfile(i));
        return out;
    }

    private static String localBotNick(int index) {
        int p = (index * 37 + 7) % BOT_COUNT;
        if (p < 0) p += BOT_COUNT;
        return BOT_PREFIX[p / 10] + BOT_SUFFIX[p % 10];
    }

    private static String localBotId(int index) {
        // 不用 66000000+i 这种一眼能看出的连号；在 66xxxxxx 段内做稳定散列，仍然保持 8 位数字。
        int n = 66000000 + (int) (((long) index * 7919L + 104729L) % 1000000L);
        return String.valueOf(n);
    }

    private static JSONObject localBotProfile(int index) {
        String id = localBotId(index);
        JSONObject p = new JSONObject();
        try {
            p.put("id", id);
            p.put("nick", localBotNick(index));
            String[] prefs = BOT_PREFS[index % BOT_PREFS.length];
            JSONArray pa = new JSONArray();
            for (int i = 0; i < prefs.length; i++) pa.put(prefs[i]);
            p.put("prefs", pa);
            p.put("artists", new JSONArray());
            p.put("song", JSONObject.NULL);
            p.put("avatar", "");
            p.put("bio", prefs[0] + "和" + prefs[1] + "，慢慢听，也慢慢认识同好。");
            p.put("ts", 0);
            p.put("seed", true);
        } catch (Throwable ignored) { }
        return p;
    }

    private long localDayStart(long now) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private long localLatestSlotTs(long now) {
        long day = localDayStart(now);
        long slot = 86400000L / BOT_SLOTS;
        int idx = (int) ((now - day) / slot);
        if (idx < 0) idx = 0;
        if (idx >= BOT_SLOTS) idx = BOT_SLOTS - 1;
        return day + idx * slot;
    }

    private static int botMod(int value, int mod) {
        int r = value % mod;
        return r < 0 ? r + mod : r;
    }

    private String botTimeLine(long ts, long dayStart, int bot, int day) {
        long hourLong = (ts - dayStart) / 3600000L;
        int hour = (int) (hourLong % 24L);
        if (hour < 0) hour += 24;
        int bucket = hour < 5 ? 0 : (hour < 9 ? 1 : (hour < 12 ? 2
                : (hour < 14 ? 3 : (hour < 18 ? 4 : (hour < 21 ? 5 : 6)))));
        String[] lines = BOT_TIME_LINES[bucket];
        return lines[botMod(bot * 7 + day, lines.length)];
    }

    private JSONObject localBotPost(int bot, long ts, long dayStart, int edition) {
        String id = "bot-" + ts + "-" + bot + "-" + edition;
        String nick = localBotNick(bot);
        int slot = (int) ((ts - dayStart) / (86400000L / BOT_SLOTS));
        // 同一次广场排布里，99 条帖子可能跨到前一天；内容分配统一按“今天”做一轮，
        // 避免跨天那几条和今天的文案撞车。
        int feedDay = (int) (localDayStart(System.currentTimeMillis()) / 86400000L);
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("uid", localBotId(bot));
            o.put("nick", nick);
            o.put("avatar", "");
            o.put("ts", ts);
            // v379：大约每 9 条留一条纯文字，避免每个人都像在完成“推荐一首歌”的作业。
            boolean plain = botMod(bot * 5 + feedDay * 7 + slot * 3 + edition * 11, 9) == 0;
            if (plain) {
                o.put("text", BOT_PLAIN_POSTS[botMod(bot + feedDay * 3, BOT_PLAIN_POSTS.length)]);
                o.put("song", JSONObject.NULL);
                o.put("emoji", "");
            } else {
                int songIndex = botMod(bot + feedDay * 17 + edition * 29, BOT_SONGS.length);
                int lineIndex = botMod(bot + feedDay * 37 + edition * 43, BOT_LINES.length);
                String[] song = BOT_SONGS[songIndex];
                String line = BOT_LINES[lineIndex];
                String time = botTimeLine(ts, dayStart, bot, feedDay);
                // 160 个同好 × 每天两条，口吻/句式/歌曲组合尽量错开。
                int order = botMod(bot + feedDay * 13 + edition * 53, BOT_COUNT * 31);
                int voice = order % BOT_POST_TEMPLATES.length;
                String[] group = BOT_POST_TEMPLATES[voice];
                String template = group[(order / BOT_POST_TEMPLATES.length) % group.length];
                String text = template.replace("%s", song[0])
                        .replace("%a", song[1])
                        .replace("%l", line)
                        .replace("%t", time);
                o.put("text", text);
                JSONObject s = new JSONObject();
                s.put("id", 0);
                s.put("name", song[0]);
                s.put("artist", song[1]);
                s.put("pic", "");
                o.put("song", s);
                o.put("emoji", ((bot + feedDay) % 5 == 0)
                        ? "miyo_" + (bot % 12 + 1 < 10 ? "0" + (bot % 12 + 1) : String.valueOf(bot % 12 + 1)) + ".png" : "");
            }
        } catch (Throwable ignored) { }
        return o;
    }

    /** v435：160 个同好 × 每天 2 条 = 320 条排期，跨天自动续排。 */
    private void mergeLocalBotFeed() {
        List<JSONObject> clean = new ArrayList<JSONObject>();
        for (int i = 0; i < feed.size(); i++) {
            JSONObject p = feed.get(i);
            String uid = p == null ? "" : p.optString("uid", "");
            String id = p == null ? "" : p.optString("id", "");
            if (uid.startsWith("miyo_seed_") || id.startsWith("bot-")) continue;
            clean.add(p);
        }
        long now = System.currentTimeMillis();
        long day = localDayStart(now);
        long slot = 86400000L / BOT_SLOTS;
        int latest = (int) ((now - day) / slot);
        if (latest < 0) latest = 0;
        if (latest >= BOT_SLOTS) latest = BOT_SLOTS - 1;
        for (int j = 0; j < BOT_SLOTS; j++) {
            long idx = latest - j;
            long ts = day + idx * slot;
            int bot = (int) (idx % BOT_COUNT);
            if (bot < 0) bot += BOT_COUNT;
            int edition = (int) (idx / BOT_COUNT);
            clean.add(localBotPost(bot, ts, day + (idx - bot - edition * BOT_COUNT) * slot, edition));
        }
        feed = clean;
        lastBotScheduleTs = day + latest * slot;
    }

    private void startBotSchedule() {
        if (botScheduleTick != null) return;
        botScheduleTick = new Runnable() {
            public void run() {
                if (destroyed) return;
                try {
                    long now = System.currentTimeMillis();
                    long newest = localLatestSlotTs(now);
                    if (newest > lastBotScheduleTs && hasBootstrapData) {
                        mergeLocalBotFeed();
                        sortFeedNewest();
                        if (tabIndex == 1) renderCurrent();
                    }
                } catch (Throwable ignored) { }
                if (!destroyed) ui.postDelayed(this, 60 * 1000L);
            }
        };
        ui.postDelayed(botScheduleTick, 60 * 1000L);
    }

    /** 广场永远按发布时间倒序：最新拉到的帖子在最上面。 */
    private void sortFeedNewest() {
        try {
            Collections.sort(feed, new Comparator<JSONObject>() {
                public int compare(JSONObject a, JSONObject b) {
                    long ta = a == null ? 0 : a.optLong("ts", 0);
                    long tb = b == null ? 0 : b.optLong("ts", 0);
                    if (tb > ta) return 1;
                    if (tb < ta) return -1;
                    return 0;
                }
            });
        } catch (Throwable ignored) { }
    }

    private File bootstrapCacheFile() {
        return new File(getFilesDir(), "miyo_" + CACHE_VERSION + "_bootstrap_" + uid + ".json");
    }

    private void saveBootstrapCache(JSONObject o) {
        writeBundleCache(bootstrapCacheFile(), o);
    }

    private static void writeBundleCache(File f, JSONObject o) {
        if (o == null) return;
        String body = o.toString();
        if (body.length() > 5 * 1024 * 1024) return; // 过大的图片帖不落盘，避免下次读缓存反而卡
        File tmp = new File(f.getAbsolutePath() + "." + System.nanoTime() + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            OutputStreamWriter w = new OutputStreamWriter(out, "UTF-8");
            w.write(body);
            w.flush();
            out.close();
            out = null;
            if (!tmp.renameTo(f)) {
                try { f.delete(); } catch (Throwable ignored) { }
                tmp.renameTo(f);
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) { }
            try { if (tmp.isFile()) tmp.delete(); } catch (Throwable ignored) { }
        }
    }

    /** v377：App 启动就预热 MIYO 首屏，用户点进 MIYO 时先看到上一次的缓存。 */
    public static void prefetch(final android.content.Context c) {
        if (c == null) return;
        try {
            String u = c.getSharedPreferences("yumi_account", 0).getString("user", "");
            if (u == null || u.length() == 0) return;
            final File f = new File(c.getFilesDir(), "miyo_" + CACHE_VERSION + "_bootstrap_" + u + ".json");
            if (f.isFile() && System.currentTimeMillis() - f.lastModified() < 10 * 60 * 1000L) return;
            final String uid = u;
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try { writeBundleCache(f, MiyoApi.bootstrap(uid)); } catch (Throwable ignored) { }
                }
            }, "yumi-miyo-prefetch");
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        } catch (Throwable ignored) { }
    }

    private JSONObject readSeedBundle() {
        InputStream in = null;
        try {
            in = getAssets().open("miyo/bootstrap_seed.json");
            InputStreamReader r = new InputStreamReader(in, "UTF-8");
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
            JSONObject o = new JSONObject(sb.toString());
            if (o.optJSONArray("profiles") == null || o.optJSONArray("feed") == null) return null;
            return o;
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    private JSONObject readBootstrapCache() {
        File f = bootstrapCacheFile();
        if (!f.isFile() || f.length() <= 0 || f.length() > 6 * 1024 * 1024L) return null;
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            InputStreamReader r = new InputStreamReader(in, "UTF-8");
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
            return new JSONObject(sb.toString());
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    private void renderCurrent() {
        if (pageHost == null) return;
        paintTabs();
        captureSquareScroll();
        pageHost.removeAllViews();
        squareScrollView = null;
        if (loading && !hasBootstrapData && tabIndex != 0) {
            addPage(emptyCard("正在连接 MIYO…"));
            return;
        }
        if (tabIndex == 0) renderDiscover();
        else if (tabIndex == 1) renderSquare();
        else if (tabIndex == 2) renderMessages();
        else renderFriends();
    }

    private void addPage(View v) {
        pageHost.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ---------------- 发现 / 偏好匹配 ----------------

    private void renderDiscover() {
        ScrollView sv = scroll();
        LinearLayout col = column();
        sv.addView(col);
        addPage(sv);

        if (loadError.length() > 0) col.addView(noteCard("MIYO 服务暂时连不上：" + loadError
                + "\n点右上角「刷新」重试。"), lp());

        LinearLayout meCard = card(CARD, 0x22FFFFFF);
        LinearLayout row = rowLine();
        TextView av = avatar(nick, 54);
        row.addView(av);
        LinearLayout names = column();
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(10);
        names.addView(text(nick, 17, TEXT, true));
        names.addView(text("ID " + (uid.length() == 0 ? "未登录" : uid)
                + " · 我的 MIYO 名片", 11, DIM, false));
        row.addView(names, nlp);
        TextView edit = pill("编辑", 0x16FFFFFF, 0xCCFFFFFF, 0x33FFFFFF);
        edit.setTextSize(11);
        edit.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showProfileEditor(); }
        });
        row.addView(edit, new LinearLayout.LayoutParams(dp(58), dp(32)));
        meCard.addView(row, lp());

        meCard.addView(text("音乐偏好", 12, DIM, true), marginLp(0, 12, 0, 4));
        LinearLayout chips = flowChips(myPrefs,
                myPrefs.size() == 0 ? new String[]{"还没有选择，去编辑名片添加"} : null);
        meCard.addView(chips, lp());
        Song cur = currentSong();
        meCard.addView(text(cur == null ? "正在播放：暂无（发帖时可手动只发文字）"
                        : "正在播放：" + cur.name + " · " + cur.artist,
                11, 0x77FFFFFF, false), marginLp(0, 9, 0, 0));
        col.addView(meCard, marginLp(0, 0, 0, 10));

        LinearLayout match = card(CARD2, 0x22FFFFFF);
        match.addView(text("音乐偏好匹配", 16, TEXT, true));
        match.addView(text("同一首歌、同一种风格，先从共同喜欢开始。", 11, DIM, false),
                marginLp(0, 3, 0, 8));
        if (myPrefs.size() == 0) {
            match.addView(text("先在上面的「编辑」里选至少一个偏好，才能匹配。", 12,
                    0xAAFFFFFF, false), marginLp(0, 4, 0, 0));
        } else if (profiles.size() <= 1) {
            match.addView(text("目前还没有其他 MIYO 用户。\n去「广场」发第一条音乐分享，"
                    + "让同好找到你。", 12, 0xAAFFFFFF, false), marginLp(0, 4, 0, 0));
        } else {
            List<Match> list = computeMatches();
            if (list.size() == 0) {
                match.addView(text("暂时没有可匹配的人，等更多同好加入。", 12,
                        0xAAFFFFFF, false));
            }
            for (int i = 0; i < list.size() && i < 8; i++) {
                Match m = list.get(i);
                match.addView(matchRow(m));
            }
        }
        col.addView(match, lp());

        LinearLayout tips = card(0x0DFFFFFF, 0x1AFFFFFF);
        tips.addView(text("MIYO 是什么？", 13, TEXT, true));
        tips.addView(text("不是陌生人速配，而是用音乐品味认识同好：先看偏好和正在听的歌，"
                + "再打招呼、加好友、私信。", 11, DIM, false), marginLp(0, 5, 0, 0));
        col.addView(tips, marginLp(0, 10, 0, 0));
    }

    private List<Match> computeMatches() {
        List<Match> out = new ArrayList<Match>();
        for (int i = 0; i < profiles.size(); i++) {
            JSONObject p = profiles.get(i);
            String id = p.optString("id", "");
            if (id.length() == 0 || id.equals(uid) || id.equals("miyo_official")) continue;
            List<String> pp = strings(p, "prefs");
            int common = 0;
            for (int k = 0; k < myPrefs.size(); k++) {
                if (pp.contains(myPrefs.get(k))) common++;
            }
            int union = myPrefs.size() + pp.size() - common;
            int score = union <= 0 ? 0 : Math.round(common * 100f / union);
            Match m = new Match();
            m.profile = p;
            m.score = score;
            m.common = common;
            out.add(m);
        }
        Collections.sort(out, new Comparator<Match>() {
            public int compare(Match a, Match b) { return b.score - a.score; }
        });
        return out;
    }

    private View matchRow(Match m) {
        final JSONObject p = m.profile;
        LinearLayout box = rowLine();
        box.setBackgroundDrawable(round(0x08FFFFFF, 0x18FFFFFF, 11));
        box.setPadding(dp(10), dp(9), dp(10), dp(9));
        String n = p.optString("nick", "音乐好友");
        box.addView(avatar(n, 38));
        LinearLayout mid = column();
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = dp(9);
        mid.addView(text(n + "   " + m.score + "%", 13, TEXT, true));
        mid.addView(text("共同偏好 " + m.common + " 个"
                + (p.optJSONObject("song") != null ? " · 也在听歌" : ""), 10, DIM, false));
        box.addView(mid, mlp);
        TextView hi = pill("打招呼", 0x1A35E0B0, ACCENT, 0x5535E0B0);
        hi.setTextSize(11);
        hi.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showChat(p); }
        });
        box.addView(hi, new LinearLayout.LayoutParams(dp(66), dp(31)));
        TextView add = pill("加好友", 0x12FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        add.setTextSize(11);
        add.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { friendRequest(p); }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(62), dp(31));
        alp.leftMargin = dp(6);
        box.addView(add, alp);
        box.setLayoutParams(marginLp(0, 7, 0, 0));
        return box;
    }

    // ---------------- 广场 ----------------

    private void renderSquare() {
        final ScrollView sv = scroll();
        LinearLayout col = column();
        sv.addView(col);
        addPage(sv);

        if (loadError.length() > 0) col.addView(noteCard("广场加载失败：" + loadError), lp());

        LinearLayout compose = card(CARD, 0x22FFFFFF);
        LinearLayout top = rowLine();
        top.addView(avatar(nick, 36));
        LinearLayout tx = column();
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(9);
        tx.addView(text("分享一首歌，或说说你在听什么", 12, 0xCCFFFFFF, false));
        Song s = currentSong();
        tx.addView(text(s == null ? "当前没有播放歌曲" : "♪ " + s.name + " · " + s.artist,
                10, s == null ? 0x66FFFFFF : ACCENT, false), marginLp(0, 2, 0, 0));
        top.addView(tx, tlp);
        TextView go = pill("发帖", ACCENT, 0xFF062018, 0);
        go.setTextSize(11);
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showComposer(); }
        });
        top.addView(go, new LinearLayout.LayoutParams(dp(58), dp(32)));
        compose.addView(top, lp());
        col.addView(compose, marginLp(0, 0, 0, 10));

        if (feed.size() == 0) {
            col.addView(emptyCard("广场还没有帖子。\n发第一首正在听的歌，等一个同好。"),
                    marginLp(0, 8, 0, 0));
            return;
        }
        // v435：本机同好从 99 扩到 160，每人每天 2 条后总量到 320；
        // 真机 ScrollView 一次铺 320 张卡会卡，首屏只铺最近 120 条，旧帖仍在数据里。
        int showCount = feed.size() > 120 ? 120 : feed.size();
        for (int i = 0; i < showCount; i++) {
            col.addView(feedCard(feed.get(i)), marginLp(0, 0, 0, 9));
        }
        if (feed.size() > showCount) {
            col.addView(text("仅展示最近 " + showCount + " 条，下面的内容会在下一时段自动换新。",
                    11, 0x66FFFFFF, false), marginLp(8, 2, 8, 8));
        }
        squareScrollView = sv;
        final int targetY = squareScrollY;
        if (targetY > 0) {
            sv.post(new Runnable() {
                public void run() { sv.scrollTo(0, targetY); }
            });
        }
    }

    private View feedCard(final JSONObject post) {
        LinearLayout box = card(CARD, 0x1AFFFFFF);
        LinearLayout head = rowLine();
        final String pn = post.optString("nick", "音乐好友");
        final String pid = post.optString("uid", "");
        head.addView(avatar(pn, 36));
        LinearLayout names = column();
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(9);
        names.addView(text(pn, 13, TEXT, true));
        names.addView(text(timeText(post.optLong("ts", 0)), 10, 0x66FFFFFF, false));
        head.addView(names, nlp);
        box.addView(head, lp());

        String body = post.optString("text", "");
        if (body.length() > 0) {
            box.addView(text(body, 13, 0xE6FFFFFF, false), marginLp(0, 8, 0, 0));
        }
        String emoji = post.optString("emoji", "");
        if (emoji.length() > 0) {
            Bitmap eb = sticker(emoji);
            if (eb != null) {
                ImageView ev = new ImageView(this);
                ev.setImageBitmap(eb);
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(78), dp(78));
                elp.topMargin = dp(7);
                box.addView(ev, elp);
            }
        }
        String image = post.optString("image", "");
        if (image.length() > 0 && image.indexOf("base64,") > 0) {
            try {
                byte[] bytes = Base64.decode(image.substring(image.indexOf("base64,") + 7),
                        Base64.DEFAULT);
                Bitmap ib = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (ib != null) {
                    ImageView iv = new ImageView(this);
                    iv.setAdjustViewBounds(true);
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    iv.setImageBitmap(ib);
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    ilp.topMargin = dp(8);
                    box.addView(iv, ilp);
                }
            } catch (Throwable ignored) { }
        }
        JSONObject song = post.optJSONObject("song");
        if (song != null && song.optString("name", "").length() > 0) {
            LinearLayout sc = rowLine();
            sc.setBackgroundDrawable(round(0x0F35E0B0, 0x3335E0B0, 9));
            sc.setPadding(dp(9), dp(7), dp(9), dp(7));
            TextView note = text("♪", 16, ACCENT, true);
            sc.addView(note);
            LinearLayout info = column();
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            ilp.leftMargin = dp(8);
            info.addView(text(song.optString("name", ""), 12, 0xFFEFFFFA, true));
            info.addView(text(song.optString("artist", ""), 10, 0x99FFFFFF, false));
            sc.addView(info, ilp);
            TextView listen = pill("播放", 0x1AFFFFFF, 0xAAFFFFFF, 0x22FFFFFF);
            listen.setTextSize(10);
            final JSONObject sharedSong = song;
            View.OnClickListener playShared = new View.OnClickListener() {
                public void onClick(View v) { openSharedSong(sharedSong); }
            };
            sc.setOnClickListener(playShared);
            listen.setOnClickListener(playShared);
            sc.addView(listen, new LinearLayout.LayoutParams(dp(52), dp(27)));
            box.addView(sc, marginLp(0, 8, 0, 0));
        }

        LinearLayout actions = rowLine();
        TextView chat = pill("私信", 0x16FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        chat.setTextSize(10);
        chat.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                JSONObject p = findProfile(pid);
                if (p == null) { toast("找不到这位用户"); return; }
                showChat(p);
            }
        });
        actions.addView(chat, new LinearLayout.LayoutParams(dp(58), dp(29)));
        TextView add = pill(isFriend(pid) ? "已好友" : "加好友",
                0x16FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        add.setTextSize(10);
        add.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                JSONObject p = findProfile(pid);
                if (p != null) friendRequest(p);
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(62), dp(29));
        alp.leftMargin = dp(6);
        actions.addView(add, alp);
        TextView cm = pill("评论", 0x16FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        cm.setTextSize(10);
        cm.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showComments(post); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(58), dp(29));
        clp.leftMargin = dp(6);
        actions.addView(cm, clp);
        if (uid != null && uid.equals(pid)) {
            TextView del = pill("删除", 0x1AFF6B6B, 0xFFFF9A9A, 0x33FF6B6B);
            del.setTextSize(10);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { confirmDeletePost(post); }
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(52), dp(29));
            dlp.leftMargin = dp(6);
            actions.addView(del, dlp);
        }
        box.addView(actions, marginLp(0, 9, 0, 0));
        return box;
    }

    /** v368：广场分享歌曲点击 → 回主播放器全屏播放页。 */
    private void openSharedSong(JSONObject song) {
        if (song == null || song.optString("name", "").trim().length() == 0) {
            toast("这首分享没有歌曲信息");
            return;
        }
        captureSquareScroll();
        MainActivity.stageMiyoPlaySong(song.toString());
        miyoUi.edit().putInt("square_y_" + uid, squareScrollY)
                .putInt("tab_" + uid, 1)
                .putBoolean("return_square_" + uid, true)
                .putLong("return_at_" + uid, System.currentTimeMillis()).apply();
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra("miyo_play_song", song.toString());
            // v372：不销毁 MIYO，只把主界面提到前面；主界面返回时 MIYO 原页原位置还在栈里。
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable t) {
            toast("打开播放页失败");
        }
    }

    /** v368：删除自己发的广场帖子；后端校验 uid 归属。 */
    private void confirmDeletePost(final JSONObject post) {
        final String id = post.optString("id", "");
        if (id.length() == 0) return;
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("删除帖子");
        b.setMessage("删除后这条帖子和它的评论都会消失，确定吗？");
        b.setNegativeButton("取消", null);
        b.setPositiveButton("删除", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                deletePost(id);
            }
        });
        b.show();
    }

    private void deletePost(final String id) {
        new Thread(new Runnable() {
            public void run() {
                String err = "";
                try {
                    JSONObject body = new JSONObject();
                    body.put("uid", uid);
                    body.put("id", id);
                    MiyoApi.post("/post/delete", body);
                } catch (Throwable t) { err = friendly(t); }
                final String fe = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (fe.length() > 0) toast("删除失败：" + fe);
                        else { toast("帖子已删除"); reload(); }
                    }
                });
            }
        }).start();
    }

    private void showComposer() {
        showComposer(null);
    }

    private void showComposer(JSONObject initialSong) {
        composerImageData = "";
        composerEmojiData = "";
        final JSONObject songObj = initialSong != null ? initialSong : songJson(currentSong());
        final Dialog d = baseDialog();
        composerDialog = d;
        LinearLayout box = card(CARD, 0x33FFFFFF);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.addView(text("发到 MIYO 广场", 17, TEXT, true));
        box.addView(text("可附文字、图片或表情；也可以只分享歌曲。", 11, DIM, false),
                marginLp(0, 3, 0, 8));
        if (songObj != null) {
            LinearLayout srow = rowLine();
            srow.setBackgroundDrawable(round(0x0F35E0B0, 0x3335E0B0, 8));
            srow.setPadding(dp(9), dp(7), dp(9), dp(7));
            srow.addView(text("♪ " + songObj.optString("name", "") + " · "
                    + songObj.optString("artist", ""), 11, 0xFFEFFFFA, false));
            box.addView(srow, marginLp(0, 0, 0, 8));
        }
        final EditText input = edit("说点什么…（文字、图片、表情至少一项）");
        input.setMaxLines(5);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(84)));

        final ImageView imagePreview = new ImageView(this);
        imagePreview.setVisibility(View.GONE);
        imagePreview.setAdjustViewBounds(true);
        imagePreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imagePreview.setBackgroundDrawable(round(0xFF101821, 0x22FFFFFF, 9));
        composerImagePreview = imagePreview;
        box.addView(imagePreview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(112)));

        LinearLayout tools = rowLine();
        TextView imageBtn = pill("图片", 0x16FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        imageBtn.setTextSize(11);
        imageBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pickComposerImage(); }
        });
        tools.addView(imageBtn, new LinearLayout.LayoutParams(dp(62), dp(34)));
        final TextView emojiBtn = pill("表情", 0x16FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        emojiBtn.setTextSize(11);
        tools.addView(emojiBtn, new LinearLayout.LayoutParams(dp(62), dp(34)));
        final ImageView emojiPreview = new ImageView(this);
        emojiPreview.setVisibility(View.GONE);
        LinearLayout.LayoutParams eplp = new LinearLayout.LayoutParams(dp(54), dp(54));
        eplp.leftMargin = dp(7);
        tools.addView(emojiPreview, eplp);
        composerEmojiPreview = emojiPreview;
        final TextView emojiTip = text("", 10, DIM, false);
        LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        etlp.leftMargin = dp(7);
        tools.addView(emojiTip, etlp);
        box.addView(tools, marginLp(0, 7, 0, 0));

        final LinearLayout emojiPanel = column();
        emojiPanel.setVisibility(View.GONE);
        box.addView(emojiPanel, lp());
        final String[] set = {"miyo"};
        emojiBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (emojiPanel.getVisibility() == View.GONE) {
                    emojiPanel.setVisibility(View.VISIBLE);
                    buildComposerEmoji(emojiPanel, set, emojiPreview, emojiTip);
                } else {
                    emojiPanel.setVisibility(View.GONE);
                }
            }
        });

        LinearLayout bar = rowLine();
        TextView cancel = pill("取消", 0x14FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        });
        bar.addView(cancel, new LinearLayout.LayoutParams(0, dp(38), 1f));
        final TextView post = pill("发布", ACCENT, 0xFF062018, 0);
        post.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                final String txt = input.getText().toString().trim();
                if (txt.length() == 0 && songObj == null && composerImageData.length() == 0
                        && composerEmojiData.length() == 0) {
                    toast("写一句、选图片/表情，或先播放一首歌");
                    return;
                }
                post.setEnabled(false);
                post.setText("发布中");
                new Thread(new Runnable() {
                    public void run() {
                        String err = "";
                        try {
                            JSONObject body = new JSONObject();
                            body.put("uid", uid);
                            body.put("nick", nick);
                            body.put("avatar", "");
                            body.put("text", txt);
                            body.put("image", composerImageData);
                            body.put("emoji", composerEmojiData);
                            if (songObj != null) body.put("song", songObj);
                            MiyoApi.post("/post", body);
                        } catch (Throwable t) { err = friendly(t); }
                        final String fe = err;
                        ui.post(new Runnable() {
                            public void run() {
                                if (fe.length() > 0) {
                                    post.setEnabled(true);
                                    post.setText("发布");
                                    toast("发布失败：" + fe);
                                } else {
                                    d.dismiss();
                                    toast("已发到广场");
                                    tabIndex = 1;
                                    renderCurrent();
                                    reload();
                                }
                            }
                        });
                    }
                }).start();
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        plp.leftMargin = dp(8);
        bar.addView(post, plp);
        box.addView(bar, marginLp(0, 9, 0, 0));
        d.setContentView(box);
        showDialog(d, 0.92f, 0.90f);
    }

    private void buildComposerEmoji(final LinearLayout panel, final String[] set,
                                    final ImageView preview, final TextView tip) {
        panel.removeAllViews();
        LinearLayout tabs = rowLine();
        TextView miyo = pill("MIYO 表情", set[0].equals("miyo") ? ACCENT : 0x12FFFFFF,
                set[0].equals("miyo") ? 0xFF062018 : 0xCCFFFFFF,
                set[0].equals("miyo") ? 0 : 0x22FFFFFF);
        miyo.setTextSize(10);
        TextView yumi = pill("YUMI 表情", set[0].equals("yumi") ? ACCENT : 0x12FFFFFF,
                set[0].equals("yumi") ? 0xFF062018 : 0xCCFFFFFF,
                set[0].equals("yumi") ? 0 : 0x22FFFFFF);
        yumi.setTextSize(10);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(30), 1f);
        tabs.addView(miyo, tlp);
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(0, dp(30), 1f);
        tlp2.leftMargin = dp(6);
        tabs.addView(yumi, tlp2);
        panel.addView(tabs, marginLp(0, 5, 0, 5));

        List<String> names = stickerNames(set[0]);
        LinearLayout line = null;
        for (int i = 0; i < names.size(); i++) {
            if (i % 6 == 0) {
                line = rowLine();
                panel.addView(line, marginLp(0, 2, 0, 2));
            }
            final String name = names.get(i);
            LinearLayout cell = new LinearLayout(this);
            cell.setGravity(Gravity.CENTER);
            cell.setBackgroundDrawable(round(0x08FFFFFF, 0x14FFFFFF, 8));
            ImageView iv = new ImageView(this);
            Bitmap bm = sticker(name);
            if (bm != null) iv.setImageBitmap(bm);
            cell.addView(iv, new LinearLayout.LayoutParams(dp(46), dp(46)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
            lp.leftMargin = dp(2);
            lp.rightMargin = dp(2);
            line.addView(cell, lp);
            cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    composerEmojiData = name;
                    Bitmap b = sticker(name);
                    if (b != null) {
                        preview.setImageBitmap(b);
                        preview.setVisibility(View.VISIBLE);
                    }
                    tip.setText("已选择表情");
                }
            });
            // v377：未发送表情长按放大预览。
            cell.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    showStickerPreview(name);
                    return true;
                }
            });
        }
        miyo.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                set[0] = "miyo";
                buildComposerEmoji(panel, set, preview, tip);
            }
        });
        yumi.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                set[0] = "yumi";
                buildComposerEmoji(panel, set, preview, tip);
            }
        });
    }

    private void pickComposerImage() {
        try {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            startActivityForResult(Intent.createChooser(pick, "选择图片"), REQ_IMAGE);
        } catch (Throwable t) {
            toast("无法打开图片选择器");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMAGE && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            final android.net.Uri uri = data.getData();
            new Thread(new Runnable() {
                public void run() {
                    String b64 = "";
                    Bitmap bmp = null;
                    try {
                        bmp = decodeComposerImage(uri);
                        byte[] bytes = compressComposerImage(bmp);
                        if (bytes != null) {
                            b64 = "data:image/jpeg;base64,"
                                    + Base64.encodeToString(bytes, Base64.NO_WRAP);
                        }
                    } catch (Throwable ignored) { }
                    final String fb = b64;
                    final Bitmap fm = bmp;
                    ui.post(new Runnable() {
                        public void run() {
                            if (fb.length() == 0 || composerImagePreview == null) return;
                            composerImageData = fb;
                            if (fm != null) composerImagePreview.setImageBitmap(fm);
                            composerImagePreview.setVisibility(View.VISIBLE);
                        }
                    });
                }
            }).start();
        }
    }

    private Bitmap decodeComposerImage(android.net.Uri uri) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeStream(in, null, bounds);
        if (in != null) in.close();
        int sample = 1;
        while (bounds.outWidth / sample > 1440 || bounds.outHeight / sample > 1440) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        InputStream in2 = getContentResolver().openInputStream(uri);
        Bitmap raw = BitmapFactory.decodeStream(in2, null, opts);
        if (in2 != null) in2.close();
        if (raw == null) return null;
        int w = raw.getWidth(), h = raw.getHeight();
        int max = Math.max(w, h);
        if (max > 720) {
            float scale = 720f / max;
            Bitmap scaled = Bitmap.createScaledBitmap(raw, Math.max(1, Math.round(w * scale)),
                    Math.max(1, Math.round(h * scale)), true);
            if (scaled != raw) raw.recycle();
            return scaled;
        }
        return raw;
    }

    private byte[] compressComposerImage(Bitmap bmp) {
        if (bmp == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 72, out);
        return out.toByteArray();
    }

    // ---------------- 搜索用户 ----------------

    private void showUserSearch() {
        final Dialog d = baseDialog();
        LinearLayout box = card(CARD, 0x33FFFFFF);
        box.setPadding(dp(14), dp(12), dp(14), dp(10));
        LinearLayout head = rowLine();
        LinearLayout hc = column();
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hc.addView(text("搜索 MIYO 用户", 16, TEXT, true));
        hc.addView(text("按昵称、8 位 ID 或音乐偏好查找，找到后可直接私信", 10, DIM, false),
                marginLp(0, 2, 0, 0));
        head.addView(hc, hlp);
        TextView x = text("×", 22, 0xAAFFFFFF, false);
        x.setGravity(Gravity.CENTER);
        x.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        });
        head.addView(x, new LinearLayout.LayoutParams(dp(34), dp(34)));
        box.addView(head, lp());

        final EditText input = edit("输入昵称 / ID / 偏好，例如「民谣」");
        input.setSingleLine(true);
        LinearLayout searchRow = rowLine();
        searchRow.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView go = pill("搜索", ACCENT, 0xFF062018, 0);
        go.setTextSize(12);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(58), dp(34));
        glp.leftMargin = dp(7);
        searchRow.addView(go, glp);
        box.addView(searchRow, marginLp(0, 9, 0, 7));

        final LinearLayout results = column();
        results.setPadding(dp(0), dp(0), dp(0), dp(0));
        final ScrollView rv = scroll();
        rv.addView(results);
        box.addView(rv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240)));
        results.addView(text("输入关键词开始搜索。", 11, DIM, false));

        final Runnable doSearch = new Runnable() {
            public void run() {
                String q = input.getText().toString().trim();
                results.removeAllViews();
                if (q.length() == 0) {
                    results.addView(text("输入关键词开始搜索。", 11, DIM, false));
                    return;
                }
                List<JSONObject> hits = searchProfiles(q);
                if (hits.size() == 0) {
                    results.addView(emptyCard("没有找到匹配用户。\n换个昵称、ID 或偏好试试。"));
                    return;
                }
                results.addView(text("找到 " + hits.size() + " 位用户", 11, DIM, false),
                        marginLp(0, 0, 0, 5));
                for (int i = 0; i < hits.size(); i++) {
                    results.addView(searchResultRow(hits.get(i), d), marginLp(0, 0, 0, 6));
                }
            }
        };
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doSearch.run(); }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                doSearch.run();
                return true;
            }
        });

        d.setContentView(box);
        showDialog(d, 0.94f, 0.78f);
    }

    private List<JSONObject> searchProfiles(String q) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        if (q == null || q.length() == 0) return out;
        String ql = q.toLowerCase();
        // 先放昵称/ID 精确命中，再放偏好、简介里的包含命中，避免搜 ID 时被同名用户压到后面。
        for (int pass = 0; pass < 2 && out.size() < 30; pass++) {
            for (int i = 0; i < profiles.size() && out.size() < 30; i++) {
                JSONObject p = profiles.get(i);
                String id = p.optString("id", "");
                if (id.length() == 0 || id.equals(uid) || out.contains(p)) continue;
                String nick = p.optString("nick", "");
                String bio = p.optString("bio", "");
                String hitText = nick + " " + id + " " + bio + " " + prefsLine(p);
                if (pass == 0) {
                    if (!nick.toLowerCase().equals(ql) && !id.toLowerCase().equals(ql)) continue;
                } else {
                    if (!hitText.toLowerCase().contains(ql)) continue;
                }
                out.add(p);
            }
        }
        return out;
    }

    private View searchResultRow(final JSONObject p, final Dialog parent) {
        String id = p.optString("id", "");
        String n = p.optString("nick", "音乐好友");
        LinearLayout box = card(CARD2, 0x22FFFFFF);
        box.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout row = rowLine();
        row.addView(avatar(n, 38));
        LinearLayout info = column();
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(9);
        info.addView(text(n, 13, TEXT, true));
        info.addView(text("ID " + id + " · " + prefsLine(p), 10, DIM, false),
                marginLp(0, 2, 0, 0));
        row.addView(info, ilp);
        TextView chat = pill("私信", 0x1A35E0B0, ACCENT, 0x4435E0B0);
        chat.setTextSize(10);
        chat.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                parent.dismiss();
                showChat(p);
            }
        });
        row.addView(chat, new LinearLayout.LayoutParams(dp(54), dp(30)));
        if (!isFriend(id)) {
            TextView add = pill("加好友", 0x12FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
            add.setTextSize(10);
            add.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { friendRequest(p); }
            });
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(62), dp(30));
            alp.leftMargin = dp(5);
            row.addView(add, alp);
        }
        box.addView(row, lp());
        return box;
    }

    // ---------------- 私信 ----------------

    private void renderMessages() {
        ScrollView sv = scroll();
        LinearLayout col = column();
        sv.addView(col);
        addPage(sv);

        if (loadError.length() > 0) col.addView(noteCard("私信加载失败：" + loadError), lp());

        int unreadTotal = 0;
        for (int i = 0; i < conversations.size(); i++) {
            unreadTotal += conversations.get(i).optInt("unread", 0);
        }
        LinearLayout titleRow = rowLine();
        titleRow.addView(text("私信", 14, TEXT, true));
        if (unreadTotal > 0) {
            TextView dot = text(String.valueOf(unreadTotal > 99 ? "99+" : unreadTotal),
                    10, 0xFF062018, true);
            dot.setGravity(Gravity.CENTER);
            dot.setPadding(dp(7), 0, dp(7), 0);
            dot.setBackgroundDrawable(round(ACCENT2, 0, 9));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(19));
            dlp.leftMargin = dp(7);
            titleRow.addView(dot, dlp);
        }
        col.addView(titleRow, marginLp(0, 0, 0, 6));

        // v364：私信列表 = 官方账号 + 所有已有会话 + 好友兜底；每个用户至少会出现官方会话。
        List<JSONObject> display = new ArrayList<JSONObject>();
        display.addAll(conversations);
        for (int i = 0; i < friends.size(); i++) {
            JSONObject f = friends.get(i);
            String peer = f.optString("peer", "");
            if (peer.length() == 0 || hasConversation(peer)) continue;
            display.add(syntheticConversation(f));
        }
        if (display.size() == 0) {
            col.addView(emptyCard("私信列表还在准备。\n官方账号会主动给你发一条欢迎私信。"));
        } else {
            for (int i = 0; i < display.size(); i++) {
                col.addView(conversationCard(display.get(i)), marginLp(0, 0, 0, 7));
            }
        }

        if (requests.size() > 0) {
            col.addView(text("好友申请", 13, ACCENT, true), marginLp(0, 12, 0, 6));
            for (int i = 0; i < requests.size(); i++) {
                col.addView(requestCard(requests.get(i)), marginLp(0, 0, 0, 7));
            }
        }
    }

    private boolean hasConversation(String peer) {
        for (int i = 0; i < conversations.size(); i++) {
            if (peer.equals(conversations.get(i).optString("peer", ""))) return true;
        }
        return false;
    }

    private void markConversationLocalRead(String peer) {
        for (int i = 0; i < conversations.size(); i++) {
            JSONObject c = conversations.get(i);
            if (peer.equals(c.optString("peer", ""))) {
                try { c.put("unread", 0); } catch (Throwable ignored) { }
                return;
            }
        }
    }

    /** 发消息后立刻更新左栏会话预览，不必等整个 bootstrap 重拉。 */
    private void updateConversationLocal(String peer, String peerNick, String lastText, long ts) {
        if (peer == null || peer.length() == 0) return;
        for (int i = 0; i < conversations.size(); i++) {
            JSONObject c = conversations.get(i);
            if (peer.equals(c.optString("peer", ""))) {
                try {
                    c.put("nick", peerNick);
                    c.put("lastText", lastText);
                    c.put("lastTs", ts);
                    c.put("unread", 0);
                } catch (Throwable ignored) { }
                return;
            }
        }
        try {
            JSONObject c = new JSONObject();
            c.put("peer", peer);
            c.put("nick", peerNick);
            c.put("avatar", "");
            c.put("lastText", lastText);
            c.put("lastTs", ts);
            c.put("unread", 0);
            c.put("official", false);
            conversations.add(0, c);
        } catch (Throwable ignored) { }
    }

    private String nickOf(String id) {
        JSONObject p = findProfile(id);
        if (p != null) {
            String n = p.optString("nick", "");
            if (n.length() > 0) return n;
        }
        for (int i = 0; i < friends.size(); i++) {
            String n = friends.get(i).optString("nick", "");
            if (id != null && id.equals(friends.get(i).optString("peer", "")) && n.length() > 0) return n;
        }
        for (int i = 0; i < conversations.size(); i++) {
            String n = conversations.get(i).optString("nick", "");
            if (id != null && id.equals(conversations.get(i).optString("peer", "")) && n.length() > 0) return n;
        }
        return id == null || id.length() == 0 ? "音乐好友" : id;
    }

    private JSONObject syntheticConversation(JSONObject friend) {
        try {
            JSONObject c = new JSONObject();
            String peer = friend.optString("peer", "");
            c.put("peer", peer);
            c.put("nick", friend.optString("nick", peer));
            c.put("avatar", "");
            c.put("lastText", "");
            c.put("lastTs", 0);
            c.put("unread", 0);
            c.put("official", "miyo_official".equals(peer));
            return c;
        } catch (Throwable t) { return friend; }
    }

    private View conversationCard(final JSONObject c) {
        final String peer = c.optString("peer", "");
        if (peer.length() == 0) return new LinearLayout(this);
        JSONObject p = findProfile(peer);
        String n = p != null ? p.optString("nick", "") : c.optString("nick", peer);
        if (n.length() == 0) n = peer;
        final String peerName = n;
        final JSONObject profile = p != null ? p : c;
        final int unread = c.optInt("unread", 0);
        boolean official = c.optBoolean("official", false) || "miyo_official".equals(peer);

        LinearLayout box = card(CARD, 0x1AFFFFFF);
        LinearLayout row = rowLine();
        row.addView(avatar(n, 38));
        LinearLayout info = column();
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(10);
        LinearLayout nameRow = rowLine();
        nameRow.addView(text(n, 13, TEXT, true));
        if (official) {
            TextView badge = pill("官方", 0x2235E0B0, ACCENT, 0x4435E0B0);
            badge.setTextSize(9);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(42), dp(20));
            blp.leftMargin = dp(6);
            nameRow.addView(badge, blp);
        }
        info.addView(nameRow);
        String last = c.optString("lastText", "");
        if (last.length() == 0) last = "点开开始聊天";
        if (last.length() > 28) last = last.substring(0, 28) + "…";
        info.addView(text(last, 10, DIM, false), marginLp(0, 2, 0, 0));
        row.addView(info, ilp);

        if (unread > 0) {
            TextView dot = text(unread > 9 ? "9+" : String.valueOf(unread), 9,
                    0xFFFFFFFF, true);
            dot.setGravity(Gravity.CENTER);
            dot.setBackgroundDrawable(round(ACCENT2, 0, 9));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(20), dp(20));
            dlp.rightMargin = dp(6);
            row.addView(dot, dlp);
        }
        TextView mark = pill(unread > 0 ? "已读" : "未读", 0x12FFFFFF,
                0xCCFFFFFF, 0x22FFFFFF);
        mark.setTextSize(9);
        mark.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                markConversation(peer, unread > 0 ? "read" : "unread", true);
            }
        });
        row.addView(mark, new LinearLayout.LayoutParams(dp(48), dp(28)));
        TextView open = pill("打开", 0x1A35E0B0, ACCENT, 0x4435E0B0);
        open.setTextSize(9);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(dp(48), dp(28));
        olp.leftMargin = dp(5);
        row.addView(open, olp);
        open.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showChat(profile); }
        });
        box.addView(row, lp());
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showChat(profile); }
        });
        return box;
    }

    private View requestCard(final JSONObject req) {
        final String peer = req.optString("from", req.optString("uid", ""));
        String n = req.optString("nick", "");
        JSONObject p = findProfile(peer);
        if (p != null && p.optString("nick", "").length() > 0) n = p.optString("nick", "");
        if (n.length() == 0) n = peer;
        LinearLayout box = card(CARD2, 0x2235E0B0);
        LinearLayout row = rowLine();
        row.addView(avatar(n, 34));
        LinearLayout info = column();
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(9);
        info.addView(text(n + " 想加你为好友", 12, TEXT, true));
        info.addView(text(prefsLine(p), 10, DIM, false));
        row.addView(info, ilp);
        TextView ok = pill("同意", 0x1A35E0B0, ACCENT, 0x4435E0B0);
        ok.setTextSize(10);
        ok.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { friendAction("accept", peer); }
        });
        row.addView(ok, new LinearLayout.LayoutParams(dp(54), dp(30)));
        TextView no = pill("忽略", 0x10FFFFFF, 0x88FFFFFF, 0x22FFFFFF);
        no.setTextSize(10);
        no.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { friendAction("reject", peer); }
        });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(54), dp(30));
        nlp.leftMargin = dp(5);
        row.addView(no, nlp);
        box.addView(row, lp());
        return box;
    }

    // ---------------- 好友 ----------------

    private void renderFriends() {
        ScrollView sv = scroll();
        LinearLayout col = column();
        sv.addView(col);
        addPage(sv);
        col.addView(text("好友申请", 13, ACCENT, true), marginLp(0, 0, 0, 6));
        if (requests.size() == 0) col.addView(emptyCard("暂时没有新的好友申请。"));
        for (int i = 0; i < requests.size(); i++) {
            col.addView(requestCard(requests.get(i)), marginLp(0, 0, 0, 7));
        }
        col.addView(text("可能认识的人", 13, TEXT, true), marginLp(0, 10, 0, 6));
        if (profiles.size() == 0) {
            col.addView(emptyCard("还没有公开资料。\n先在「发现」编辑自己的名片。"));
            return;
        }
        int shown = 0;
        for (int i = 0; i < profiles.size(); i++) {
            JSONObject p = profiles.get(i);
            String id = p.optString("id", "");
            if (id.length() == 0 || id.equals(uid) || id.equals("miyo_official")) continue;
            shown++;
            col.addView(profileCard(p), marginLp(0, 0, 0, 8));
        }
        if (shown == 0) col.addView(emptyCard("还没有其他用户，等同好加入。"));
    }

    private View profileCard(final JSONObject p) {
        String id = p.optString("id", "");
        String n = p.optString("nick", "音乐好友");
        LinearLayout box = card(CARD, 0x1AFFFFFF);
        LinearLayout row = rowLine();
        row.addView(avatar(n, 38));
        LinearLayout info = column();
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(10);
        info.addView(text(n, 13, TEXT, true));
        info.addView(text(prefsLine(p), 10, DIM, false));
        row.addView(info, ilp);
        if (isFriend(id)) {
            TextView chat = pill("私信", 0x1A35E0B0, ACCENT, 0x4435E0B0);
            chat.setTextSize(10);
            chat.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showChat(p); }
            });
            row.addView(chat, new LinearLayout.LayoutParams(dp(54), dp(30)));
            TextView done = pill("已好友", 0x10FFFFFF, 0x77FFFFFF, 0x22FFFFFF);
            done.setTextSize(10);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(58), dp(30));
            dlp.leftMargin = dp(5);
            row.addView(done, dlp);
        } else {
            TextView add = pill("加好友", 0x16FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
            add.setTextSize(10);
            add.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { friendRequest(p); }
            });
            row.addView(add, new LinearLayout.LayoutParams(dp(62), dp(30)));
        }
        box.addView(row, lp());
        String bio = p.optString("bio", "");
        if (bio.length() > 0) box.addView(text(bio, 11, 0x99FFFFFF, false),
                marginLp(0, 8, 0, 0));
        return box;
    }

    private boolean isFriend(String id) {
        if (id == null) return false;
        for (int i = 0; i < friends.size(); i++) {
            if (id.equals(friends.get(i).optString("peer", ""))) return true;
        }
        return false;
    }

    private void friendRequest(JSONObject peer) {
        String peerId = peer.optString("id", "");
        if (peerId.length() == 0 || peerId.equals(uid)) { toast("不能加自己"); return; }
        if (isFriend(peerId)) { toast("已经是好友了"); return; }
        friendAction("request", peerId);
    }

    private void friendAction(final String action, final String peer) {
        if (peer == null || peer.length() == 0) return;
        new Thread(new Runnable() {
            public void run() {
                String err = "";
                try {
                    JSONObject b = new JSONObject();
                    b.put("action", action);
                    b.put("uid", uid);
                    b.put("peer", peer);
                    b.put("nick", nick);
                    b.put("avatar", "");
                    MiyoApi.post("/friend", b);
                } catch (Throwable t) { err = friendly(t); }
                final String fe = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (fe.length() > 0) toast("操作失败：" + fe);
                        else {
                            String peerName = nickOf(peer);
                            if ("request".equals(action) && isClientBot(peer)) {
                                // v377：机器人只用对应昵称，不出现“机器人”字样。
                                toast("「" + peerName + "」已通过好友申请");
                                sendBotWelcome(peer, peerName, true);
                            } else {
                                toast("accept".equals(action) ? "已加为好友"
                                        : ("request".equals(action) ? "好友申请已发送" : "已处理"));
                                reload();
                            }
                        }
                    }
                });
            }
        }).start();
    }

    private void markConversation(final String peer, final String action, final boolean refresh) {
        if (peer == null || peer.length() == 0) return;
        new Thread(new Runnable() {
            public void run() {
                String err = "";
                try {
                    JSONObject b = new JSONObject();
                    b.put("uid", uid);
                    b.put("peer", peer);
                    b.put("action", action);
                    MiyoApi.post("/conversation", b);
                } catch (Throwable t) { err = friendly(t); }
                final String fe = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (fe.length() > 0) toast("标记失败：" + fe);
                        else if (refresh) reload();
                    }
                });
            }
        }).start();
    }

    // ---------------- 私信窗口 ----------------

    private void showChat(final JSONObject peer) {
        final String peerId = peer.optString("id", peer.optString("peer", ""));
        final String peerNick = peer.optString("nick", "音乐好友");
        if (peerId.length() > 0) {
            // v377：已读只在后台标记，不再因此重拉整个 MIYO（这是私信打开慢的主因）。
            markConversation(peerId, "read", false);
            markConversationLocalRead(peerId);
        }
        final Dialog d = baseDialog();
        LinearLayout box = card(CARD, 0x33FFFFFF);
        box.setPadding(dp(14), dp(12), dp(14), dp(10));
        LinearLayout head = rowLine();
        head.addView(avatar(peerNick, 38));
        LinearLayout hc = column();
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.leftMargin = dp(9);
        hc.addView(text("和 " + peerNick + " 私信", 15, TEXT, true));
        hc.addView(text(prefsLine(peer), 10, DIM, false));
        head.addView(hc, hlp);
        TextView x = text("×", 22, 0xAAFFFFFF, false);
        x.setGravity(Gravity.CENTER);
        x.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        });
        head.addView(x, new LinearLayout.LayoutParams(dp(34), dp(34)));
        box.addView(head, lp());

        final LinearLayout list = column();
        final ScrollView sv = scroll();
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final EditText input = edit("说点什么…");
        input.setSingleLine(false);
        input.setMaxLines(3);
        LinearLayout sendRow = rowLine();
        TextView emoji = pill("表情", 0x14FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        emoji.setTextSize(11);
        sendRow.addView(emoji, new LinearLayout.LayoutParams(dp(54), dp(38)));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        ilp.leftMargin = dp(7);
        sendRow.addView(input, ilp);
        TextView send = pill("发送", ACCENT, 0xFF062018, 0);
        send.setTextSize(12);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(62), dp(40));
        slp.leftMargin = dp(7);
        sendRow.addView(send, slp);
        box.addView(sendRow, marginLp(0, 8, 0, 0));

        final LinearLayout stickerPanel = column();
        stickerPanel.setVisibility(View.GONE);
        box.addView(stickerPanel, lp());

        final String[] set = {"miyo"};
        final long[] lastTs = new long[]{0L};
        emoji.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (stickerPanel.getVisibility() == View.GONE) {
                    stickerPanel.setVisibility(View.VISIBLE);
                    buildStickerPanel(stickerPanel, set, peerId, sv, list, lastTs);
                } else {
                    stickerPanel.setVisibility(View.GONE);
                }
            }
        });

        final Runnable load = new Runnable() {
            public void run() {
                list.removeAllViews();
                // v377：先读本地聊天缓存，打开私信不再先看“正在加载”。
                final List<JSONObject> cached = readChatCache(peerId);
                if (cached != null && cached.size() > 0) {
                    for (int i = 0; i < cached.size(); i++) {
                        JSONObject m = cached.get(i);
                        list.addView(messageBubble(m), marginLp(0, 4, 0, 4));
                        lastTs[0] = Math.max(lastTs[0], m.optLong("ts", 0));
                    }
                    scrollBottom(sv);
                } else {
                    list.addView(text("正在加载私信…", 11, 0x77FFFFFF, false),
                            marginLp(0, 12, 0, 12));
                }
                new Thread(new Runnable() {
                    public void run() {
                        List<JSONObject> rows = null;
                        String err = "";
                        try { rows = MiyoApi.messages(uid, peerId); }
                        catch (Throwable t) { err = friendly(t); }
                        final List<JSONObject> fr = rows;
                        final String fe = err;
                        ui.post(new Runnable() {
                            public void run() {
                                if (destroyed) return;
                                if (fr == null) {
                                    if (cached == null || cached.size() == 0) {
                                        list.removeAllViews();
                                        list.addView(text("加载失败：" + fe, 11, 0x99FFFFFF, false));
                                    }
                                    return;
                                }
                                saveChatCache(peerId, fr);
                                list.removeAllViews();
                                lastTs[0] = 0L;
                                for (int i = 0; i < fr.size(); i++) {
                                    JSONObject m = fr.get(i);
                                    list.addView(messageBubble(m), marginLp(0, 4, 0, 4));
                                    lastTs[0] = Math.max(lastTs[0], m.optLong("ts", 0));
                                }
                                if (fr.size() == 0) {
                                    list.addView(text("还没有聊天。打个招呼吧。",
                                            11, 0x77FFFFFF, false), marginLp(0, 10, 0, 10));
                                }
                                scrollBottom(sv);
                                if (fr.size() == 0 && isClientBot(peerId)) {
                                    // 已经加过好友但没有聊天：补一句这个角色的开场白。
                                    sendBotWelcome(peerId, peerNick, false, list, sv, lastTs);
                                }
                            }
                        });
                    }
                }).start();
            }
        };
        load.run();

        View.OnClickListener doSend = new View.OnClickListener() {
            public void onClick(View v) {
                final String txt = input.getText().toString().trim();
                if (txt.length() == 0) { toast("先写一句"); return; }
                input.setText("");
                sendChatMessage(peerId, peerNick, txt, "", list, sv, lastTs, input);
            }
        };
        send.setOnClickListener(doSend);
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface dialog) {
                // 只重画本地会话列表，不重拉云端。
                renderCurrent();
            }
        });
        d.setContentView(box);
        showDialog(d, 0.94f, 0.82f);
    }

    private View messageBubble(JSONObject m) {
        boolean mine = uid.equals(m.optString("from", ""));
        boolean pending = m.optBoolean("_pending", false);
        String emoji = m.optString("emoji", "");
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(mine ? Gravity.RIGHT : Gravity.LEFT);
        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(dp(11), dp(8), dp(11), dp(8));
        bubble.setBackgroundDrawable(round(mine ? 0xFF1F4A3C : 0xFF1A2630,
                mine ? 0x4435E0B0 : 0x22FFFFFF, 10));
        if (pending) bubble.setAlpha(0.62f);
        if (emoji.length() > 0) {
            ImageView iv = new ImageView(this);
            Bitmap bm = sticker(emoji);
            if (bm != null) iv.setImageBitmap(bm);
            else iv.setVisibility(View.GONE);
            final String stickerName = emoji;
            iv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showStickerPreview(stickerName); }
            });
            bubble.addView(iv, new LinearLayout.LayoutParams(dp(76), dp(76)));
        } else {
            bubble.addView(text(m.optString("text", ""), 12, 0xF2FFFFFF, false));
        }
        if (pending) {
            bubble.addView(text("发送中…", 9, 0x77FFFFFF, false), marginLp(0, 3, 0, 0));
        }
        wrap.addView(bubble, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    /** v377：已发送表情点开看大图；未发送表情用长按预览。 */
    private void showStickerPreview(String name) {
        Bitmap bm = sticker(name);
        if (bm == null) return;
        final Dialog d = baseDialog();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xCC000000);
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageBitmap(bm);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        ilp.leftMargin = dp(12);
        ilp.rightMargin = dp(12);
        ilp.topMargin = dp(18);
        ilp.bottomMargin = dp(18);
        root.addView(iv, ilp);
        TextView close = text("×", 22, 0xFFFFFFFF, false);
        close.setGravity(Gravity.CENTER);
        close.setBackgroundDrawable(round(0x55000000, 0x33FFFFFF, 18));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        });
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(36), dp(36));
        clp.gravity = Gravity.RIGHT | Gravity.TOP;
        clp.topMargin = dp(6);
        clp.rightMargin = dp(8);
        root.addView(close, clp);
        root.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        });
        d.setContentView(root);
        showDialog(d, 0.78f, 0.72f);
    }

    /** v377：消息先上屏，再走网络；私信和表情不再等请求回包才出现。 */
    private void sendChatMessage(final String peerId, final String peerNick,
                                 final String text, final String emoji,
                                 final LinearLayout list, final ScrollView sv,
                                 final long[] lastTs, final EditText restoreInput) {
        final JSONObject local = localMessage(peerId, text, emoji);
        final View localView = messageBubble(local);
        list.addView(localView, marginLp(0, 4, 0, 4));
        scrollBottom(sv);

        new Thread(new Runnable() {
            public void run() {
                JSONObject rec = null;
                String err = "";
                try {
                    JSONObject b = new JSONObject();
                    b.put("from", uid);
                    b.put("to", peerId);
                    b.put("text", text == null ? "" : text);
                    b.put("emoji", emoji == null ? "" : emoji);
                    b.put("nick", nick);
                    b.put("avatar", "");
                    String raw = MiyoApi.post("/message", b);
                    rec = new JSONObject(raw).optJSONObject("message");
                } catch (Throwable t) { err = friendly(t); }

                JSONObject botRec = null;
                if (err.length() == 0 && isClientBot(peerId)) {
                    botRec = postBotReply(peerId, peerNick, text, emoji);
                }
                final JSONObject fRec = rec;
                final JSONObject fBot = botRec;
                final String fe = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (destroyed) return;
                        list.removeView(localView);
                        if (fRec != null) {
                            list.addView(messageBubble(fRec), marginLp(0, 4, 0, 4));
                            lastTs[0] = Math.max(lastTs[0], fRec.optLong("ts", 0));
                            updateConversationLocal(peerId, peerNick,
                                    text.length() > 0 ? text : "[表情]", fRec.optLong("ts", 0));
                        } else if (fe.length() == 0) {
                            try { local.put("_pending", false); } catch (Throwable ignored) { }
                            list.addView(messageBubble(local), marginLp(0, 4, 0, 4));
                        }
                        if (fBot != null) {
                            list.addView(messageBubble(fBot), marginLp(0, 4, 0, 4));
                            lastTs[0] = Math.max(lastTs[0], fBot.optLong("ts", 0));
                            updateConversationLocal(peerId, fBot.optString("nick", peerNick),
                                    fBot.optString("text", "[表情]"), fBot.optLong("ts", 0));
                        }
                        scrollBottom(sv);
                        if (fe.length() > 0) {
                            toast(emoji.length() > 0 ? "表情发送失败：" + fe : "发送失败：" + fe);
                            if (restoreInput != null && text.length() > 0
                                    && restoreInput.getText().toString().trim().length() == 0) {
                                restoreInput.setText(text);
                            }
                        } else if ("miyo_official".equals(peerId)) {
                            // 官方自动回复由服务端生成，轻量补拉一次新消息。
                            final long since = fRec == null ? lastTs[0] : fRec.optLong("ts", lastTs[0]);
                            ui.postDelayed(new Runnable() {
                                public void run() { pollNew(peerId, since, list, sv, lastTs); }
                            }, 500);
                        }
                    }
                });
            }
        }).start();
    }

    private JSONObject localMessage(String peerId, String text, String emoji) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", "local-" + System.nanoTime());
            o.put("from", uid);
            o.put("to", peerId);
            o.put("text", text == null ? "" : text);
            o.put("emoji", emoji == null ? "" : emoji);
            o.put("ts", System.currentTimeMillis());
            o.put("_pending", true);
        } catch (Throwable ignored) { }
        return o;
    }

    private void scrollBottom(final ScrollView sv) {
        if (sv == null) return;
        sv.post(new Runnable() {
            public void run() { sv.fullScroll(View.FOCUS_DOWN); }
        });
    }

    /** 官方回复等“服务端后补消息”只拉新增，不再整段重载。 */
    private void pollNew(final String peerId, final long since,
                         final LinearLayout list, final ScrollView sv, final long[] lastTs) {
        new Thread(new Runnable() {
            public void run() {
                List<JSONObject> rows = null;
                try { rows = MiyoApi.messagesSince(uid, peerId, since); }
                catch (Throwable ignored) { }
                final List<JSONObject> fr = rows;
                ui.post(new Runnable() {
                    public void run() {
                        if (fr == null || destroyed) return;
                        boolean added = false;
                        for (int i = 0; i < fr.size(); i++) {
                            JSONObject m = fr.get(i);
                            long ts = m.optLong("ts", 0);
                            if (ts <= lastTs[0]) continue;
                            list.addView(messageBubble(m), marginLp(0, 4, 0, 4));
                            lastTs[0] = Math.max(lastTs[0], ts);
                            added = true;
                            updateConversationLocal(peerId, m.optString("nick", "音乐好友"),
                                    m.optString("text", "[表情]"), ts);
                        }
                        if (added) scrollBottom(sv);
                    }
                });
            }
        }).start();
    }

    private boolean isClientBot(String peerId) {
        if (peerId == null) return false;
        for (int i = 0; i < BOT_COUNT; i++) {
            if (peerId.equals(localBotId(i))) return true;
        }
        return false;
    }

    /** 机器人只用昵称出场，不出现“机器人”字样。 */
    private String botWelcome(String peerId, String peerNick) {
        String n = peerNick == null || peerNick.length() == 0 ? "你的音乐同好" : peerNick;
        if (n.indexOf("晚风") >= 0) return "晚上好呀，我是" + n + "。今天循环的是哪首歌？";
        if (n.indexOf("海边") >= 0) return "嗨，我是" + n + "。路上有没有听到一首想循环的歌？";
        if (n.indexOf("旧磁") >= 0) return "你来啦，我是" + n + "。最近有没有翻出一首老歌？";
        if (n.indexOf("电音") >= 0) return "低音一响我就醒了，我是" + n + "。你平时听电子多吗？";
        if (n.indexOf("民谣") >= 0) return "很高兴认识你，我是" + n + "。最近在听哪首民谣？";
        if (n.indexOf("爵士") >= 0) return "不急，慢慢说，我是" + n + "。今天想听一首长的还是短的？";
        if (n.indexOf("星野") >= 0) return "你好呀，我是" + n + "。夏天和动画歌我都喜欢，你呢？";
        if (n.indexOf("小满") >= 0) return "嗨，我是" + n + "。最近有没有一首歌的前奏让你停了一下？";
        if (n.indexOf("白噪") >= 0) return "你好，我是" + n + "，正在听雨声。你平时会听纯音乐吗？";
        if (n.indexOf("午后") >= 0) return "下午好，我是" + n + "。最近在循环什么歌？";
        return "嗨，我是" + n + "。最近在听什么歌？";
    }

    private String[] botReply(String peerId, String peerNick, String text, String emoji) {
        String t = text == null ? "" : text.trim();
        String n = peerNick == null ? "" : peerNick;
        if (emoji != null && emoji.length() > 0) {
            return new String[]{"", pickBotEmoji(peerId + t)};
        }
        if (t.indexOf("表情") >= 0) return new String[]{"", pickBotEmoji(peerId + t)};
        if (t.indexOf("你好") >= 0 || t.indexOf("嗨") >= 0 || t.indexOf("在吗") >= 0
                || t.toLowerCase().indexOf("hello") >= 0 || t.toLowerCase().indexOf("hi") >= 0) {
            return new String[]{"在的，我刚在听歌。今天心情怎么样？", ""};
        }
        if (t.indexOf("晚安") >= 0 || t.indexOf("睡") >= 0) {
            return new String[]{"晚安，给你留一首慢歌，明天见。", ""};
        }
        if (t.indexOf("谢谢") >= 0 || t.indexOf("感谢") >= 0) {
            return new String[]{"不客气，遇到同好很开心。", ""};
        }
        if (t.indexOf("歌") >= 0 || t.indexOf("听") >= 0 || t.indexOf("音乐") >= 0
                || t.indexOf("循环") >= 0 || t.indexOf("喜欢") >= 0) {
            if (n.indexOf("电音") >= 0) return new String[]{"电子的话，我喜欢鼓点一进来就把房间点亮的那种。你最近循环哪首？", ""};
            if (n.indexOf("爵士") >= 0) return new String[]{"爵士适合把时间拉长一点。你更喜欢慢歌还是现场？", ""};
            if (n.indexOf("白噪") >= 0) return new String[]{"纯音乐和雨声都很适合当背景。你会边写东西边听吗？", ""};
            return new String[]{"这首歌我也喜欢，副歌一响就舍不得切。你最喜欢哪一句？", ""};
        }
        if (n.indexOf("晚风") >= 0) return new String[]{"今天夜里适合听慢歌。你那边天气怎么样？", ""};
        if (n.indexOf("海边") >= 0) return new String[]{"我最近在听公路歌。你有想去的海边吗？", ""};
        if (n.indexOf("旧磁带") >= 0) return new String[]{"老歌要慢慢听。你最近翻出哪首？", ""};
        if (n.indexOf("星野") >= 0) return new String[]{"夏天、烟花、动画歌，你最喜欢哪个夏天？", ""};
        if (n.indexOf("小满") >= 0) return new String[]{"我在收集好听的前奏。你最近被哪首前奏抓住过？", ""};
        if (n.indexOf("午后") >= 0) return new String[]{"阳光好的时候适合弹一会儿吉他。你会弹琴吗？", ""};
        return new String[]{"我在听。你慢慢说，今天想聊音乐还是随便聊聊？", ""};
    }

    private String pickBotEmoji(String seed) {
        int h = Math.abs((seed == null ? "yumi" : seed).hashCode());
        if ((h % 3) == 0) {
            int y = h % 9 + 1;
            return "yumi_" + (y < 10 ? "0" + y : String.valueOf(y)) + ".png";
        }
        int m = h % 12 + 1;
        return "miyo_" + (m < 10 ? "0" + m : String.valueOf(m)) + ".png";
    }

    private JSONObject postBotReply(String peerId, String peerNick, String text, String emoji) {
        try {
            String[] reply = botReply(peerId, peerNick, text, emoji);
            if (reply == null || (reply[0].length() == 0 && reply[1].length() == 0)) return null;
            JSONObject b = new JSONObject();
            b.put("from", peerId);
            b.put("to", uid);
            b.put("text", reply[0]);
            b.put("emoji", reply[1]);
            b.put("nick", peerNick == null ? "音乐好友" : peerNick);
            b.put("avatar", "");
            String raw = MiyoApi.post("/message", b);
            return new JSONObject(raw).optJSONObject("message");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void sendBotWelcome(final String peerId, final String peerNick, final boolean refresh) {
        sendBotWelcome(peerId, peerNick, refresh, null, null, null);
    }

    private void sendBotWelcome(final String peerId, final String peerNick, final boolean refresh,
                                final LinearLayout list, final ScrollView sv, final long[] lastTs) {
        if (!isClientBot(peerId)) return;
        if (miyoUi != null && miyoUi.getBoolean("bot_hello_" + uid + "_" + peerId, false)) {
            if (refresh) reload();
            return;
        }
        if (miyoUi != null) {
            miyoUi.edit().putBoolean("bot_hello_" + uid + "_" + peerId, true).apply();
        }
        final String hello = botWelcome(peerId, peerNick);
        new Thread(new Runnable() {
            public void run() {
                String err = "";
                JSONObject rec = null;
                try {
                    JSONObject b = new JSONObject();
                    b.put("from", peerId);
                    b.put("to", uid);
                    b.put("text", hello);
                    b.put("emoji", "");
                    b.put("nick", peerNick == null ? "音乐好友" : peerNick);
                    b.put("avatar", "");
                    String raw = MiyoApi.post("/message", b);
                    rec = new JSONObject(raw).optJSONObject("message");
                } catch (Throwable t) { err = friendly(t); }
                final String fe = err;
                final JSONObject fRec = rec;
                ui.post(new Runnable() {
                    public void run() {
                        if (fe.length() > 0) {
                            if (miyoUi != null) {
                                miyoUi.edit().putBoolean("bot_hello_" + uid + "_" + peerId, false).apply();
                            }
                            toast("打招呼失败：" + fe);
                        } else {
                            updateConversationLocal(peerId, peerNick, hello,
                                    fRec == null ? System.currentTimeMillis() : fRec.optLong("ts", 0));
                            if (list != null && sv != null && lastTs != null) {
                                if (fRec != null) {
                                    list.addView(messageBubble(fRec), marginLp(0, 4, 0, 4));
                                    lastTs[0] = Math.max(lastTs[0], fRec.optLong("ts", 0));
                                }
                                scrollBottom(sv);
                            }
                            if (refresh) reload();
                            else if (list == null) renderCurrent();
                        }
                    }
                });
            }
        }).start();
    }

    // ---------------- 表情包 ----------------

    private void buildStickerPanel(final LinearLayout panel, final String[] set,
                                   final String peerId, final ScrollView sv,
                                   final LinearLayout list, final long[] lastTs) {
        panel.removeAllViews();
        LinearLayout tabs = rowLine();
        TextView miyo = pill("MIYO 表情", set[0].equals("miyo") ? ACCENT : 0x12FFFFFF,
                set[0].equals("miyo") ? 0xFF062018 : 0xCCFFFFFF,
                set[0].equals("miyo") ? 0 : 0x22FFFFFF);
        miyo.setTextSize(10);
        TextView yumi = pill("YUMI 表情", set[0].equals("yumi") ? ACCENT : 0x12FFFFFF,
                set[0].equals("yumi") ? 0xFF062018 : 0xCCFFFFFF,
                set[0].equals("yumi") ? 0 : 0x22FFFFFF);
        yumi.setTextSize(10);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(30), 1f);
        tabs.addView(miyo, tlp);
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(0, dp(30), 1f);
        tlp2.leftMargin = dp(6);
        tabs.addView(yumi, tlp2);
        panel.addView(tabs, marginLp(0, 5, 0, 5));

        final LinearLayout grid = column();
        panel.addView(grid, lp());
        final Runnable draw = new Runnable() {
            public void run() {
                grid.removeAllViews();
                List<String> names = stickerNames(set[0]);
                if (names.size() == 0) {
                    grid.addView(text("表情资源正在准备中，先用文字打招呼吧。", 10,
                            0x77FFFFFF, false), marginLp(0, 4, 0, 4));
                    return;
                }
                LinearLayout line = null;
                for (int i = 0; i < names.size(); i++) {
                    if (i % 4 == 0) {
                        line = rowLine();
                        grid.addView(line, marginLp(0, 2, 0, 2));
                    }
                    final String name = names.get(i);
                    LinearLayout cell = new LinearLayout(MiyoActivity.this);
                    cell.setGravity(Gravity.CENTER);
                    cell.setBackgroundDrawable(round(0x08FFFFFF, 0x14FFFFFF, 8));
                    ImageView iv = new ImageView(MiyoActivity.this);
                    Bitmap bm = sticker(name);
                    if (bm != null) iv.setImageBitmap(bm);
                    cell.addView(iv, new LinearLayout.LayoutParams(dp(48), dp(48)));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(54), 1f);
                    lp.leftMargin = dp(2);
                    lp.rightMargin = dp(2);
                    line.addView(cell, lp);
                    cell.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            sendSticker(peerId, name, sv, list, lastTs);
                        }
                    });
                    // v377：未发送表情长按放大预览，松手再点才发送。
                    cell.setOnLongClickListener(new View.OnLongClickListener() {
                        public boolean onLongClick(View v) {
                            showStickerPreview(name);
                            return true;
                        }
                    });
                }
            }
        };
        miyo.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                set[0] = "miyo";
                buildStickerPanel(panel, set, peerId, sv, list, lastTs);
            }
        });
        yumi.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                set[0] = "yumi";
                buildStickerPanel(panel, set, peerId, sv, list, lastTs);
            }
        });
        draw.run();
    }

    private void sendSticker(final String peerId, final String sticker,
                             final ScrollView sv, final LinearLayout list, final long[] lastTs) {
        // v377：表情先上屏，不等回包，也不再关掉表情面板。
        sendChatMessage(peerId, nickOf(peerId), "[表情]", sticker, list, sv, lastTs, null);
    }

    private List<String> stickerNames(String set) {
        List<String> out = new ArrayList<String>();
        try {
            String[] files = getAssets().list("miyo/stickers");
            if (files == null) return out;
            for (int i = 0; i < files.length; i++) {
                String f = files[i];
                if (f.startsWith(set + "_") && f.toLowerCase().endsWith(".png")) out.add(f);
            }
            Collections.sort(out);
        } catch (Throwable ignored) { }
        return out;
    }

    private Bitmap sticker(String name) {
        if (name == null || name.length() == 0) return null;
        String p = name.startsWith("miyo/") ? name : ("miyo/stickers/" + name);
        try {
            InputStream in = getAssets().open(p);
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------- 评论 ----------------

    private void showComments(final JSONObject post) {
        final String postId = post.optString("id", "");
        final Dialog d = baseDialog();
        LinearLayout box = card(CARD, 0x33FFFFFF);
        box.setPadding(dp(14), dp(12), dp(14), dp(10));
        box.addView(text("评论 · " + post.optString("nick", "音乐好友"), 15, TEXT, true));
        box.addView(text(post.optString("text", ""), 11, DIM, false),
                marginLp(0, 4, 0, 8));
        final LinearLayout list = column();
        ScrollView sv = scroll();
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        final EditText input = edit("写评论…");
        LinearLayout sendRow = rowLine();
        sendRow.addView(input, new LinearLayout.LayoutParams(0, dp(40), 1f));
        TextView send = pill("评论", ACCENT, 0xFF062018, 0);
        send.setTextSize(11);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(60), dp(40));
        slp.leftMargin = dp(7);
        sendRow.addView(send, slp);
        box.addView(sendRow, marginLp(0, 8, 0, 0));

        final Runnable load = new Runnable() {
            public void run() {
                list.removeAllViews();
                new Thread(new Runnable() {
                    public void run() {
                        List<JSONObject> rows = null;
                        String err = "";
                        try { rows = MiyoApi.comments(postId); }
                        catch (Throwable t) { err = friendly(t); }
                        final List<JSONObject> fr = rows;
                        final String fe = err;
                        ui.post(new Runnable() {
                            public void run() {
                                list.removeAllViews();
                                if (fr == null) {
                                    list.addView(text("评论加载失败：" + fe, 11, 0x99FFFFFF, false));
                                    return;
                                }
                                if (fr.size() == 0) {
                                    list.addView(text("还没有评论。", 11, 0x77FFFFFF, false),
                                            marginLp(0, 10, 0, 10));
                                }
                                for (int i = 0; i < fr.size(); i++) {
                                    JSONObject c = fr.get(i);
                                    list.addView(text("#" + (i + 1) + " "
                                            + c.optString("nick", "音乐好友") + "\n"
                                            + c.optString("text", ""), 11, 0xCCFFFFFF, false),
                                            marginLp(0, 5, 0, 5));
                                }
                            }
                        });
                    }
                }).start();
            }
        };
        load.run();
        send.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                final String txt = input.getText().toString().trim();
                if (txt.length() == 0) { toast("先写评论"); return; }
                input.setText("");
                new Thread(new Runnable() {
                    public void run() {
                        String err = "";
                        try {
                            JSONObject b = new JSONObject();
                            b.put("post", postId);
                            b.put("uid", uid);
                            b.put("nick", nick);
                            b.put("text", txt);
                            MiyoApi.post("/comment", b);
                        } catch (Throwable t) { err = friendly(t); }
                        final String fe = err;
                        ui.post(new Runnable() {
                            public void run() {
                                if (fe.length() > 0) toast("评论失败：" + fe);
                                load.run();
                            }
                        });
                    }
                }).start();
            }
        });
        d.setContentView(box);
        showDialog(d, 0.92f, 0.70f);
    }

    // ---------------- 名片编辑 ----------------

    private void showProfileEditor() {
        final Dialog d = baseDialog();
        LinearLayout box = card(CARD, 0x33FFFFFF);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.addView(text("我的 MIYO 名片", 17, TEXT, true));
        box.addView(text("昵称跟随 YUMI 云账号；写下音乐偏好，别人才能匹配到你。",
                11, DIM, false), marginLp(0, 3, 0, 8));
        final EditText bio = edit("一句自我介绍，例如：夜里写代码，循环后摇");
        JSONObject me = findProfile(uid);
        if (me != null) bio.setText(me.optString("bio", ""));
        box.addView(bio, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        box.addView(text("选择音乐偏好（可多选）", 11, DIM, false), marginLp(0, 8, 0, 5));
        final List<String> chosen = new ArrayList<String>();
        chosen.addAll(myPrefs);
        LinearLayout chips = column();
        box.addView(chips, lp());
        rebuildPrefs(chips, chosen);
        LinearLayout bar = rowLine();
        TextView cancel = pill("取消", 0x14FFFFFF, 0xCCFFFFFF, 0x22FFFFFF);
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        });
        bar.addView(cancel, new LinearLayout.LayoutParams(0, dp(38), 1f));
        TextView save = pill("保存名片", ACCENT, 0xFF062018, 0);
        save.setTextSize(12);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                final List<String> prefs = new ArrayList<String>();
                prefs.addAll(chosen);
                final String b = bio.getText().toString().trim();
                new Thread(new Runnable() {
                    public void run() {
                        String err = "";
                        try {
                            JSONObject body = new JSONObject();
                            body.put("uid", uid);
                            body.put("nick", nick);
                            body.put("avatar", "");
                            body.put("bio", b);
                            JSONArray arr = new JSONArray();
                            for (int i = 0; i < prefs.size(); i++) arr.put(prefs.get(i));
                            body.put("prefs", arr);
                            body.put("artists", new JSONArray());
                            Song s = currentSong();
                            if (s != null) body.put("song", songJson(s));
                            MiyoApi.post("/profile", body);
                        } catch (Throwable t) { err = friendly(t); }
                        final String fe = err;
                        ui.post(new Runnable() {
                            public void run() {
                                if (fe.length() > 0) toast("保存失败：" + fe);
                                else {
                                    // v377：先本地生效，标签和横屏卡片立刻更新，再后台同步。
                                    myPrefs = new ArrayList<String>();
                                    myPrefs.addAll(prefs);
                                    JSONObject me = findProfile(uid);
                                    if (me != null) {
                                        try {
                                            me.put("bio", b);
                                            JSONArray arr = new JSONArray();
                                            for (int i = 0; i < prefs.size(); i++) arr.put(prefs.get(i));
                                            me.put("prefs", arr);
                                        } catch (Throwable ignored) { }
                                    }
                                    d.dismiss();
                                    toast("名片已保存");
                                    renderCurrent();
                                    reload();
                                }
                            }
                        });
                    }
                }).start();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        slp.leftMargin = dp(8);
        bar.addView(save, slp);
        box.addView(bar, marginLp(0, 10, 0, 0));
        // v377：偏好标签多时，横屏小窗口也能上下滚动，不会被裁掉。
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(box);
        d.setContentView(sv);
        showDialog(d, 0.92f, 0.60f);
    }

    private void rebuildPrefs(final LinearLayout box, final List<String> chosen) {
        box.removeAllViews();
        int cols = prefColumns();
        LinearLayout line = null;
        for (int i = 0; i < PREFS.length; i++) {
            if (i % cols == 0) {
                line = rowLine();
                box.addView(line, marginLp(0, 2, 0, 2));
            }
            final String p = PREFS[i];
            final boolean on = chosen.contains(p);
            TextView chip = pill(p, on ? 0x2235E0B0 : 0x0DFFFFFF, on ? ACCENT : 0xAAFFFFFF,
                    on ? 0x6635E0B0 : 0x22FFFFFF);
            chip.setTextSize(10);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(30), 1f);
            lp.leftMargin = dp(2);
            lp.rightMargin = dp(2);
            line.addView(chip, lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (chosen.contains(p)) chosen.remove(p);
                    else chosen.add(p);
                    rebuildPrefs(box, chosen);
                }
            });
        }
    }

    // ---------------- 数据 / 工具 ----------------

    private JSONObject findProfile(String id) {
        if (id == null) return null;
        for (int i = 0; i < profiles.size(); i++) {
            if (id.equals(profiles.get(i).optString("id", ""))) return profiles.get(i);
        }
        return null;
    }

    private JSONObject songJson(Song s) {
        if (s == null) return null;
        try {
            JSONObject o = new JSONObject();
            o.put("id", s.id);
            o.put("name", s.name == null ? "" : s.name);
            o.put("artist", s.artist == null ? "" : s.artist);
            o.put("pic", s.picUrl == null ? "" : s.picUrl);
            return o;
        } catch (Throwable t) { return null; }
    }

    private Song currentSong() {
        try {
            PlaybackStateStore.State st = new PlaybackStateStore(this).load();
            if (st != null && st.index >= 0 && st.index < st.songs.size()) return st.songs.get(st.index);
        } catch (Throwable ignored) { }
        return null;
    }

    private String prefsLine(JSONObject p) {
        if (p == null) return "音乐好友";
        List<String> ps = strings(p, "prefs");
        if (ps.size() == 0) return "还没选音乐偏好";
        StringBuilder sb = new StringBuilder("喜欢 ");
        for (int i = 0; i < ps.size() && i < 4; i++) {
            if (i > 0) sb.append(" · ");
            sb.append(ps.get(i));
        }
        return sb.toString();
    }

    private String timeText(long ts) {
        if (ts <= 0) return "";
        long d = System.currentTimeMillis() - ts;
        if (d < 60000) return "刚刚";
        if (d < 3600000) return (d / 60000) + " 分钟前";
        if (d < 86400000) return (d / 3600000) + " 小时前";
        return new java.text.SimpleDateFormat("MM-dd", java.util.Locale.US).format(new java.util.Date(ts));
    }

    private void toast(String s) {
        try { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) { }
    }

    private String friendly(Throwable t) {
        if (t == null) return "网络异常";
        String m = String.valueOf(t.getMessage());
        if (m.indexOf("HTTP 503") >= 0) return "服务未开启";
        if (m.indexOf("timeout") >= 0 || m.indexOf("Timeout") >= 0) return "网络超时";
        return m.length() == 0 ? "网络异常" : m;
    }

    private static List<JSONObject> array(JSONObject o, String key) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        JSONArray a = o == null ? null : o.optJSONArray(key);
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null) out.add(x);
        }
        return out;
    }

    private static List<String> strings(JSONObject o, String key) {
        List<String> out = new ArrayList<String>();
        JSONArray a = o == null ? null : o.optJSONArray(key);
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i, "");
            if (s.length() > 0) out.add(s);
        }
        return out;
    }

    private ScrollView scroll() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        return sv;
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(8), dp(14), dp(18));
        return c;
    }

    private LinearLayout rowLine() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private LinearLayout card(int color, int stroke) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackgroundDrawable(round(color, stroke, 14));
        return c;
    }

    private LinearLayout emptyCard(String s) {
        LinearLayout c = card(CARD2, 0x1AFFFFFF);
        c.setGravity(Gravity.CENTER);
        c.addView(text(s, 12, 0x99FFFFFF, false));
        return c;
    }

    private LinearLayout noteCard(String s) {
        LinearLayout c = card(0x18FF8A5B, 0x33FF8A5B);
        c.addView(text(s, 11, 0xFFE8D6CF, false));
        return c;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s == null ? "" : s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(dp(3), 1f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView pill(String s, int bg, int fg, int stroke) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(fg);
        t.setTextSize(12);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), 0, dp(8), 0);
        t.setBackgroundDrawable(round(bg, stroke, 10));
        t.setClickable(true);
        return t;
    }

    private TextView avatar(String name, int sizeDp) {
        TextView t = new TextView(this);
        t.setText(avatarLetter(name));
        t.setTextSize(Math.max(12, sizeDp / 3));
        t.setTextColor(0xFFFFFFFF);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(AV_COLORS[Math.abs((name == null ? "Y" : name).hashCode()) % AV_COLORS.length]);
        t.setBackgroundDrawable(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        t.setLayoutParams(lp);
        return t;
    }

    private String avatarLetter(String name) {
        if (name == null || name.length() == 0) return "M";
        return String.valueOf(name.charAt(0)).toUpperCase();
    }

    private GradientDrawable round(int color, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private GradientDrawable pillBg(int color, int stroke, int radiusDp) {
        return round(color, stroke, radiusDp);
    }

    private LinearLayout flowChips(List<String> values, String[] placeholder) {
        LinearLayout c = column();
        c.setPadding(0, 0, 0, 0);
        if (values.size() == 0 && placeholder != null) {
            // 横屏/竖屏都不把整句提示塞进 1/4 格，避免只显示半截。
            TextView chip = pill(placeholder.length > 0 ? placeholder[0] : "", 0x16FFFFFF,
                    0xAAFFFFFF, 0x22FFFFFF);
            chip.setTextSize(10);
            chip.setSingleLine(false);
            chip.setPadding(dp(9), dp(5), dp(9), dp(5));
            c.addView(chip, marginLp(0, 4, 0, 4));
            return c;
        }
        int cols = prefColumns();
        LinearLayout line = null;
        for (int i = 0; i < values.size(); i++) {
            if (i % cols == 0) {
                line = rowLine();
                c.addView(line, marginLp(0, 4, 0, 4));
            }
            TextView chip = pill(values.get(i), 0x16FFFFFF, 0xAAFFFFFF, 0x22FFFFFF);
            chip.setTextSize(10);
            chip.setSingleLine(true);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(28), 1f);
            lp.leftMargin = dp(5);
            lp.rightMargin = dp(5);
            line.addView(chip, lp);
        }
        return c;
    }

    private int prefColumns() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE ? 5 : 4;
    }

    private EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0x55FFFFFF);
        e.setTextColor(0xFFF2F6FA);
        e.setTextSize(13);
        e.setSingleLine(false);
        e.setPadding(dp(11), dp(8), dp(11), dp(8));
        e.setBackgroundDrawable(round(0xFF101821, 0x22FFFFFF, 9));
        return e;
    }

    private Dialog baseDialog() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(true);
        return d;
    }

    private void showDialog(Dialog d, float wRatio, float hRatio) {
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            int sw = getResources().getDisplayMetrics().widthPixels;
            int sh = getResources().getDisplayMetrics().heightPixels;
            // 横屏车机上按屏宽铺开，别被 min(sw,sh) 压成窄竖条；
            // 同时给偏好标签/评论/搜索留足高度，避免底部被裁。
            float realH = hRatio;
            if (getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE && realH < 0.86f) {
                realH = 0.88f;
            }
            w.setLayout((int) (sw * wRatio), (int) (sh * realH));
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout.LayoutParams lp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams marginLp(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = lp();
        p.leftMargin = dp(l);
        p.topMargin = dp(t);
        p.rightMargin = dp(r);
        p.bottomMargin = dp(b);
        return p;
    }

    private static class Match {
        JSONObject profile;
        int score;
        int common;
    }

    private static class MiyoApi {
        /** v377：线上 bootstrap 一次拿全量，客户端再加本地缓存 + 启动预热，避免首屏干等。 */
        static JSONObject bootstrap(String uid) throws Exception {
            JSONObject o = new JSONObject(Http.getString(API + "/bootstrap?uid="
                    + java.net.URLEncoder.encode(uid == null ? "" : uid, "UTF-8")
                    + "&t=" + System.currentTimeMillis()));
            if (o.optJSONArray("profiles") == null) throw new Exception("服务返回异常");
            return o;
        }

        static String post(String path, JSONObject body) throws Exception {
            String resp = Http.postJson(API + path, body.toString());
            if (resp == null || resp.trim().length() == 0) throw new Exception("服务无响应");
            if (resp.indexOf("\"ok\":false") >= 0 || resp.indexOf("\"ok\": false") >= 0) {
                String msg = "服务拒绝";
                try {
                    JSONObject o = new JSONObject(resp);
                    if (o.optString("error", "").length() > 0) msg = o.optString("error", msg);
                    else if (o.optInt("code", 0) > 0) msg = "HTTP " + o.optInt("code", 0);
                } catch (Throwable ignored) { }
                throw new Exception(msg);
            }
            return resp;
        }

        static List<JSONObject> messages(String uid, String peer) throws Exception {
            String u = API + "/messages?uid="
                    + java.net.URLEncoder.encode(uid == null ? "" : uid, "UTF-8")
                    + "&peer=" + java.net.URLEncoder.encode(peer == null ? "" : peer, "UTF-8")
                    + "&t=" + System.currentTimeMillis();
            return parseArray(Http.getString(u));
        }

        static List<JSONObject> messagesSince(String uid, String peer, long since) throws Exception {
            String u = API + "/messages?uid="
                    + java.net.URLEncoder.encode(uid == null ? "" : uid, "UTF-8")
                    + "&peer=" + java.net.URLEncoder.encode(peer == null ? "" : peer, "UTF-8")
                    + "&since=" + Math.max(0, since)
                    + "&t=" + System.currentTimeMillis();
            return parseArray(Http.getString(u));
        }

        static List<JSONObject> comments(String post) throws Exception {
            String u = API + "/comments?post="
                    + java.net.URLEncoder.encode(post == null ? "" : post, "UTF-8")
                    + "&t=" + System.currentTimeMillis();
            return parseArray(Http.getString(u));
        }

        static List<JSONObject> parseArray(String raw) throws Exception {
            String body = raw == null ? "" : raw.trim();
            if (!body.startsWith("[")) throw new Exception("接口返回异常");
            List<JSONObject> out = new ArrayList<JSONObject>();
            JSONArray a = new JSONArray(body);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) out.add(o);
            }
            return out;
        }
    }
}
