package yumi.music;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.widget.Toast;

import androidx.core.content.res.ResourcesCompat;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import yumi.music.model.Song;

/**
 * 站外分享。
 *
 * 1) 分享链接先走 TinyURL 生成短链，再交给系统分享；
 * 2) 分享海报由本地 Canvas 生成，包含歌曲/歌单和 YUMI MUSIC 推荐信息、下载二维码；
 * 3) 所有图片走 ShareProvider，避免 Android 7 的 file:// 崩溃。
 */
public class ShareUtil {

    public static final String DOWNLOAD_URL =
            "https://github.com/z915088581/yumi-music-android/releases/latest";
    public static final String HOME = DOWNLOAD_URL;
    public static final String SHARE_BASE =
            "https://z915088581.github.io/yumi-music-android/share/";
    private static final int SHARE_TRACK_LIMIT = 20;
    /** 只为前 3 首解析音频直链，避免歌单链接和分享耗时一起膨胀。 */
    private static final int SHARE_AUDIO_LIMIT = 3;
    private static final char FIELD = '\u001f';
    private static final char TRACK = '\u001e';

    private static final int INK = 0xFF0C0B0A;
    private static final int INK_SOFT = 0xFF141210;
    private static final int CREAM = 0xFFF4EEE4;
    private static final int CREAM_DIM = 0xFFAFA79B;
    private static final int CREAM_FAINT = 0xFF6E675E;
    private static final int CITRON = 0xFFDDF46A;
    private static final int EMBER = 0xFFFF7A55;
    private static final int SAGE = 0xFF8FB9AE;

    public interface ShareCallback {
        void onResult(boolean ok, String message);
    }

    public static String downloadUrl() {
        return DOWNLOAD_URL;
    }

    private static String oneLine(String value) {
        if (value == null) return "";
        return value.replace('\n', ' ')
                .replace('\r', ' ')
                .replace('\t', ' ')
                .replace(FIELD, ' ')
                .replace(TRACK, ' ')
                .trim();
    }

    private static String packedUrl(String payload) {
        String token = Base64.encodeToString(
                payload.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return SHARE_BASE + "?d=" + token;
    }

    /** 歌曲分享页：URL-safe Base64 压掉中文百分号编码；同时带上音源和网页可播地址。 */
    public static String songShareUrl(Song s) {
        return songShareUrl(s, null);
    }

    public static String songShareUrl(Song s, String audioUrl) {
        String name = s == null ? "" : oneLine(s.name);
        String artist = s == null ? "" : oneLine(s.artist);
        String source = s == null ? "" : oneLine(s.source);
        String id = songId(s);
        return packedUrl("s" + FIELD + name + FIELD + artist
                + FIELD + source + FIELD + id + FIELD + oneLine(audioUrl));
    }

    /** 歌单分享页：带歌单名、总数和前 20 首；前 3 首可附带网页播放直链。 */
    public static String playlistShareUrl(String name, List<Song> songs) {
        return playlistShareUrl(name, songs, null);
    }

    public static String playlistShareUrl(String name, List<Song> songs, List<String> audioUrls) {
        String title = name == null || name.trim().length() == 0 ? "我的歌单" : name.trim();
        int total = songs == null ? 0 : songs.size();
        StringBuilder payload = new StringBuilder("l")
                .append(FIELD).append(oneLine(title))
                .append(FIELD).append(total);
        if (songs != null) {
            int limit = Math.min(total, SHARE_TRACK_LIMIT);
            for (int i = 0; i < limit; i++) {
                Song s = songs.get(i);
                if (s == null || s.name == null || s.name.trim().length() == 0) continue;
                String audio = audioUrls != null && i < audioUrls.size() ? audioUrls.get(i) : "";
                payload.append(FIELD)
                        .append(oneLine(s.name))
                        .append(TRACK)
                        .append(oneLine(s.artist))
                        .append(TRACK)
                        .append(oneLine(s.source))
                        .append(TRACK)
                        .append(songId(s))
                        .append(TRACK)
                        .append(oneLine(audio));
            }
        }
        return packedUrl(payload.toString());
    }

    private static String songId(Song s) {
        if (s == null) return "";
        String id = s.sid != null && s.sid.length() > 0 ? s.sid : String.valueOf(s.id);
        return "0".equals(id) ? "" : oneLine(id);
    }

    /**
     * 分享页是 HTTPS 页面，浏览器不允许直接播放 http 音频。
     * 各音源 CDN 均支持 HTTPS，统一升级；失败时页面会退回网易云外链。
     */
    private static String webAudioUrl(Song s) {
        if (s == null || s.localPath != null && s.localPath.length() > 0) return "";
        try {
            String u = SourceHub.play(s, 0);
            if (u == null) return "";
            u = u.trim();
            if (u.startsWith("//")) u = "https:" + u;
            if (u.startsWith("http://")) u = "https://" + u.substring(7);
            return u.startsWith("https://") ? oneLine(u) : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static List<String> webAudioUrls(List<Song> songs) {
        List<String> out = new ArrayList<>();
        if (songs == null) return out;
        int limit = Math.min(songs.size(), SHARE_AUDIO_LIMIT);
        for (int i = 0; i < limit; i++) out.add(webAudioUrl(songs.get(i)));
        return out;
    }

    public static String songText(Song s) {
        if (s == null) return "我在用 YUMI 听歌，在线看看：" + songShareUrl(null);
        String name = s.name == null ? "这首歌" : s.name;
        String artist = s.artist == null ? "" : s.artist;
        return "我在 YUMI 听到《" + name + "》"
                + (artist.length() > 0 ? " - " + artist : "")
                + "，在线查看：" + songShareUrl(s);
    }

    public static String playlistText(String name, List<Song> songs) {
        String title = name == null || name.trim().length() == 0 ? "我的歌单" : name.trim();
        int total = songs == null ? 0 : songs.size();
        return "我在 YUMI 分享歌单《" + title + "》"
                + (total > 0 ? " · " + total + " 首" : "")
                + "，在线查看：" + playlistShareUrl(title, songs);
    }

    // ---------------------------------------------------------------- 链接分享

    public static void shareSongLink(Context c, Song s, ShareCallback callback) {
        String name = s == null ? "这首歌" : (s.name == null ? "这首歌" : s.name);
        String artist = s == null || s.artist == null ? "" : s.artist;
        String intro = "我在 YUMI 听到《" + name + "》"
                + (artist.length() > 0 ? " - " + artist : "") + "，在线查看：";
        final Song song = s;
        shareLinkAsync(c, name, intro, () -> songShareUrl(song, webAudioUrl(song)), callback);
    }

    public static void sharePlaylistLink(Context c, String name, List<Song> songs, ShareCallback callback) {
        String title = name == null || name.trim().length() == 0 ? "我的歌单" : name.trim();
        int total = songs == null ? 0 : songs.size();
        String intro = "我在 YUMI 分享歌单《" + title + "》"
                + (total > 0 ? " · " + total + " 首" : "") + "，在线查看：";
        final List<Song> list = songs;
        shareLinkAsync(c, "YUMI 歌单 · " + title, intro,
                () -> playlistShareUrl(title, list, webAudioUrls(list)), callback);
    }

    private interface LongUrlBuilder {
        String build();
    }

    private static void shareLinkAsync(
            final Context c,
            final String subject,
            final String intro,
            final LongUrlBuilder builder,
            final ShareCallback callback
    ) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            public void run() {
                String longUrl = builder.build();
                final String shortUrl = shortenUrl(longUrl);
                main.post(new Runnable() {
                    public void run() {
                        String finalUrl = shortUrl == null ? longUrl : shortUrl;
                        shareText(c, subject, intro + finalUrl);
                        if (callback != null) {
                            callback.onResult(true, shortUrl == null
                                    ? "短链接服务不可用，已使用原链接"
                                    : "短链接已生成");
                        }
                    }
                });
            }
        }, "yumi-share-link").start();
    }

    /**
     * 短链只接受真实带 alias 的 TinyURL，并且必须 301 到 YUMI 分享页。
     * 之前只看响应里是否包含 tinyurl.com，遇到服务端异常返回裸域名时会把
     * https://tinyurl.com 本身发出去，微信/QQ 打开就是 TinyURL 首页。
     */
    private static String shortenUrl(String url) {
        String encoded;
        try {
            encoded = Uri.encode(url);
        } catch (Throwable t) {
            return null;
        }
        String endpoint = "https://tinyurl.com/api-create.php?url=" + encoded;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setConnectTimeout(7_000);
            conn.setReadTimeout(7_000);
            conn.setRequestProperty("User-Agent", "YUMI-MUSIC/" + BuildConfig.VERSION_NAME);
            if (conn.getResponseCode() != 200) return null;
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
                if (sb.length() > 300) break;
            }
            reader.close();
            String shortUrl = sb.toString().trim();
            if (!shortUrl.matches("https://tinyurl\\.com/[A-Za-z0-9_-]+")) return null;
            if (!shortLinkResolves(shortUrl, url)) return null;
            return shortUrl;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 校验短链确实 301 到分享页，避免把短链服务首页当成分享链接。 */
    private static boolean shortLinkResolves(String shortUrl, String original) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(shortUrl).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(5_000);
            conn.setReadTimeout(5_000);
            conn.setRequestProperty("User-Agent", "YUMI-MUSIC/" + BuildConfig.VERSION_NAME);
            int code = conn.getResponseCode();
            String location = conn.getHeaderField("Location");
            if (code >= 300 && code < 400 && location != null) {
                String destination = Uri.decode(location);
                return destination.startsWith(SHARE_BASE) && destination.contains("d=");
            }
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
        return false;
    }

    private static void copyLinkAsync(
            final Context c,
            final String intro,
            final LongUrlBuilder builder,
            final ShareCallback callback
    ) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            public void run() {
                String longUrl = builder.build();
                final String shortUrl = shortenUrl(longUrl);
                main.post(new Runnable() {
                    public void run() {
                        String finalUrl = shortUrl == null ? longUrl : shortUrl;
                        try {
                            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("YUMI 分享", intro + finalUrl));
                            String message = shortUrl == null ? "短链生成失败，已复制分享页直链" : "短链接已复制";
                            Toast.makeText(c, message, Toast.LENGTH_SHORT).show();
                            if (callback != null) callback.onResult(true, message);
                        } catch (Throwable t) {
                            Toast.makeText(c, "复制失败", Toast.LENGTH_SHORT).show();
                            if (callback != null) callback.onResult(false, "复制失败");
                        }
                    }
                });
            }
        }, "yumi-copy-link").start();
    }

    public static void copySongShortLink(Context c, Song s, ShareCallback callback) {
        String name = s == null ? "这首歌" : (s.name == null ? "这首歌" : s.name);
        String artist = s == null || s.artist == null ? "" : s.artist;
        String intro = "我在 YUMI 听到《" + name + "》"
                + (artist.length() > 0 ? " - " + artist : "") + "，在线查看：";
        final Song song = s;
        copyLinkAsync(c, intro, () -> songShareUrl(song, webAudioUrl(song)), callback);
    }

    public static void copyPlaylistShortLink(Context c, String name, List<Song> songs, ShareCallback callback) {
        String title = name == null || name.trim().length() == 0 ? "我的歌单" : name.trim();
        int total = songs == null ? 0 : songs.size();
        String intro = "我在 YUMI 分享歌单《" + title + "》"
                + (total > 0 ? " · " + total + " 首" : "") + "，在线查看：";
        final List<Song> list = songs;
        copyLinkAsync(c, intro, () -> playlistShareUrl(title, list, webAudioUrls(list)), callback);
    }

    private static void shareText(Context c, String subject, String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, subject);
            i.putExtra(Intent.EXTRA_TEXT, text);
            Intent chooser = Intent.createChooser(i, "分享到");
            if (!(c instanceof Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(chooser);
        } catch (Throwable t) {
            Toast.makeText(c, "没有可用的分享应用", Toast.LENGTH_SHORT).show();
        }
    }

    public static void shareSong(Context c, Song s) {
        shareSongLink(c, s, null);
    }

    public static void sharePlaylist(Context c, String name, List<Song> songs) {
        sharePlaylistLink(c, name, songs, null);
    }

    // ---------------------------------------------------------------- 海报

    public static void shareSongPoster(Context c, Song s, ShareCallback callback) {
        sharePosterAsync(c, s, null, null, callback);
    }

    public static void sharePlaylistPoster(Context c, String name, List<Song> songs, ShareCallback callback) {
        sharePosterAsync(c, null, name, songs, callback);
    }

    private static void sharePosterAsync(
            final Context c,
            final Song song,
            final String listName,
            final List<Song> songs,
            final ShareCallback callback
    ) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            public void run() {
                final File f = buildSharePoster(c, song, listName, songs);
                main.post(new Runnable() {
                    public void run() {
                        if (f == null) {
                            if (callback != null) callback.onResult(false, "海报生成失败");
                            return;
                        }
                        boolean ok = sendImage(c, f, null, "海报已生成，选择应用发送", posterCaption());
                        if (callback != null) {
                            callback.onResult(ok, ok ? "海报已生成" : "打开分享面板失败");
                        }
                    }
                });
            }
        }, "yumi-share-poster").start();
    }

    /** 保留 MainActivity 旧分享菜单的入口。 */
    public static void posterTo(final Activity a, final Song s, final String pkg, final String label) {
        new Thread(new Runnable() {
            public void run() {
                final File f = buildSharePoster(a, s, null, null);
                a.runOnUiThread(new Runnable() {
                    public void run() {
                        if (f == null) {
                            Toast.makeText(a, "分享图生成失败", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        sendImage(a, f, pkg, label + " · 选择图片发送", posterCaption());
                    }
                });
            }
        }).start();
    }

    public static void wechatStatus(final Activity a, final Song s) {
        new Thread(new Runnable() {
            public void run() {
                final File f = buildSharePoster(a, s, null, null);
                a.runOnUiThread(new Runnable() {
                    public void run() {
                        if (f == null) {
                            Toast.makeText(a, "状态图生成失败", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        boolean ok = sendImage(a, f, "com.tencent.mm",
                                "微信状态图已生成，选择微信后到「状态」发布", posterCaption());
                        if (!ok) Toast.makeText(a, "状态图已生成，请用系统分享保存到相册", Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private static String posterCaption() {
        return "YUMI MUSIC · 液态玻璃音乐播放器\n多音源 · 歌单收藏 · 云账号同步";
    }

    private static boolean sendImage(Context c, File f, String pkg, String tip, String text) {
        try {
            Uri uri = ShareProvider.uriFor(f);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("image/png");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.putExtra(Intent.EXTRA_TEXT, text);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (pkg != null && pkg.length() > 0) {
                i.setPackage(pkg);
                try {
                    c.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Throwable ignored) {
                }
            }
            if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            Toast.makeText(c, tip, Toast.LENGTH_SHORT).show();
            return true;
        } catch (Throwable t) {
            try {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("image/png");
                i.putExtra(Intent.EXTRA_STREAM, ShareProvider.uriFor(f));
                i.putExtra(Intent.EXTRA_TEXT, text);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent chooser = Intent.createChooser(i, "分享图片");
                if (!(c instanceof Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(chooser);
                return true;
            } catch (Throwable t2) {
                return false;
            }
        }
    }

    // ---------------------------------------------------------------- 海报绘制

    private static File buildSharePoster(Context c, Song song, String listName, List<Song> songs) {
        try {
            final int W = 1080;
            final int H = 1620;
            Bitmap bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bm);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

            drawBackground(cv, W, H, p);

            Typeface serif = loadFont(c, R.font.instrument_serif, Typeface.NORMAL);
            Typeface serifItalic = loadFont(c, R.font.instrument_serif_italic, Typeface.ITALIC);
            Typeface sans = loadFont(c, R.font.manrope, Typeface.NORMAL);
            // 自定义拉丁字体没有中文字形，标题/推荐文案遇到中文时走系统中文字体，避免海报出现方框。
            Typeface cjkSans = Typeface.create("sans-serif", Typeface.NORMAL);
            Typeface cjkSerif = Typeface.create("serif", Typeface.NORMAL);

            // 顶部品牌
            p.setTypeface(serif);
            p.setTextSize(58);
            p.setColor(CITRON);
            cv.drawText("Y", 72, 118, p);
            p.setTextSize(42);
            p.setColor(CREAM);
            cv.drawText("YUMI", 130, 114, p);
            p.setTypeface(sans);
            p.setTextSize(16);
            p.setColor(CREAM_FAINT);
            p.setLetterSpacing(0.12f);
            cv.drawText("MUSIC / SHARE CARD", 132, 146, p);
            p.setTextSize(16);
            p.setColor(CREAM_FAINT);
            p.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("AFTERGLOW", W - 72, 116, p);
            p.setTextAlign(Paint.Align.LEFT);

            boolean isPlaylist = song == null;
            String title = isPlaylist ? (listName == null ? "我的歌单" : listName) : (song.name == null ? "这首歌" : song.name);
            String subtitle = isPlaylist
                    ? ((songs == null ? 0 : songs.size()) + " TRACKS · YUMI PLAYLIST")
                    : (song.artist == null ? "" : song.artist);
            String typeLabel = isPlaylist ? "SHARED PLAYLIST" : "SHARED TRACK";
            String label = isPlaylist ? "♫" : title.trim().isEmpty() ? "Y" : title.trim().substring(0, 1);

            Bitmap cover = song != null
                    ? CoverCache.get(song.picUrl)
                    : (songs != null && !songs.isEmpty() ? CoverCache.get(songs.get(0).picUrl) : null);
            drawVinyl(cv, p, W / 2f, 460, 252, cover, label, isPlaylist, sans);

            p.setTypeface(sans);
            p.setTextSize(22);
            p.setColor(CITRON);
            p.setLetterSpacing(0.18f);
            drawCentered(cv, typeLabel, W / 2f, 748, p);
            p.setLetterSpacing(0f);

            p.setTypeface(hasCjk(title) ? cjkSerif : serif);
            p.setTextSize(78);
            p.setColor(CREAM);
            List<String> titleLines = wrapText(title, p, W - 144, 2);
            float baseline = 830;
            for (String line : titleLines) {
                drawCentered(cv, line, W / 2f, baseline, p);
                baseline += 76;
            }

            p.setTypeface(hasCjk(subtitle) ? cjkSans : sans);
            p.setTextSize(26);
            p.setColor(CREAM_DIM);
            drawCentered(cv, clip(subtitle, 30), W / 2f, baseline + 32, p);

            if (isPlaylist) {
                drawTrackPanel(cv, p, songs, 72, 1032, W - 144, 218, sans, cjkSans, serif);
            } else {
                drawWave(cv, p, 72, 1035, W - 144, 70);
                p.setTypeface(sans);
                p.setTextSize(22);
                p.setColor(CREAM_FAINT);
                p.setLetterSpacing(0.08f);
                drawCentered(cv, "LISTENING WITH YUMI MUSIC", W / 2f, 1135, p);
                p.setLetterSpacing(0f);
            }

            drawRecommendation(cv, p, c, W, H, serif, sans, cjkSans);

            File dir = new File(c.getCacheDir(), "share");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "yumi_poster_" + System.currentTimeMillis() + ".png");
            FileOutputStream out = new FileOutputStream(f);
            bm.compress(Bitmap.CompressFormat.PNG, 96, out);
            out.close();
            bm.recycle();
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void drawBackground(Canvas cv, int w, int h, Paint p) {
        p.setShader(new LinearGradient(0, 0, w, h,
                new int[]{INK, INK_SOFT, INK}, new float[]{0f, 0.44f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, p);
        p.setShader(null);
        drawGlow(cv, 80, 330, 440, 0x38DDF46A);
        drawGlow(cv, 1010, 1300, 470, 0x2EFF7A55);
        drawGlow(cv, 700, 1650, 420, 0x228FB9AE);
    }

    private static void drawGlow(Canvas cv, float x, float y, float r, int color) {
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
        g.setShader(new RadialGradient(x, y, r,
                new int[]{color, Color.TRANSPARENT}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(x, y, r, g);
    }

    private static void drawVinyl(
            Canvas cv,
            Paint p,
            float cx,
            float cy,
            float radius,
            Bitmap cover,
            String label,
            boolean playlist,
            Typeface sans
    ) {
        Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        disc.setColor(0xFF090807);
        cv.drawCircle(cx, cy, radius + 8, disc);
        for (int i = 0; i < 34; i++) {
            float r = radius * (0.4f + i * 0.018f);
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(i % 6 == 0 ? 2f : 1f);
            ring.setColor(i % 6 == 0 ? 0x22F4EEE4 : 0x10F4EEE4);
            cv.drawCircle(cx, cy, r, ring);
        }
        float labelR = radius * 0.36f;
        RectF lr = new RectF(cx - labelR, cy - labelR, cx + labelR, cy + labelR);
        if (cover != null) {
            Path clip = new Path();
            clip.addCircle(cx, cy, labelR, Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            cv.drawBitmap(cover, null, lr, p);
            Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
            shade.setShader(new LinearGradient(lr.left, lr.top, lr.right, lr.bottom,
                    new int[]{0x33FFFFFF, 0x00000000, 0x33000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(lr, shade);
            cv.restore();
        } else {
            Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            labelPaint.setShader(new LinearGradient(lr.left, lr.top, lr.right, lr.bottom,
                    new int[]{CITRON, 0xFFB4CE3F, 0xFF8FA62A}, null, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, labelR, labelPaint);
            labelPaint.setShader(null);
            Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
            text.setColor(0xFF15180A);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(playlist ? Typeface.create("sans-serif", Typeface.NORMAL) : Typeface.create("serif", Typeface.NORMAL));
            text.setTextSize(playlist ? 50 : 82);
            cv.drawText(label, cx, cy + (playlist ? 18 : 28), text);
            text.setTypeface(sans);
            text.setTextSize(13);
            text.setLetterSpacing(0.14f);
            text.setColor(0xCC15180A);
            cv.drawText("YUMI MUSIC", cx, cy + labelR * 0.62f, text);
        }
        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(2);
        rim.setColor(0x33F4EEE4);
        cv.drawCircle(cx, cy, radius, rim);
    }

    private static void drawWave(Canvas cv, Paint p, float left, float top, float width, float height) {
        int bars = 29;
        float gap = width / bars;
        for (int i = 0; i < bars; i++) {
            float factor = 0.22f + 0.7f * Math.abs((float) Math.sin(i * 1.73f));
            float barH = height * factor;
            Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
            bar.setColor(i % 5 == 0 ? CITRON : (i % 7 == 0 ? EMBER : 0x55F4EEE4));
            cv.drawRoundRect(new RectF(left + i * gap, top + height - barH,
                    left + i * gap + gap * 0.52f, top + height), 5, 5, bar);
        }
    }

    private static void drawTrackPanel(
            Canvas cv,
            Paint p,
            List<Song> songs,
            float left,
            float top,
            float width,
            float height,
            Typeface sans,
            Typeface cjkSans,
            Typeface serif
    ) {
        RectF panel = new RectF(left, top, left + width, top + height);
        drawPanel(cv, panel, 26);
        p.setTypeface(cjkSans);
        p.setTextSize(18);
        p.setColor(CREAM_FAINT);
        p.setLetterSpacing(0.12f);
        cv.drawText("TRACKLIST / 分享曲目", left + 24, top + 34, p);
        p.setLetterSpacing(0f);
        p.setTextAlign(Paint.Align.RIGHT);
        p.setColor(CREAM_DIM);
        cv.drawText(String.valueOf(songs == null ? 0 : songs.size()), left + width - 24, top + 34, p);
        p.setTextAlign(Paint.Align.LEFT);

        int count = songs == null ? 0 : Math.min(songs.size(), 5);
        for (int i = 0; i < count; i++) {
            Song s = songs.get(i);
            float y = top + 70 + i * 28;
            p.setTypeface(serif);
            p.setTextSize(18);
            p.setColor(CITRON);
            cv.drawText(String.format("%02d", i + 1), left + 24, y, p);
            String trackName = s.name == null ? "" : s.name;
            String trackArtist = s.artist == null ? "" : s.artist;
            p.setTypeface(hasCjk(trackName) ? cjkSans : sans);
            p.setTextSize(17);
            p.setColor(CREAM);
            cv.drawText(clip(trackName, 22), left + 72, y, p);
            p.setTypeface(hasCjk(trackArtist) ? cjkSans : sans);
            p.setTextSize(14);
            p.setColor(CREAM_FAINT);
            p.setTextAlign(Paint.Align.RIGHT);
            cv.drawText(clip(trackArtist, 16), left + width - 24, y, p);
            p.setTextAlign(Paint.Align.LEFT);
        }
        if (songs != null && songs.size() > count) {
            p.setTypeface(cjkSans);
            p.setTextSize(15);
            p.setColor(CREAM_FAINT);
            cv.drawText("还有 " + (songs.size() - count) + " 首 · 打开 YUMI 查看完整歌单",
                    left + 24, top + height - 18, p);
        }
    }

    private static void drawRecommendation(
            Canvas cv,
            Paint p,
            Context c,
            int w,
            int h,
            Typeface serif,
            Typeface sans,
            Typeface cjkSans
    ) {
        float left = 72;
        float right = w - 72;
        float top = 1262;
        float bottom = h - 88;
        drawPanel(cv, new RectF(left, top, right, bottom), 28);

        p.setTypeface(serif);
        p.setTextSize(50);
        p.setColor(CREAM);
        cv.drawText("YUMI", left + 28, top + 70, p);
        float yx = left + 28 + p.measureText("YUMI");
        p.setColor(CITRON);
        cv.drawText(" MUSIC", yx, top + 70, p);

        p.setTypeface(cjkSans);
        p.setTextSize(27);
        p.setColor(CREAM_DIM);
        cv.drawText("液态玻璃音乐播放器", left + 28, top + 113, p);
        p.setTextSize(21);
        p.setColor(SAGE);
        cv.drawText("多音源 · 歌单收藏 · 云账号同步", left + 28, top + 151, p);
        p.setTextSize(17);
        p.setColor(CREAM_FAINT);
        cv.drawText("v" + BuildConfig.VERSION_NAME + " · GitHub Releases", left + 28, top + 190, p);

        // 下载二维码
        float qrPanel = 206;
        float qrX = right - 28 - qrPanel;
        float qrY = top + 28;
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(CREAM);
        cv.drawRoundRect(new RectF(qrX, qrY, qrX + qrPanel, qrY + qrPanel), 18, 18, bg);
        try {
            int size = 176;
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 1);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            BitMatrix matrix = new QRCodeWriter().encode(DOWNLOAD_URL, BarcodeFormat.QR_CODE, size, size, hints);
            Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG);
            dark.setColor(0xFF15120F);
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    if (matrix.get(x, y)) {
                        cv.drawRect(qrX + 15 + x, qrY + 15 + y, qrX + 16 + x, qrY + 16 + y, dark);
                    }
                }
            }
        } catch (Throwable t) {
            p.setTextSize(16);
            p.setColor(0xFF15120F);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText("YUMI", qrX + qrPanel / 2, qrY + qrPanel / 2, p);
            p.setTextAlign(Paint.Align.LEFT);
        }
        p.setTypeface(sans);
        p.setTextSize(15);
        p.setColor(CREAM_FAINT);
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText("扫码下载最新版", qrX + qrPanel / 2, qrY + qrPanel + 22, p);
        p.setTextAlign(Paint.Align.LEFT);

        p.setTextSize(15);
        p.setColor(CREAM_FAINT);
        cv.drawText("YUMI MUSIC · 为手机与车机准备的液态玻璃播放器", left, h - 34, p);
    }

    private static void drawPanel(Canvas cv, RectF r, float radius) {
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0x12F4EEE4);
        cv.drawRoundRect(r, radius, radius, fill);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2);
        stroke.setColor(0x22F4EEE4);
        cv.drawRoundRect(r, radius, radius, stroke);
    }

    private static void drawCentered(Canvas cv, String text, float cx, float baseline, Paint p) {
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText(text, cx, baseline, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    private static List<String> wrapText(String text, Paint p, float maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        if (text == null) text = "";
        String source = text.trim();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < source.length(); i++) {
            char ch = source.charAt(i);
            String candidate = line.toString() + ch;
            if (p.measureText(candidate) > maxWidth && line.length() > 0) {
                if (lines.size() == maxLines - 1) {
                    line.append('…');
                    break;
                }
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(ch);
        }
        if (line.length() > 0) lines.add(line.toString());
        if (lines.size() > maxLines) lines = lines.subList(0, maxLines);
        return lines;
    }

    private static boolean hasCjk(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= 0x2E80 && ch <= 0x9FFF) || (ch >= 0xF900 && ch <= 0xFAFF)) return true;
        }
        return false;
    }

    private static Typeface loadFont(Context c, int id, int style) {
        try {
            Typeface t = ResourcesCompat.getFont(c, id);
            if (t != null) return Typeface.create(t, style);
        } catch (Throwable ignored) {
        }
        return Typeface.create("sans-serif", style);
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    // ---------------------------------------------------------------- 兼容旧分享入口

    public static void copy(final Activity a, final Song s) {
        copySongShortLink(a, s, null);
    }

    public static void system(Activity a, Song s) {
        shareSongLink(a, s, null);
    }

    public static void toPackage(Activity a, Song s, String pkg, String label) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, s == null ? "YUMI 音乐" : s.name);
            i.putExtra(Intent.EXTRA_TEXT, songText(s));
            if (pkg != null && pkg.length() > 0) i.setPackage(pkg);
            a.startActivity(i);
            Toast.makeText(a, "已打开" + label + "，选择聊天或朋友圈发送", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            system(a, s);
        }
    }

    /** 兼容旧入口：MainActivity 的“微信状态图”。 */
    public static File buildStatusImage(Context c, Song s) {
        return buildSharePoster(c, s, null, null);
    }
}
