package yumi.music;

import yumi.music.adapter.GridCardAdapter;
import yumi.music.adapter.SongAdapter;
import yumi.music.model.ArtistItem;
import yumi.music.model.CatalogItem;
import yumi.music.model.Song;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONObject;

/**
 * v280 浮动窗口的完整主界面控制器。
 *
 * 悬浮窗本身就是一套独立 inflate 的 activity_main：
 * - 横屏 / 车机：保留顶栏五 Tab、主内容区、底部通栏播放条；
 * - 手机竖屏：按 MainActivity 的手机版结构重建顶栏 / 内容 / 迷你播放条 / 底部导航。
 *
 * 它只负责“窗口里的主界面”，播放仍然交给同一个 MusicService，所以画面、
 * 歌曲、进度与主 App 完全同步；点击封面/设置会收起浮窗回到主 App。
 */
public class FloatingMainPanel {

    public interface Callback {
        void onClose();

        /** 需要主 App 才能完成的页面（设置/登录等） */
        void onOpenApp(String page);

        /** 浮动窗口最大化 / 还原 */
        void onMaximize();
    }

    private static final int TAB_RECOMMEND = 0;
    private static final int TAB_PLAYLIST = 1;
    private static final int TAB_DJ = 2;
    private static final int TAB_ARTIST = 3;
    private static final int TAB_MINE = 4;

    /** v285：独立顶部工具栏：40dp 高 + 8dp 与圆角卡片之间的间隙 */
    public static final int TOOLBAR_HEIGHT_DP = 40;
    public static final int TOOLBAR_GAP_DP = 8;
    public static final int TOOLBAR_TOTAL_DP = TOOLBAR_HEIGHT_DP + TOOLBAR_GAP_DP;

    private static final String[] PLAYLIST_CATS = {
            "全部", "华语", "欧美", "日韩", "流行", "摇滚", "民谣",
            "电子", "古风", "纯音乐", "影视原声", "ACG"
    };
    private static final String[][] ARTIST_CATS = {
            {"华语男", "1", "7"}, {"华语女", "2", "7"}, {"华语组合", "3", "7"},
            {"欧美男", "1", "96"}, {"欧美女", "2", "96"}, {"欧美组合", "3", "96"},
            {"日本男", "1", "8"}, {"日本女", "2", "8"},
            {"韩国男", "1", "16"}, {"韩国女", "2", "16"}, {"韩国组合", "3", "16"}
    };

    private final Context ctx;
    private final MusicService svc;
    private final Callback callback;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final FrameLayout root;
    private final RelativeLayout mainRoot;
    private final boolean phoneMode;
    private boolean light;

    private int accent;
    private int currentTab = TAB_RECOMMEND;
    private int gridMode = 0; // 0 catalog / 1 artist
    private int loadSeq = 0;
    private boolean released = false;
    private boolean detailMode = false;
    private boolean userSeeking = false;

    private View headerBar;
    private LinearLayout tabsBox;
    private LinearLayout mainContent;
    private LinearLayout dock;
    private FrameLayout frameContent;
    private ListView listView;
    private GridView gridView;
    private View loadingView;
    private ScrollView minePanel;
    private View layoutSearchOverlay;
    private View layoutSkinOverlay;
    private View layoutPlayOverlay;
    private View layoutPlaylist;
    private View layoutLeftPlayer;
    private View layoutLyricOverlay;

    private TextView tvListTitle;
    private TextView btnBack;
    private TextView tvTitle;
    private TextView tvArtist;
    private TextView tvBrand;
    private TextView tvTime;
    private TextView tvStatus;
    private TextView tvTabRecommend;
    private TextView tvTabPlaylist;
    private TextView tvTabDj;
    private TextView tvTabArtist;
    private TextView tvTabMine;
    private View indRecommend;
    private View indPlaylist;
    private View indDj;
    private View indArtist;
    private View indMine;

    private ImageView imgCover;
    private ImageView btnLocateMain, btnLocateSearch, btnLocatePlaylist;
    private int locateAccent = -1;
    private ImageView btnFav;
    private ImageView btnPrev;
    private ImageView btnPlay;
    private ImageView btnNext;
    private ImageView btnMode;
    private ImageView btnPlaylist;
    private ImageView btnHome;
    private ImageView btnMineEntry;
    private ImageView btnSettingsEntry;
    private SeekBar seekBar;

    private HorizontalScrollView scrollCats;
    private LinearLayout linearCats;
    private HorizontalScrollView scrollArtistCats;
    private LinearLayout linearArtistCats;
    private LinearLayout mineBar;

    private EditText editSearch;
    private ListView searchList;
    private TextView tvSearchTitle;
    private List<Song> searchResults = new ArrayList<Song>();
    private SongAdapter searchAdapter;

    private final List<Song> songs = new ArrayList<Song>();
    private final List<CatalogItem> catalogs = new ArrayList<CatalogItem>();
    private String playlistCat = "";
    private int artistCat = 0;
    private String lastCoverUrl = "";
    private String lastPlayerKey = "";
    private String lastMineKey = "";
    private boolean mineActionsBound = false;
    private final List<ArtistItem> artists = new ArrayList<ArtistItem>();
    private SongAdapter songAdapter;
    private GridCardAdapter gridAdapter;

    private yumi.music.store.FavoritesStore favorites;
    private yumi.music.store.RecentlyStore recently;

    private View dragHandle;
    private View phoneShell;
    private View phoneLogo;
    private View phoneTop;
    private FrameLayout toolbarHost;
    private LinearLayout windowBar;
    private TextView winMax;
    private boolean maximized;
    private int designW;
    private int designH;
    private float windowScale = 1f;
    private LinearLayout phoneNav;
    private ImageView[] phoneNavIcons;
    private TextView[] phoneNavLabels;

    public FloatingMainPanel(Context ctx, MusicService svc, Callback callback) {
        this.ctx = ctx;
        this.svc = svc;
        this.callback = callback;
        this.phoneMode = new yumi.music.store.PhoneModeStore(ctx).isOn();
        this.accent = new yumi.music.store.SkinStore(ctx).getAccent();
        this.root = (FrameLayout) LayoutInflater.from(ctx)
                .inflate(R.layout.floating_window, null);
        this.mainRoot = (RelativeLayout) root.findViewById(R.id.mainRoot);
        this.favorites = new yumi.music.store.FavoritesStore(ctx);
        this.recently = new yumi.music.store.RecentlyStore(ctx);
        setup();
    }

    /** v302：主界面换主题色后，浮动窗口里的播放键/导航图标跟着重刷 */
    public void refreshAccent() {
        try {
            accent = new yumi.music.store.SkinStore(ctx).getAccent();
            AccentSkin.apply(mainRoot, accent);
            applyPlayerIcons();
            highlightTabs();
            if (tvBrand != null) tvBrand.setTextColor(IconFactory.brighten(accent, 0.78f));
            if (btnMineEntry != null) {
                btnMineEntry.setImageBitmap(IconFactory.icon(IconFactory.MINE, accent, dp(20)));
            }
            if (btnSettingsEntry != null) {
                btnSettingsEntry.setImageBitmap(IconFactory.icon(IconFactory.GEAR, accent, dp(20)));
            }
            if (phoneNavIcons != null && phoneNavLabels != null) {
                int[] icons = {IconFactory.DISCOVER, IconFactory.PLAYLIST, IconFactory.RADIO,
                        IconFactory.ARTIST, IconFactory.MINE};
                for (int i = 0; i < phoneNavIcons.length && i < icons.length; i++) {
                    boolean on = i == currentTab;
                    if (phoneNavIcons[i] != null) {
                        phoneNavIcons[i].setImageBitmap(IconFactory.icon(icons[i],
                                on ? accent : (light ? 0x99000000 : 0x8AFFFFFF), dp(21)));
                    }
                    if (phoneNavLabels[i] != null) {
                        phoneNavLabels[i].setTextColor(on ? accent
                                : (light ? 0x99000000 : 0x8AFFFFFF));
                    }
                }
            }
        } catch (Throwable t) {
        }
    }

    public View getRoot() {
        return root;
    }

    public View getCard() {
        return mainRoot;
    }

    public boolean isPhoneMode() {
        return phoneMode;
    }

    /** v285：整窗设计稿尺寸（含独立工具栏占用的 48dp） */
    public void setPanelSize(int width, int height) {
        if (width <= 0 || height <= TOOLBAR_TOTAL_DP) return;
        designW = width;
        designH = height;
        if (toolbarHost != null) {
            FrameLayout.LayoutParams hlp = (FrameLayout.LayoutParams) toolbarHost.getLayoutParams();
            if (hlp == null) hlp = new FrameLayout.LayoutParams(width,
                    dp(TOOLBAR_HEIGHT_DP));
            hlp.width = width;
            hlp.height = dp(TOOLBAR_HEIGHT_DP);
            hlp.gravity = Gravity.TOP;
            toolbarHost.setLayoutParams(hlp);
        }
        if (mainRoot != null) {
            FrameLayout.LayoutParams mlp = (FrameLayout.LayoutParams) mainRoot.getLayoutParams();
            if (mlp == null) mlp = new FrameLayout.LayoutParams(width, height);
            mlp.width = width;
            mlp.height = height - dp(TOOLBAR_TOTAL_DP);
            mlp.topMargin = (int) (dp(TOOLBAR_TOTAL_DP) * windowScale);
            mlp.leftMargin = 0;
            mlp.rightMargin = 0;
            mlp.bottomMargin = 0;
            mainRoot.setLayoutParams(mlp);
        }
        setScale(windowScale);
    }

    /** v285：工具栏与卡片一起缩放；卡片顶部始终给独立工具栏让出 48dp */
    public void setScale(float scale) {
        if (scale < 0.5f) scale = 0.5f;
        if (scale > 1f) scale = 1f;
        windowScale = scale;
        if (mainRoot != null) {
            mainRoot.setPivotX(0);
            mainRoot.setPivotY(0);
            mainRoot.setScaleX(scale);
            mainRoot.setScaleY(scale);
            if (designW > 0 && designH > 0) {
                FrameLayout.LayoutParams mlp = (FrameLayout.LayoutParams) mainRoot.getLayoutParams();
                if (mlp != null) {
                    mlp.topMargin = (int) (dp(TOOLBAR_TOTAL_DP) * scale);
                    mainRoot.setLayoutParams(mlp);
                }
            }
        }
        if (windowBar != null) {
            windowBar.setPivotX(0);
            windowBar.setPivotY(0);
            windowBar.setScaleX(scale);
            windowBar.setScaleY(scale);
        }
    }

    /** 拖动把手：v285 独立顶部工具栏；在空白处按住即可拖动整窗 */
    public View getDragHandle() {
        return windowBar != null ? windowBar : dragHandle;
    }

    public void setMaximized(boolean max) {
        maximized = max;
        if (winMax != null) winMax.setText(max ? "还原" : "全屏");
    }

    public void setAlpha(float alpha) {
        root.setAlpha(alpha);
    }

    public void release() {
        released = true;
        ui.removeCallbacksAndMessages(null);
    }

    private void setup() {
        // 背景跟随皮肤：避免浮窗里的完整界面仍是默认青绿渐变
        yumi.music.store.SkinStore.Skin skin =
                new yumi.music.store.SkinStore(ctx).getSkin();
        this.light = skin.light;
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{skin.bgStart, skin.bgEnd});
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), (accent & 0xFFFFFF) | 0x4D000000);
        mainRoot.setBackgroundDrawable(bg);
        // v285：根窗口完全透明，工具栏与圆角卡片分成两块；圆角裁切只作用于 mainRoot
        try {
            root.setBackgroundColor(0x00000000);
            root.setClipChildren(false);
            root.setClipToPadding(false);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                mainRoot.setClipToOutline(true);
            }
            View oldBorder = root.findViewById(R.id.floatBorder);
            if (oldBorder != null) oldBorder.setVisibility(View.GONE);
        } catch (Throwable t) {
        }
        mainRoot.setClipChildren(false);
        mainRoot.setClipToPadding(false);

        toolbarHost = (FrameLayout) root.findViewById(R.id.floatToolbarHost);
        // 初始给独立工具栏让出 48dp；真正尺寸由 MusicService 调 setPanelSize 落地
        try {
            FrameLayout.LayoutParams mlp = (FrameLayout.LayoutParams) mainRoot.getLayoutParams();
            if (mlp != null) {
                mlp.topMargin = dp(TOOLBAR_TOTAL_DP);
                mainRoot.setLayoutParams(mlp);
            }
        } catch (Throwable t) {
        }

        headerBar = mainRoot.findViewById(R.id.headerBar);
        tabsBox = (LinearLayout) mainRoot.findViewById(R.id.tabsBox);
        mainContent = (LinearLayout) mainRoot.findViewById(R.id.mainContent);
        dock = (LinearLayout) mainRoot.findViewById(R.id.layout_play_control);
        frameContent = (FrameLayout) mainRoot.findViewById(R.id.frameContent);
        listView = (ListView) mainRoot.findViewById(R.id.listView);
        gridView = (GridView) mainRoot.findViewById(R.id.gridView);
        loadingView = mainRoot.findViewById(R.id.loadingView);
        minePanel = (ScrollView) mainRoot.findViewById(R.id.minePanel);

        layoutSearchOverlay = mainRoot.findViewById(R.id.layout_search_overlay);
        layoutSkinOverlay = mainRoot.findViewById(R.id.layout_skin_overlay);
        layoutPlayOverlay = mainRoot.findViewById(R.id.layout_play_overlay);
        layoutPlaylist = mainRoot.findViewById(R.id.layout_playlist);
        layoutLeftPlayer = mainRoot.findViewById(R.id.layoutLeftPlayer);
        layoutLyricOverlay = mainRoot.findViewById(R.id.layout_lyric_overlay);

        tvListTitle = (TextView) mainRoot.findViewById(R.id.tvListTitle);
        btnBack = (TextView) mainRoot.findViewById(R.id.btnBack);
        tvTitle = (TextView) mainRoot.findViewById(R.id.tvTitle);
        tvArtist = (TextView) mainRoot.findViewById(R.id.tvArtist);
        tvBrand = (TextView) mainRoot.findViewById(R.id.tvBrand);
        tvTime = (TextView) mainRoot.findViewById(R.id.tvTime);
        tvStatus = (TextView) mainRoot.findViewById(R.id.tvStatus);

        tvTabRecommend = (TextView) mainRoot.findViewById(R.id.tvTabRecommend);
        tvTabPlaylist = (TextView) mainRoot.findViewById(R.id.tvTabPlaylist);
        tvTabDj = (TextView) mainRoot.findViewById(R.id.tvTabDj);
        tvTabArtist = (TextView) mainRoot.findViewById(R.id.tvTabArtist);
        tvTabMine = (TextView) mainRoot.findViewById(R.id.tvTabMine);
        indRecommend = mainRoot.findViewById(R.id.indRecommend);
        indPlaylist = mainRoot.findViewById(R.id.indPlaylist);
        indDj = mainRoot.findViewById(R.id.indDj);
        indArtist = mainRoot.findViewById(R.id.indArtist);
        indMine = mainRoot.findViewById(R.id.indMine);

        imgCover = (ImageView) mainRoot.findViewById(R.id.imgCover);
        btnFav = (ImageView) mainRoot.findViewById(R.id.btnFav);
        btnPrev = (ImageView) mainRoot.findViewById(R.id.btnPrev);
        btnPlay = (ImageView) mainRoot.findViewById(R.id.btnPlay);
        btnNext = (ImageView) mainRoot.findViewById(R.id.btnNext);
        btnMode = (ImageView) mainRoot.findViewById(R.id.btnMode);
        btnPlaylist = (ImageView) mainRoot.findViewById(R.id.btnPlaylist);
        btnHome = (ImageView) mainRoot.findViewById(R.id.btnHome);
        btnMineEntry = (ImageView) mainRoot.findViewById(R.id.btnMineEntry);
        btnSettingsEntry = (ImageView) mainRoot.findViewById(R.id.btnSettingsEntry);
        seekBar = (SeekBar) mainRoot.findViewById(R.id.seekBar);

        scrollCats = (HorizontalScrollView) mainRoot.findViewById(R.id.scrollCats);
        linearCats = (LinearLayout) mainRoot.findViewById(R.id.linearCats);
        scrollArtistCats = (HorizontalScrollView) mainRoot.findViewById(R.id.scrollArtistCats);
        linearArtistCats = (LinearLayout) mainRoot.findViewById(R.id.linearArtistCats);
        mineBar = (LinearLayout) mainRoot.findViewById(R.id.mineBar);

        // 主 App 里的覆盖层全部收起；浮窗里只展示主界面本体
        hide(layoutSearchOverlay);
        hide(layoutSkinOverlay);
        hide(layoutPlayOverlay);
        hide(layoutPlaylist);
        hide(layoutLeftPlayer);
        hide(layoutLyricOverlay);
        hide(minePanel);
        hide(loadingView);

        // 推荐页在 v153 后已经不再展示榜单/快捷卡/歌单横幅，浮窗保持同一套主界面
        hide(mainRoot.findViewById(R.id.quickRow));
        hide(mainRoot.findViewById(R.id.rankRow));
        hide(mainRoot.findViewById(R.id.scrollBanner));

        setupAdapters();
        setupHeader();
        setupSearch();
        setupPlayer();
        buildPlaylistCats();
        buildArtistCats();

        if (phoneMode) {
            buildPhoneShell();
        } else {
            buildCarLayout();
        }
        buildWindowBar();
        dragHandle = windowBar != null ? windowBar
                : (phoneMode ? phoneTop : headerBar);
        // 主题色统一处理：XML 里写死的青绿按钮、文字统一跟随当前 accent
        AccentSkin.apply(mainRoot, accent);
        applyThemeBasics();

        switchTab(TAB_RECOMMEND);
    }

    private void hide(View v) {
        if (v != null) v.setVisibility(View.GONE);
        syncLocateButtons();
    }

    private void setupAdapters() {
        songAdapter = new SongAdapter(songs);
        songAdapter.setAccent(accent);
        songAdapter.setListener(new SongAdapter.Listener() {
            public void onFav(Song song, int position) {
                if (favorites != null) {
                    if (favorites.isFav(song.id)) favorites.remove(song.id);
                    else favorites.add(song);
                    syncFavAdapter();
                    refreshMineCounts();
                }
            }

            public void onAdd(Song song, int position) {
                // 浮窗里只保留完整主界面的浏览/播放；加入歌单回到主 App 完成
                if (callback != null) callback.onOpenApp("playlist");
            }

            public void onShare(Song song, int position) {
                shareSongToMiyo(song);
            }
        });
        songAdapter.setArtistListener(new SongAdapter.ArtistListener() {
            public void onArtist(Song song, String artistName, int position) {
                if (artistName != null && artistName.length() > 0) openArtistByName(artistName);
            }
        });
        listView.setAdapter(songAdapter);
        listView.setSelector(AccentSkin.selectorFor(accent));
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (svc != null && position >= 0 && position < songs.size()) {
                    svc.setList(songs);
                    svc.playIndex(position, true);
                    syncPlaying();
                }
            }
        });

        gridAdapter = new GridCardAdapter();
        gridAdapter.setAccent(accent);
        gridView.setAdapter(gridAdapter);
        gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (gridMode == 1) {
                    if (position < artists.size()) openArtist(artists.get(position));
                } else {
                    if (position < catalogs.size()) openCatalog(catalogs.get(position));
                }
            }
        });

        searchAdapter = new SongAdapter(searchResults);
        searchAdapter.setAccent(accent);
        searchAdapter.setListener(new SongAdapter.Listener() {
            public void onFav(Song song, int position) {
                if (favorites != null) {
                    if (favorites.isFav(song.id)) favorites.remove(song.id);
                    else favorites.add(song);
                    syncFavAdapter();
                }
            }

            public void onAdd(Song song, int position) {
                if (callback != null) callback.onOpenApp("playlist");
            }

            public void onShare(Song song, int position) {
                shareSongToMiyo(song);
            }
        });
        searchAdapter.setArtistListener(new SongAdapter.ArtistListener() {
            public void onArtist(Song song, String artistName, int position) {
                if (artistName != null && artistName.length() > 0) openArtistByName(artistName);
            }
        });
    }

    private void shareSongToMiyo(Song song) {
        if (song == null) return;
        try {
            SharedPreferences ac = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE);
            String uid = ac.getString("user", "");
            if (!ac.getBoolean("logged_in", false) || !uid.matches("\\d{8}")) {
                if (callback != null) callback.onOpenApp("login");
                return;
            }
            JSONObject body = new JSONObject();
            body.put("id", song.id);
            body.put("name", song.name == null ? "" : song.name);
            body.put("artist", song.artist == null ? "" : song.artist);
            body.put("pic", song.picUrl == null ? "" : song.picUrl);
            Intent i = new Intent(ctx, yumi.music.app.MiyoSquareActivity.class);
            i.putExtra("compose_song", body.toString());
            if (!(ctx instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            if (callback != null) callback.onClose();
        } catch (Throwable ignored) { }
    }

    // ================= 顶栏 / Tab =================

    private void setupHeader() {
        if (btnHome != null) {
            btnHome.setImageBitmap(IconFactory.icon(IconFactory.HOME,
                    0xE6FFFFFF, dp(22)));
            btnHome.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (callback != null) callback.onClose();
                }
            });
        }
        if (btnMineEntry != null) {
            btnMineEntry.setImageBitmap(IconFactory.icon(IconFactory.MINE, accent, dp(20)));
            btnMineEntry.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    switchTab(TAB_MINE);
                }
            });
        }
        if (btnSettingsEntry != null) {
            btnSettingsEntry.setImageBitmap(IconFactory.icon(IconFactory.GEAR, accent, dp(20)));
            btnSettingsEntry.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (callback != null) callback.onOpenApp("settings");
                }
            });
        }
        View skin = mainRoot.findViewById(R.id.btnSkin);
        if (skin instanceof TextView) {
            ((TextView) skin).setTextColor(accent);
        }
        ImageView searchIcon = (ImageView) mainRoot.findViewById(R.id.ivSearchIcon);
        if (searchIcon != null) {
            searchIcon.setImageBitmap(IconFactory.icon(IconFactory.SEARCH,
                    IconFactory.brighten(accent, 0.78f), dp(18)));
        }

        bindTab(R.id.tabRecommend, TAB_RECOMMEND);
        bindTab(R.id.tabPlaylist, TAB_PLAYLIST);
        bindTab(R.id.tabDj, TAB_DJ);
        bindTab(R.id.tabArtist, TAB_ARTIST);
        bindTab(R.id.tabMine, TAB_MINE);
        if (btnBack != null) {
            btnBack.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (detailMode) switchTab(currentTab);
                }
            });
        }
    }

    private void bindTab(int id, final int tab) {
        View v = mainRoot.findViewById(id);
        if (v == null) return;
        v.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                switchTab(tab);
            }
        });
    }

    private void highlightTabs() {
        TextView[] labels = {tvTabRecommend, tvTabPlaylist, tvTabDj, tvTabArtist, tvTabMine};
        View[] inds = {indRecommend, indPlaylist, indDj, indArtist, indMine};
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] != null) {
                labels[i].setTextColor(i == currentTab ? accent
                        : (light ? 0x99000000 : 0xB3FFFFFF));
                labels[i].setTypeface(null, i == currentTab
                        ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
            if (inds[i] != null) {
                inds[i].setVisibility(i == currentTab ? View.VISIBLE : View.INVISIBLE);
            }
        }
        syncPhoneNav();
    }

    private void syncPhoneNav() {
        if (phoneNavIcons == null || phoneNavLabels == null) return;
        int[] icons = {IconFactory.DISCOVER, IconFactory.PLAYLIST, IconFactory.RADIO,
                IconFactory.ARTIST, IconFactory.MINE};
        String[] names = {"推荐", "歌单", "电台", "歌手", "我的"};
        for (int i = 0; i < phoneNavIcons.length; i++) {
            boolean on = i == currentTab;
            if (phoneNavIcons[i] != null) {
                phoneNavIcons[i].setImageBitmap(IconFactory.icon(icons[i],
                        on ? accent : (light ? 0x99000000 : 0x8AFFFFFF), dp(21)));
            }
            if (phoneNavLabels[i] != null) {
                phoneNavLabels[i].setText(names[i]);
                phoneNavLabels[i].setTextColor(on ? accent : (light ? 0x99000000 : 0x8AFFFFFF));
                phoneNavLabels[i].setTypeface(null,
                        on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
        }
    }

    // ================= 搜索 =================

    private void setupSearch() {
        layoutSearchOverlay = mainRoot.findViewById(R.id.layout_search_overlay);
        editSearch = (EditText) mainRoot.findViewById(R.id.editSearch);
        searchList = (ListView) mainRoot.findViewById(R.id.searchList);
        tvSearchTitle = (TextView) mainRoot.findViewById(R.id.tvSearchTitle);
        if (searchList != null) {
            searchList.setAdapter(searchAdapter);
            searchList.setSelector(AccentSkin.selectorFor(accent));
            searchList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    if (svc != null && position < searchResults.size()) {
                        svc.setList(searchResults);
                        svc.playIndex(position, true);
                        hide(layoutSearchOverlay);
                        syncPlaying();
                    }
                }
            });
        }
        View searchBtn = mainRoot.findViewById(R.id.btnSearch);
        if (searchBtn != null) {
            searchBtn.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    showSearch();
                }
            });
        }
        setupLocateButtons();
        if (editSearch != null) {
            editSearch.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                    if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                            || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                            || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                        doSearch();
                        return true;
                    }
                    return false;
                }
            });
        }
        View go = mainRoot.findViewById(R.id.btnSearchGo);
        if (go != null) go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doSearch(); }
        });
        View close = mainRoot.findViewById(R.id.btnSearchClose);
        if (close != null) close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { hide(layoutSearchOverlay); }
        });
    }

    private void showSearch() {
        if (layoutSearchOverlay == null) return;
        layoutSearchOverlay.setVisibility(View.VISIBLE);
        layoutSearchOverlay.bringToFront();
        if (editSearch != null) {
            editSearch.requestFocus();
            try {
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager)
                                ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(editSearch,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            } catch (Throwable t) {
            }
        }
        syncLocateButtons();
    }

    private void doSearch() {
        if (editSearch == null) return;
        final String kw = editSearch.getText().toString().trim();
        if (kw.length() == 0) {
            if (tvSearchTitle != null) tvSearchTitle.setText("输入关键词搜索歌曲");
            return;
        }
        if (tvSearchTitle != null) tvSearchTitle.setText("搜索中…");
        final int seq = ++loadSeq;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final List<Song> r = Api.search(kw);
                    ui.post(new Runnable() {
                        public void run() {
                            if (released || seq != loadSeq) return;
                            searchResults.clear();
                            searchResults.addAll(r);
                            searchAdapter.notifyDataSetChanged();
                            if (tvSearchTitle != null) {
                                tvSearchTitle.setText("“" + kw + "” · " + r.size() + " 首");
                            }
                            syncLocateButtons();
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            if (!released && tvSearchTitle != null) {
                                tvSearchTitle.setText("搜索失败，请检查网络后重试");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    // ================= 播放条 =================

    private void setupPlayer() {
        if (btnFav != null) btnFav.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Song s = svc == null ? null : svc.getCurrentSong();
                if (s == null || favorites == null) return;
                if (favorites.isFav(s.id)) favorites.remove(s.id);
                else favorites.add(s);
                syncFavAdapter();
                updatePlayer();
            }
        });
        if (btnPrev != null) btnPrev.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (svc != null) svc.prev(); }
        });
        if (btnPlay != null) btnPlay.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (svc != null) svc.togglePlay(); }
        });
        if (btnNext != null) btnNext.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (svc != null) svc.next(); }
        });
        if (btnMode != null) btnMode.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (svc != null) svc.nextMode();
                updatePlayer();
            }
        });
        if (btnPlaylist != null) btnPlaylist.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPlaylistPanel(); }
        });
        if (imgCover != null) imgCover.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (callback != null) callback.onOpenApp("play");
            }
        });
        if (seekBar != null) {
            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (fromUser && tvTime != null && svc != null) {
                        tvTime.setText(msText(progress) + "/" + msText(svc.getDuration()));
                    }
                }

                public void onStartTrackingTouch(SeekBar sb) {
                    userSeeking = true;
                }

                public void onStopTrackingTouch(SeekBar sb) {
                    userSeeking = false;
                    if (svc != null) svc.seekTo(sb.getProgress());
                }
            });
        }
    }

    private void rebuildCarDock() {
        if (dock == null) return;
        dock.setVisibility(View.VISIBLE);
        dock.setBackgroundResource(R.drawable.bg_glass_card);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setPadding(dp(14), dp(4), dp(12), dp(4));
        ViewGroup.LayoutParams lp = dock.getLayoutParams();
        if (lp instanceof RelativeLayout.LayoutParams) {
            RelativeLayout.LayoutParams rlp = (RelativeLayout.LayoutParams) lp;
            rlp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            rlp.height = dp(96);
            rlp.leftMargin = dp(14);
            rlp.rightMargin = dp(14);
            rlp.bottomMargin = dp(10);
            rlp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM, 1);
            dock.setLayoutParams(rlp);
        }

        View art = mainRoot.findViewById(R.id.artArea);
        LinearLayout info = new LinearLayout(ctx);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        View title = tvTitle;
        View artist = tvArtist;
        LinearLayout prog = (LinearLayout) mainRoot.findViewById(R.id.dockProgressRow);
        LinearLayout ctrl = (LinearLayout) mainRoot.findViewById(R.id.dockCtrlRow);
        View status = tvStatus;
        View brand = tvBrand;
        detach(art);
        detach(title);
        detach(artist);
        detach(prog);
        detach(ctrl);
        detach(status);
        detach(brand);

        dock.removeAllViews();
        if (art != null) {
            art.setBackgroundResource(R.drawable.bg_cover_sq);
            dock.addView(art, new LinearLayout.LayoutParams(dp(64), dp(64)));
            ((LinearLayout.LayoutParams) art.getLayoutParams()).rightMargin = dp(14);
        }
        if (tvTitle != null) {
            tvTitle.setTextSize(15);
            tvTitle.setGravity(Gravity.LEFT);
            info.addView(tvTitle, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (tvArtist != null) {
            tvArtist.setTextSize(11);
            tvArtist.setGravity(Gravity.LEFT);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ap.topMargin = dp(2);
            info.addView(tvArtist, ap);
        }
        if (prog != null) {
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pp.topMargin = dp(3);
            info.addView(prog, pp);
        }
        dock.addView(info, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        if (tvStatus != null) tvStatus.setVisibility(View.GONE);
        if (tvBrand != null) tvBrand.setVisibility(View.GONE);

        if (ctrl != null) {
            ctrl.removeAllViews();
            ctrl.setOrientation(LinearLayout.HORIZONTAL);
            ctrl.setGravity(Gravity.CENTER_VERTICAL);
            View[] controls = {btnFav, btnMode, btnPrev, btnPlay, btnNext, btnPlaylist};
            int[] sizes = {28, 26, 30, 42, 30, 26};
            for (int i = 0; i < controls.length; i++) {
                View v = controls[i];
                detach(v);
                if (v == null) continue;
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                        dp(sizes[i]), dp(sizes[i]));
                p.leftMargin = dp(3);
                p.rightMargin = dp(3);
                ctrl.addView(v, p);
            }
            dock.addView(ctrl, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (tvTime != null) tvTime.setTextSize(10);
        applyPlayerIcons();
    }

    private void detach(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    // ================= v285 独立顶部工具栏 =================

    /** 顶部独立工具栏：不放进圆角卡片，拖动移动、搜索、列表、设置、全屏、关闭 */
    private void buildWindowBar() {
        if (windowBar != null) return;
        yumi.music.store.SkinStore.Skin sk = new yumi.music.store.SkinStore(ctx).getSkin();
        final boolean light = sk.light;
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), 0, dp(6), 0);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(light ? 0xF7FFFFFF : 0xF20D1117);
        barBg.setCornerRadius(dp(14));
        barBg.setStroke(dp(1), (accent & 0xFFFFFF) | 0x66000000);
        bar.setBackgroundDrawable(barBg);

        TextView drag = new TextView(ctx);
        drag.setText("≡");
        drag.setTextSize(17);
        drag.setGravity(Gravity.CENTER);
        drag.setTextColor(accent);
        drag.setContentDescription("按住拖动整个浮动窗口");
        bar.addView(drag, new LinearLayout.LayoutParams(dp(24), dp(40)));

        TextView title = new TextView(ctx);
        title.setText("YUMI");
        title.setTextSize(13);
        title.setSingleLine(true);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(light ? 0xFF1A1E21 : 0xFFFFFFFF);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tlp.leftMargin = dp(2);
        bar.addView(title, tlp);

        final int normal = light ? 0xCC1A1E21 : 0xCCFFFFFF;
        barAction(bar, "搜索", normal, new View.OnClickListener() {
            public void onClick(View v) { showSearch(); }
        });
        barAction(bar, "列表", normal, new View.OnClickListener() {
            public void onClick(View v) { showPlaylistPanel(); }
        });
        barAction(bar, "设置", normal, new View.OnClickListener() {
            public void onClick(View v) {
                if (callback != null) callback.onOpenApp("settings");
            }
        });
        winMax = barAction(bar, "全屏", accent, new View.OnClickListener() {
            public void onClick(View v) {
                if (callback != null) callback.onMaximize();
            }
        });
        TextView close = barAction(bar, "关闭", 0xFFEF6B6B, new View.OnClickListener() {
            public void onClick(View v) {
                if (callback != null) callback.onClose();
            }
        });
        close.setContentDescription("关闭浮动窗口");

        if (toolbarHost == null) toolbarHost = (FrameLayout) root.findViewById(R.id.floatToolbarHost);
        if (toolbarHost != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(TOOLBAR_HEIGHT_DP));
            lp.gravity = Gravity.TOP;
            lp.leftMargin = dp(6);
            lp.rightMargin = dp(6);
            toolbarHost.addView(bar, lp);
        } else {
            // 兜底：绝不再塞回 mainRoot，否则又变成“嵌在浮窗里”
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(TOOLBAR_HEIGHT_DP));
            lp.gravity = Gravity.TOP;
            lp.leftMargin = dp(6);
            lp.rightMargin = dp(6);
            root.addView(bar, lp);
        }
        windowBar = bar;
        styleWindowBorder();
    }

    private TextView barAction(LinearLayout bar, String text, int color,
                               View.OnClickListener click) {
        // v283：浮窗功能栏直接使用全界面组件库的 YumiButton，和主界面按钮同一套圆角/按压态
        yumi.music.ui.YumiButton tv = new yumi.music.ui.YumiButton(ctx)
                .setVariant(yumi.music.ui.YumiButton.GHOST)
                .setCompact(true)
                .setLabel(text);
        tv.setTextColor(color);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(7), 0, dp(7), 0);
        tv.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        bar.addView(tv, lp);
        return tv;
    }

    private void styleWindowBorder() {
        View border = root.findViewById(R.id.floatBorder);
        if (border == null) return;
        GradientDrawable bd = new GradientDrawable();
        bd.setColor(0x00000000);
        bd.setCornerRadius(dp(18));
        bd.setStroke(dp(1), (accent & 0xFFFFFF) | 0x4D000000);
        border.setBackgroundDrawable(bd);
    }

    // ================= 横屏 / 手机版外壳 =================

    private void buildCarLayout() {
        if (headerBar != null) headerBar.setVisibility(View.VISIBLE);
        if (mainContent != null) {
            mainContent.setVisibility(View.VISIBLE);
            RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) mainContent.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.leftMargin = dp(14);
            lp.rightMargin = dp(14);
            lp.topMargin = 0;
            lp.bottomMargin = dp(6);
            lp.addRule(RelativeLayout.BELOW, R.id.headerBar);
            lp.addRule(RelativeLayout.ABOVE, R.id.layout_play_control);
            mainContent.setLayoutParams(lp);
        }
        rebuildCarDock();
    }

    private void buildPhoneShell() {
        if (headerBar != null) headerBar.setVisibility(View.GONE);
        if (layoutLeftPlayer != null) layoutLeftPlayer.setVisibility(View.GONE);
        if (mainContent == null) return;

        LinearLayout shell = new LinearLayout(ctx);
        shell.setOrientation(LinearLayout.VERTICAL);
        yumi.music.store.SkinStore.Skin sk = new yumi.music.store.SkinStore(ctx).getSkin();
        shell.setBackgroundColor(sk.panel);

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), 0, dp(8), 0);

        ImageView menu = new ImageView(ctx);
        menu.setScaleType(ImageView.ScaleType.FIT_CENTER);
        menu.setImageBitmap(IconFactory.icon(IconFactory.MENU, accent, dp(21)));
        menu.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { switchTab(TAB_MINE); }
        });
        top.addView(menu, new LinearLayout.LayoutParams(dp(36), dp(36)));

        TextView logo = new TextView(ctx);
        logo.setText("YUMI");
        logo.setTextSize(20);
        logo.setGravity(Gravity.CENTER);
        logo.setSingleLine(true);
        logo.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        logo.setTextColor(accent);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        top.addView(logo, llp);
        phoneLogo = logo;

        ImageView search = new ImageView(ctx);
        search.setScaleType(ImageView.ScaleType.FIT_CENTER);
        search.setImageBitmap(IconFactory.icon(IconFactory.SEARCH, accent, dp(20)));
        search.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showSearch(); }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(36), dp(36));
        slp.rightMargin = dp(2);
        top.addView(search, slp);

        ImageView close = new ImageView(ctx);
        close.setScaleType(ImageView.ScaleType.FIT_CENTER);
        close.setImageBitmap(IconFactory.icon(IconFactory.CLOSE,
                light ? 0x99000000 : 0xB3FFFFFF, dp(20)));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (callback != null) callback.onClose();
            }
        });
        top.addView(close, new LinearLayout.LayoutParams(dp(36), dp(36)));
        phoneTop = top;

        shell.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));

        View line = new View(ctx);
        line.setBackgroundColor(light ? 0x14000000 : 0x14FFFFFF);
        shell.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        FrameLayout host = new FrameLayout(ctx);
        detach(mainContent);
        mainContent.setVisibility(View.VISIBLE);
        mainContent.setPadding(dp(14), dp(6), dp(14), dp(4));
        host.addView(mainContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shell.addView(host, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        detach(dock);
        dock.setVisibility(View.VISIBLE);
        dock.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(74)));
        ((LinearLayout.LayoutParams) dock.getLayoutParams()).leftMargin = dp(8);
        ((LinearLayout.LayoutParams) dock.getLayoutParams()).rightMargin = dp(8);
        ((LinearLayout.LayoutParams) dock.getLayoutParams()).topMargin = dp(4);
        ((LinearLayout.LayoutParams) dock.getLayoutParams()).bottomMargin = dp(4);
        buildPhoneDock();
        shell.addView(dock);

        phoneNav = new LinearLayout(ctx);
        phoneNav.setOrientation(LinearLayout.HORIZONTAL);
        phoneNav.setGravity(Gravity.CENTER);
        phoneNav.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable navBg = new GradientDrawable();
        navBg.setColor(sk.panel);
        phoneNav.setBackgroundDrawable(navBg);
        buildPhoneNav();
        shell.addView(phoneNav, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        if (shell.getParent() instanceof ViewGroup) {
            ((ViewGroup) shell.getParent()).removeView(shell);
        }
        mainRoot.addView(shell, 0, new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        phoneShell = shell;
    }

    private void buildPhoneDock() {
        if (dock == null) return;
        View art = dock.findViewById(R.id.artArea);
        LinearLayout prog = (LinearLayout) dock.findViewById(R.id.dockProgressRow);
        LinearLayout ctrl = (LinearLayout) dock.findViewById(R.id.dockCtrlRow);
        View status = tvStatus;
        View brand = tvBrand;
        detach(art);
        detach(tvTitle);
        detach(tvArtist);
        detach(prog);
        detach(ctrl);
        detach(status);
        detach(brand);

        dock.removeAllViews();
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setPadding(dp(10), dp(6), dp(8), dp(4));
        GradientDrawable bg = new GradientDrawable();
        yumi.music.store.SkinStore.Skin sk = new yumi.music.store.SkinStore(ctx).getSkin();
        bg.setColor(sk.panel);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), light ? 0x22000000 : 0x1FFFFFFF);
        dock.setBackgroundDrawable(bg);
        dock.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (callback != null) callback.onOpenApp("play");
            }
        });

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (art != null) {
            art.setBackgroundResource(R.drawable.bg_cover_sq);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(42), dp(42));
            ap.rightMargin = dp(10);
            row.addView(art, ap);
        }
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        if (tvTitle != null) {
            tvTitle.setTextSize(13.5f);
            tvTitle.setGravity(Gravity.LEFT);
            tvTitle.setMaxLines(1);
            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(tvTitle, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (tvArtist != null) {
            tvArtist.setTextSize(10.5f);
            tvArtist.setGravity(Gravity.LEFT);
            tvArtist.setMaxLines(1);
            tvArtist.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(tvArtist, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (tvStatus != null) tvStatus.setVisibility(View.GONE);
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (ctrl != null) {
            ctrl.removeAllViews();
            ctrl.setOrientation(LinearLayout.HORIZONTAL);
            ctrl.setGravity(Gravity.CENTER_VERTICAL);
            View[] controls = {btnPrev, btnPlay, btnNext};
            int[] sizes = {30, 42, 30};
            for (int i = 0; i < controls.length; i++) {
                View v = controls[i];
                detach(v);
                if (v == null) continue;
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                        dp(sizes[i]), dp(sizes[i]));
                p.leftMargin = dp(3);
                ctrl.addView(v, p);
            }
            row.addView(ctrl, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        dock.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (prog != null) {
            prog.setPadding(0, 0, 0, 0);
            if (tvTime != null) tvTime.setTextSize(9);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(14));
            pp.topMargin = dp(1);
            dock.addView(prog, pp);
        }
        applyPlayerIcons();
    }

    private void buildPhoneNav() {
        int[] icons = {IconFactory.DISCOVER, IconFactory.PLAYLIST, IconFactory.RADIO,
                IconFactory.ARTIST, IconFactory.MINE};
        String[] names = {"推荐", "歌单", "电台", "歌手", "我的"};
        phoneNavIcons = new ImageView[names.length];
        phoneNavLabels = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int tab = i;
            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClickable(true);
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { switchTab(tab); }
            });
            ImageView ic = new ImageView(ctx);
            ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
            item.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));
            phoneNavIcons[i] = ic;
            TextView label = new TextView(ctx);
            label.setTextSize(10);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(2);
            item.addView(label, tlp);
            phoneNavLabels[i] = label;
            phoneNav.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
    }

    // ================= Tab / 内容 =================

    private void switchTab(int tab) {
        ++loadSeq; // 切到无需联网的页面时，同样丢弃旧歌单的回调。
        currentTab = tab;
        detailMode = false;
        if (btnBack != null) btnBack.setVisibility(View.GONE);
        if (mainContent != null) mainContent.setVisibility(View.VISIBLE);
        hide(minePanel);
        hide(gridView);
        hide(listView);
        hide(loadingView);
        hide(scrollCats);
        hide(scrollArtistCats);
        hide(mineBar);
        if (tvListTitle != null) tvListTitle.setTextSize(phoneMode ? 19 : 26);
        highlightTabs();

        if (tab == TAB_RECOMMEND) {
            showList();
            if (tvListTitle != null) {
                String date = new java.text.SimpleDateFormat("M月d日").format(new java.util.Date());
                tvListTitle.setText("今日为你推荐 · " + date);
            }
            if (songs.size() > 0) {
                songAdapter.notifyDataSetChanged();
            } else {
                loadToplist();
            }
        } else if (tab == TAB_PLAYLIST) {
            showGrid();
            if (tvListTitle != null) tvListTitle.setText("热门歌单");
            if (scrollCats != null) scrollCats.setVisibility(View.VISIBLE);
            loadPlaylists(playlistCat);
        } else if (tab == TAB_DJ) {
            showGrid();
            if (tvListTitle != null) tvListTitle.setText("推荐电台");
            loadDj();
        } else if (tab == TAB_ARTIST) {
            showGrid();
            if (tvListTitle != null) tvListTitle.setText("歌手 · " + ARTIST_CATS[artistCat][0]);
            if (scrollArtistCats != null) scrollArtistCats.setVisibility(View.VISIBLE);
            loadArtists(artistCat);
        } else if (tab == TAB_MINE) {
            hide(listView);
            hide(gridView);
            if (minePanel != null) minePanel.setVisibility(View.VISIBLE);
            if (tvListTitle != null) tvListTitle.setText("我的");
            refreshMineCounts();
        }
        AccentSkin.apply(mainRoot, accent);
        applyThemeBasics();
    }

    private void showList() {
        hide(gridView);
        hide(minePanel);
        if (listView != null) listView.setVisibility(View.VISIBLE);
        if (frameContent != null) frameContent.setVisibility(View.VISIBLE);
        if (listView != null) listView.setAdapter(songAdapter);
        syncLocateButtons();
    }

    private void showGrid() {
        hide(listView);
        hide(minePanel);
        if (gridView != null) gridView.setVisibility(View.VISIBLE);
        if (frameContent != null) frameContent.setVisibility(View.VISIBLE);
        if (gridView != null) gridView.setAdapter(gridAdapter);
        syncLocateButtons();
    }

    // ================= 数据加载 =================

    private void loadToplist() {
        final int seq = ++loadSeq;
        if (tvListTitle != null) tvListTitle.setText("今日为你推荐 · 加载中…");
        if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            public void run() {
                try {
                    final List<Song> r = Api.getToplistSongs();
                    ui.post(new Runnable() {
                        public void run() {
                            if (released || seq != loadSeq) return;
                            hide(loadingView);
                            songs.clear();
                            if (r != null) songs.addAll(r);
                            songAdapter.notifyDataSetChanged();
                            if (tvListTitle != null) {
                                tvListTitle.setText("今日为你推荐 · " + songs.size() + " 首");
                            }
                            syncPlaying();
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            if (!released && seq == loadSeq) {
                                hide(loadingView);
                                if (tvListTitle != null) tvListTitle.setText("推荐加载失败，点重试");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private void loadPlaylists(final String cat) {
        final int seq = ++loadSeq;
        if (tvListTitle != null) tvListTitle.setText(cat.length() == 0 ? "热门歌单 · 加载中…" : cat + "歌单 · 加载中…");
        new Thread(new Runnable() {
            public void run() {
                try {
                    final List<CatalogItem> r = cat.length() == 0
                            ? Api.getHotPlaylists(24) : Api.getPlaylistByCat(cat, 24);
                    ui.post(new Runnable() {
                        public void run() {
                            if (released || seq != loadSeq) return;
                            gridMode = 0;
                            catalogs.clear();
                            if (r != null) catalogs.addAll(r);
                            gridAdapter.setCatalogs(catalogs);
                            if (tvListTitle != null) {
                                tvListTitle.setText(cat.length() == 0 ? "热门歌单" : cat + "歌单");
                            }
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            if (!released && seq == loadSeq && tvListTitle != null) {
                                tvListTitle.setText("歌单加载失败，点分类重试");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private void loadDj() {
        final int seq = ++loadSeq;
        if (tvListTitle != null) tvListTitle.setText("推荐电台 · 加载中…");
        new Thread(new Runnable() {
            public void run() {
                try {
                    final List<CatalogItem> r = Api.getDjRecommend(24);
                    ui.post(new Runnable() {
                        public void run() {
                            if (released || seq != loadSeq) return;
                            gridMode = 0;
                            catalogs.clear();
                            if (r != null) catalogs.addAll(r);
                            gridAdapter.setCatalogs(catalogs);
                            if (tvListTitle != null) tvListTitle.setText("推荐电台");
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            if (!released && seq == loadSeq && tvListTitle != null) {
                                tvListTitle.setText("电台加载失败，点电台 Tab 重试");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private void loadArtists(final int idx) {
        final int seq = ++loadSeq;
        final int safe = Math.max(0, Math.min(idx, ARTIST_CATS.length - 1));
        if (tvListTitle != null) tvListTitle.setText("歌手 · " + ARTIST_CATS[safe][0] + " · 加载中…");
        new Thread(new Runnable() {
            public void run() {
                try {
                    final List<ArtistItem> r = Api.getArtists(
                            ARTIST_CATS[safe][1], ARTIST_CATS[safe][2], 50);
                    ui.post(new Runnable() {
                        public void run() {
                            if (released || seq != loadSeq) return;
                            gridMode = 1;
                            artists.clear();
                            if (r != null) artists.addAll(r);
                            gridAdapter.setArtists(artists);
                            if (tvListTitle != null) {
                                tvListTitle.setText("歌手 · " + ARTIST_CATS[safe][0]
                                        + " (" + artists.size() + ")");
                            }
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            if (!released && seq == loadSeq && tvListTitle != null) {
                                tvListTitle.setText("歌手加载失败，点分类重试");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    // ================= 分类 / 详情 =================

    private void buildPlaylistCats() {
        if (linearCats == null) return;
        linearCats.removeAllViews();
        for (int i = 0; i < PLAYLIST_CATS.length; i++) {
            final int idx = i;
            TextView tv = new TextView(ctx);
            tv.setText(PLAYLIST_CATS[i]);
            tv.setTextSize(15);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(14), dp(8), dp(14), dp(8));
            if (i == 0) {
                tv.setBackgroundDrawable(accentBg());
                tv.setTextColor(0xFFFFFFFF);
            } else {
                tv.setBackgroundResource(R.drawable.bg_input_sel);
                tv.setTextColor(accent);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    refreshCatBar(linearCats, idx);
                    playlistCat = idx == 0 ? "" : PLAYLIST_CATS[idx];
                    loadPlaylists(playlistCat);
                }
            });
            linearCats.addView(tv);
        }
    }

    private void buildArtistCats() {
        if (linearArtistCats == null) return;
        linearArtistCats.removeAllViews();
        for (int i = 0; i < ARTIST_CATS.length; i++) {
            final int idx = i;
            TextView tv = new TextView(ctx);
            tv.setText(ARTIST_CATS[i][0]);
            tv.setTextSize(15);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(14), dp(8), dp(14), dp(8));
            if (i == 0) {
                tv.setBackgroundDrawable(accentBg());
                tv.setTextColor(0xFFFFFFFF);
            } else {
                tv.setBackgroundResource(R.drawable.bg_input_sel);
                tv.setTextColor(accent);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    refreshCatBar(linearArtistCats, idx);
                    artistCat = idx;
                    loadArtists(idx);
                }
            });
            linearArtistCats.addView(tv);
        }
    }

    private void refreshCatBar(LinearLayout bar, int selected) {
        if (bar == null) return;
        for (int i = 0; i < bar.getChildCount(); i++) {
            View v = bar.getChildAt(i);
            if (!(v instanceof TextView)) continue;
            TextView tv = (TextView) v;
            if (i == selected) {
                tv.setBackgroundDrawable(accentBg());
                tv.setTextColor(0xFFFFFFFF);
                tv.setTypeface(null, android.graphics.Typeface.BOLD);
            } else {
                tv.setBackgroundResource(R.drawable.bg_input_sel);
                tv.setTextColor(accent);
                tv.setTypeface(null, android.graphics.Typeface.NORMAL);
            }
        }
    }

    private void openCatalog(final CatalogItem item) {
        if (item == null) return;
        detailMode = true;
        if (tvListTitle != null) tvListTitle.setText(item.name + " · 加载中…");
        final int seq = ++loadSeq;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final List<Song> r = item.type == 2
                            ? Api.getDjPrograms(item.id, 50)
                            : Api.getPlaylistDetail(item.id);
                    ui.post(new Runnable() {
                        public void run() {
                            if (released || seq != loadSeq) return;
                            songs.clear();
                            if (r != null) songs.addAll(r);
                            songAdapter.notifyDataSetChanged();
                            showList();
                            if (tvListTitle != null) tvListTitle.setText(item.name + " · " + songs.size() + " 首");
                            if (btnBack != null) btnBack.setVisibility(View.VISIBLE);
                            if (svc != null && songs.size() > 0) {
                                svc.setList(songs);
                                svc.playIndex(0, true);
                                syncPlaying();
                            }
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            if (!released && seq == loadSeq && tvListTitle != null) {
                                tvListTitle.setText("详情加载失败，点返回重试");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    /** v383：歌曲行「歌手」小按钮 —— 悬浮窗内按歌手名进入歌手页。 */
    private void openArtistByName(final String rawName) {
        final String name = cleanArtistName(rawName);
        if (name.length() == 0) return;
        if (tvListTitle != null) tvListTitle.setText("正在查找歌手 " + name + "…");
        final int seq = ++loadSeq;
        new Thread(new Runnable() {
            public void run() {
                ArtistItem hit = null;
                try {
                    List<ArtistItem> list = Api.searchArtists(name);
                    for (int i = 0; i < list.size(); i++) {
                        ArtistItem it = list.get(i);
                        if (it.name != null && it.name.equalsIgnoreCase(name)) { hit = it; break; }
                    }
                    if (hit == null && !list.isEmpty()) hit = list.get(0);
                } catch (Throwable ignored) { }
                final ArtistItem resolved = hit == null ? new ArtistItem(0, name, "", 0, 0) : hit;
                ui.post(new Runnable() {
                    public void run() {
                        if (released || seq != loadSeq) return;
                        openArtist(resolved);
                    }
                });
            }
        }).start();
    }

    private String cleanArtistName(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.length() == 0 || s.contains("未知") || s.contains("Various")) return "";
        int cut = s.indexOf('/');
        int cut2 = s.indexOf('、');
        if (cut2 >= 0 && (cut < 0 || cut2 < cut)) cut = cut2;
        if (cut > 0) s = s.substring(0, cut).trim();
        return s;
    }

    private void openArtist(final ArtistItem item) {
        if (item == null) return;
        detailMode = true;
        if (tvListTitle != null) tvListTitle.setText(item.name + " · 加载中…");
        final int seq = ++loadSeq;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final List<Song> r = Api.getArtistHotSongs(item.id);
                    ui.post(new Runnable() {
                        public void run() {
                            if (released || seq != loadSeq) return;
                            songs.clear();
                            if (r != null) songs.addAll(r);
                            songAdapter.notifyDataSetChanged();
                            showList();
                            if (tvListTitle != null) tvListTitle.setText(item.name + " · " + songs.size() + " 首");
                            if (btnBack != null) btnBack.setVisibility(View.VISIBLE);
                            if (svc != null && songs.size() > 0) {
                                svc.setList(songs);
                                svc.playIndex(0, true);
                                syncPlaying();
                            }
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            if (!released && seq == loadSeq && tvListTitle != null) {
                                tvListTitle.setText("歌手歌曲加载失败，点返回重试");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private void showPlaylistPanel() {
        if (layoutPlaylist == null) return;
        ListView rv = (ListView) mainRoot.findViewById(R.id.rvPlaylist);
        if (rv != null) {
            final List<Song> list = svc == null ? new ArrayList<Song>() : svc.getList();
            SongAdapter adapter = new SongAdapter(list);
            adapter.setAccent(accent);
            adapter.setFavorites(favSet());
            adapter.setArtistListener(new SongAdapter.ArtistListener() {
                public void onArtist(Song song, String artistName, int position) {
                    if (artistName != null && artistName.length() > 0) openArtistByName(artistName);
                }
            });
            rv.setAdapter(adapter);
            final int[] playing = {svc == null ? -1 : svc.getIndex()};
            adapter.setPlayingIndex(playing[0]);
            rv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    if (svc != null && position < list.size()) {
                        svc.playIndex(position, true);
                        hide(layoutPlaylist);
                        syncPlaying();
                    }
                }
            });
        }
        layoutPlaylist.setVisibility(View.VISIBLE);
        layoutPlaylist.bringToFront();
        View close = mainRoot.findViewById(R.id.btnPlaylistClose);
        if (close != null) close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { hide(layoutPlaylist); }
        });
        View clear = mainRoot.findViewById(R.id.btnPlaylistClear);
        if (clear != null) clear.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (svc != null) svc.clearList();
                hide(layoutPlaylist);
            }
        });
        TextView title = (TextView) mainRoot.findViewById(R.id.tvPlaylistTitle);
        if (title != null && svc != null) {
            title.setText("播放列表 · " + svc.getList().size() + " 首");
        }
        syncLocateButtons();
    }

    // ================= 播放状态 / 主题 =================

    private void syncFavAdapter() {
        if (songAdapter != null) songAdapter.setFavorites(favSet());
        if (searchAdapter != null) searchAdapter.setFavorites(favSet());
    }

    private java.util.Set<Long> favSet() {
        java.util.Set<Long> set = new java.util.HashSet<Long>();
        if (favorites != null) {
            for (Song s : favorites.getAll()) set.add(Long.valueOf(s.id));
        }
        return set;
    }

    // ===== v391：悬浮窗歌曲列表定位当前播放 =====
    private void setupLocateButtons() {
        btnLocateMain = (ImageView) mainRoot.findViewById(R.id.btnLocateMain);
        btnLocateSearch = (ImageView) mainRoot.findViewById(R.id.btnLocateSearch);
        btnLocatePlaylist = (ImageView) mainRoot.findViewById(R.id.btnLocatePlaylist);
        if (btnLocateMain != null) {
            btnLocateMain.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    locateInList(listView, songs, songAdapter);
                }
            });
        }
        if (btnLocateSearch != null) {
            btnLocateSearch.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    locateInList(searchList, searchResults, searchAdapter);
                }
            });
        }
        if (btnLocatePlaylist != null) {
            btnLocatePlaylist.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    ListView rv = (ListView) mainRoot.findViewById(R.id.rvPlaylist);
                    SongAdapter ad = rv != null && rv.getAdapter() instanceof SongAdapter
                            ? (SongAdapter) rv.getAdapter() : null;
                    locateInList(rv, ad == null ? null : ad.getData(), ad);
                }
            });
        }
        locateAccent = -1;
        syncLocateButtons();
    }

    private void locateInList(ListView lv, List<Song> data, SongAdapter adapter) {
        Song cur = svc == null ? null : svc.getCurrentSong();
        if (cur == null) {
            android.widget.Toast.makeText(ctx, "当前没有正在播放的歌曲", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (lv == null || data == null || data.isEmpty()) {
            android.widget.Toast.makeText(ctx, "当前列表为空", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        int idx = locateIndex(data, cur);
        if (idx < 0) {
            android.widget.Toast.makeText(ctx, "当前列表里没有正在播放的歌曲", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (adapter != null) adapter.setPlayingIndex(idx);
        lv.setSelection(idx);
        try {
            lv.smoothScrollToPositionFromTop(idx, dp(56), 240);
        } catch (Throwable ignored) {
            lv.setSelection(idx);
        }
    }

    private int locateIndex(List<Song> list, Song cur) {
        if (list == null || cur == null) return -1;
        for (int i = 0; i < list.size(); i++) {
            Song s = list.get(i);
            if (s == null) continue;
            if (cur.id > 0 && s.id == cur.id) return i;
            if (cur.id <= 0 && s.id <= 0
                    && safeText(s.name).equalsIgnoreCase(safeText(cur.name))
                    && safeText(s.artist).equalsIgnoreCase(safeText(cur.artist))) return i;
        }
        return -1;
    }

    private static String safeText(String s) {
        return s == null ? "" : s.trim();
    }

    private void syncLocateButtons() {
        if (btnLocateMain == null) return;
        boolean searchVisible = layoutSearchOverlay != null
                && layoutSearchOverlay.getVisibility() == View.VISIBLE;
        boolean playlistVisible = layoutPlaylist != null
                && layoutPlaylist.getVisibility() == View.VISIBLE;
        boolean mainShow = listView != null && listView.getVisibility() == View.VISIBLE
                && songAdapter != null && songAdapter.getCount() > 0
                && !searchVisible && !playlistVisible;
        boolean searchShow = searchVisible && searchAdapter != null
                && searchAdapter.getCount() > 0;
        ListView rv = (ListView) mainRoot.findViewById(R.id.rvPlaylist);
        boolean playlistShow = playlistVisible && rv != null
                && rv.getAdapter() != null && rv.getAdapter().getCount() > 0;
        btnLocateMain.setVisibility(mainShow ? View.VISIBLE : View.GONE);
        if (btnLocateSearch != null)
            btnLocateSearch.setVisibility(searchShow ? View.VISIBLE : View.GONE);
        if (btnLocatePlaylist != null)
            btnLocatePlaylist.setVisibility(playlistShow ? View.VISIBLE : View.GONE);
        if (locateAccent != accent) {
            locateAccent = accent;
            styleLocateButton(btnLocateMain);
            styleLocateButton(btnLocateSearch);
            styleLocateButton(btnLocatePlaylist);
        }
    }

    private void styleLocateButton(ImageView iv) {
        if (iv == null) return;
        int sz = dp(30);
        android.view.ViewGroup.LayoutParams lp = iv.getLayoutParams();
        if (lp != null && lp.height > 0) sz = lp.height;
        iv.setBackgroundDrawable(null);
        iv.setImageBitmap(IconFactory.iconGhost(IconFactory.LOCATE, accent, sz));
    }

    private void syncPlaying() {
        int idx = svc == null ? -1 : locateIndex(songs, svc.getCurrentSong());
        if (songAdapter != null) songAdapter.setPlayingIndex(idx);
        updatePlayer();
        syncLocateButtons();
    }

    private void applyPlayerIcons() {
        int size = dp(phoneMode ? 26 : 30);
        if (btnFav != null) {
            boolean f = false;
            Song s = svc == null ? null : svc.getCurrentSong();
            if (s != null && favorites != null) f = favorites.isFav(s.id);
            btnFav.setImageBitmap(IconFactory.heart(
                    f ? accent : (0x66000000 | (accent & 0xFFFFFF)), size, f));
        }
        if (btnPrev != null) btnPrev.setImageBitmap(IconFactory.iconGhost(IconFactory.PREV, accent, size));
        if (btnNext != null) btnNext.setImageBitmap(IconFactory.iconGhost(IconFactory.NEXT, accent, size));
        if (btnMode != null) {
            int m = svc == null ? MusicService.MODE_LIST : svc.getMode();
            int icon = m == MusicService.MODE_SHUFFLE ? IconFactory.SHUFFLE
                    : (m == MusicService.MODE_SINGLE ? IconFactory.REPEAT_ONE : IconFactory.ORDER);
            btnMode.setImageBitmap(IconFactory.iconGhost(icon, accent, size));
        }
        if (btnPlaylist != null) btnPlaylist.setImageBitmap(IconFactory.iconGhost(IconFactory.LIST, accent, size));
        if (btnPlay != null) {
            int playSize = dp(phoneMode ? 42 : 34);
            GradientDrawable pg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{IconFactory.brighten(accent, 0.72f), accent});
            pg.setShape(GradientDrawable.OVAL);
            btnPlay.setBackgroundDrawable(pg);
            btnPlay.setImageBitmap(IconFactory.iconGhost(
                    (svc != null && svc.isPlaying()) ? IconFactory.PAUSE : IconFactory.PLAY,
                    0xFFFFFFFF, playSize));
        }
    }

    private void updatePlayer() {
        Song s = svc == null ? null : svc.getCurrentSong();
        String titleText = s == null ? "YUMI MUSIC" : s.name;
        String artistText = s == null ? "横屏车载音乐" : (s.artist == null ? "" : s.artist);
        // v386：只在文本变化时 setText，避免 600ms 定时刷新引发整窗闪烁。
        if (tvTitle != null && !titleText.contentEquals(tvTitle.getText())) tvTitle.setText(titleText);
        if (tvArtist != null && !artistText.contentEquals(tvArtist.getText())) tvArtist.setText(artistText);
        if (tvBrand != null && !"YUMI MUSIC".contentEquals(tvBrand.getText())) {
            tvBrand.setTextColor(IconFactory.brighten(accent, 0.78f));
            tvBrand.setText("YUMI MUSIC");
        }
        if (tvTime != null && svc != null) {
            String timeText = msText(svc.getPosition()) + "/" + msText(svc.getDuration());
            if (!timeText.contentEquals(tvTime.getText())) tvTime.setText(timeText);
        }
        if (imgCover != null) {
            String pic = s == null ? "" : (s.picUrl == null ? "" : s.picUrl);
            if (pic.length() > 0) {
                if (!pic.equals(lastCoverUrl)) {
                    lastCoverUrl = pic;
                    CoverCache.load(pic, new CoverCache.Callback() {
                        public void onResult(final Bitmap bmp) {
                            ui.post(new Runnable() {
                                public void run() {
                                    if (!released && imgCover != null && bmp != null) {
                                        imgCover.setImageBitmap(CoverCache.rounded(bmp, dp(12)));
                                    }
                                }
                            });
                        }
                    });
                }
            } else if (!lastCoverUrl.equals("__DEFAULT__")) {
                lastCoverUrl = "__DEFAULT__";
                int size = phoneMode ? dp(42) : dp(64);
                imgCover.setImageBitmap(CoverCache.rounded(
                        IconFactory.defaultCover(accent, size), dp(12)));
            }
        }
        if (seekBar != null && svc != null) {
            int dur = svc.getDuration();
            int max = Math.max(dur, 1);
            if (seekBar.getMax() != max) seekBar.setMax(max);
            if (!userSeeking) seekBar.setProgress(Math.max(0, Math.min(svc.getPosition(), max)));
        }
        boolean favNow = s != null && favorites != null && favorites.isFav(s.id);
        String key = (s == null ? "0" : String.valueOf(s.id)) + "|"
                + (svc != null && svc.isPlaying() ? "1" : "0") + "|"
                + (svc == null ? "0" : svc.getMode()) + "|" + (favNow ? "1" : "0")
                + "|" + phoneMode;
        if (!key.equals(lastPlayerKey)) {
            lastPlayerKey = key;
            applyPlayerIcons();
        }
        if (minePanel != null && minePanel.getVisibility() == View.VISIBLE) refreshMineCounts();
    }

    /** 由 MusicService.floatTick 每 600ms 调用 */
    public void tick() {
        if (released) return;
        updatePlayer();
    }

    // ================= 我的 =================

    private void refreshMineCounts() {
        if (minePanel == null) return;
        View content = mainRoot.findViewById(R.id.mineContent);
        if (content != null) content.setVisibility(View.VISIBLE);
        View profile = mainRoot.findViewById(R.id.mineRowProfile);
        if (profile != null) profile.setVisibility(View.GONE);

        // v386：每 600ms 只改真正变化的数字，避免整块「我的」反复布局导致车机亮度闪。
        int favCount = favorites == null ? 0 : favorites.getAll().size();
        int recentCount = recently == null ? 0 : recently.getAll().size();
        String mineKey = favCount + "|" + recentCount;
        TextView acc = (TextView) mainRoot.findViewById(R.id.tvMineAccount);
        if (acc != null && !"账号：未登录".contentEquals(acc.getText())) acc.setText("账号：未登录");
        if (mineKey.equals(lastMineKey)) return;
        lastMineKey = mineKey;
        TextView fav = (TextView) mainRoot.findViewById(R.id.tvMineFavCount);
        if (fav != null) fav.setText(favCount + "首");
        TextView recent = (TextView) mainRoot.findViewById(R.id.tvMineRecentCount);
        if (recent != null) recent.setText(recentCount + "首");
        if (mineActionsBound) return;
        mineActionsBound = true;
        View login = mainRoot.findViewById(R.id.btnMineLogin);
        if (login != null) login.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (callback != null) callback.onOpenApp("login");
            }
        });
        View favRow = mainRoot.findViewById(R.id.mineRowFav);
        if (favRow != null) favRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openFavorites(); }
        });
        View recentRow = mainRoot.findViewById(R.id.mineRowRecent);
        if (recentRow != null) recentRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openRecent(); }
        });
        View localRow = mainRoot.findViewById(R.id.mineRowLocal);
        if (localRow != null) localRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openAppPage("local"); }
        });
        View sleepRow = mainRoot.findViewById(R.id.mineRowSleep);
        if (sleepRow != null) sleepRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openAppPage("sleep"); }
        });
    }

    private void openFavorites() {
        List<Song> list = favorites == null ? new ArrayList<Song>() : favorites.getAll();
        showSongs(list, "我的收藏 · " + list.size() + " 首");
    }

    private void openRecent() {
        List<Song> list = recently == null ? new ArrayList<Song>() : recently.getAll();
        showSongs(list, "最近播放 · " + list.size() + " 首");
    }

    private void showSongs(List<Song> list, String title) {
        ++loadSeq;
        detailMode = true;
        songs.clear();
        if (list != null) songs.addAll(list);
        songAdapter.notifyDataSetChanged();
        showList();
        if (tvListTitle != null) tvListTitle.setText(title);
        if (btnBack != null) btnBack.setVisibility(View.VISIBLE);
        // 浏览收藏或最近播放不应替换正在播放的队列；真正点歌时再 setList。
        if (svc != null) syncPlaying();
    }

    private void openAppPage(String page) {
        if (callback != null) callback.onOpenApp(page);
    }

    // ================= 主题 / 工具 =================

    private void applyThemeBasics() {
        if (tvListTitle != null) tvListTitle.setTextColor(light ? 0xFF202124 : 0xFFFFFFFF);
        if (tvTitle != null) tvTitle.setTextColor(light ? 0xFF202124 : 0xFFFFFFFF);
        if (tvArtist != null) tvArtist.setTextColor(light ? 0xFF5F6368 : 0xB3FFFFFF);
        if (tvTime != null) tvTime.setTextColor(light ? 0x99000000 : 0x99FFFFFF);
        if (btnBack != null) btnBack.setTextColor(accent);
        if (tvTabRecommend != null) tvTabRecommend.setTextColor(
                currentTab == 0 ? accent : (light ? 0x99000000 : 0xB3FFFFFF));
        syncLocateButtons();
    }

    private GradientDrawable accentBg() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{accent, IconFactory.brighten(accent, 0.72f)});
        g.setCornerRadius(dp(8));
        return g;
    }

    private int dp(int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    private String msText(int ms) {
        if (ms <= 0) return "0:00";
        int sec = ms / 1000;
        int m = sec / 60;
        int s = sec % 60;
        return m + ":" + (s < 10 ? "0" + s : String.valueOf(s));
    }
}

