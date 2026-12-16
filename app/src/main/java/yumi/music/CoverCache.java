package yumi.music;
import yumi.music.model.*;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

/** 封面内存缓存 + 异步加载 + 圆角裁剪 */
public class CoverCache {

    /**
     * v163：按字节数限制缓存（原来按"200 个条目"，车机上 200 张位图可达 200MB，
     * 是"播放几分钟后闪退"的直接原因）。上限取可用堆的 1/6，低内存车机自动收缩。
     */
    private static final int MAX_BYTES = Math.max(4 * 1024 * 1024,
            (int) (Runtime.getRuntime().maxMemory() / 6));
    private static final LruCache<String, Bitmap> cache =
            new LruCache<String, Bitmap>(MAX_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap b) {
                    if (b == null) return 0;
                    try {
                        return b.getRowBytes() * b.getHeight();
                    } catch (Throwable t) {
                        return 4;
                    }
                }
            };
    /**
     * v231：圆角/圆形裁剪结果缓存。原来每切一首歌就新建 3 张整幅位图（有网封面时 3 张、
     * 无封面时默认封面还要再解码一次），连续播放几十首就把 256MB 堆顶满——用户截图那条
     * 「VSync 里分配 16 字节都失败」的 OOM 主要就是这些一次性位图堆出来的。
     */
    private static final int SHAPED_BYTES = 12 * 1024 * 1024;
    private static final LruCache<String, Bitmap> shaped =
            new LruCache<String, Bitmap>(SHAPED_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap b) {
                    if (b == null) return 0;
                    try {
                        return b.getRowBytes() * b.getHeight();
                    } catch (Throwable t) {
                        return 4;
                    }
                }
            };

    private static String shapeKey(String tag, Bitmap src, float extra) {
        return tag + System.identityHashCode(src) + "_" + src.getWidth() + "x" + src.getHeight()
                + "_" + (int) extra;
    }

    private static final Handler ui = new Handler(Looper.getMainLooper());

    public static Bitmap get(String url) {
        return url == null ? null : cache.get(url);
    }

    /** 清除封面内存缓存（设置面板"清除缓存"） */
    public static void clear() {
        cache.evictAll();
    }

    public static void load(final String url, final Callback cb) {
        if (url == null || url.length() == 0) {
            if (cb != null) cb.onResult(null);
            return;
        }
        Bitmap hit = cache.get(url);
        if (hit != null) {
            if (cb != null) cb.onResult(hit);
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = Http.getBitmap(url);
                    if (bmp != null) cache.put(url, bmp);
                } catch (Throwable t) {
                    // OOM 兜底：不放缓存，仅本次显示
                    YLog.log("封面加载异常: " + t);
                }
                final Bitmap rb = bmp;
                ui.post(new Runnable() {
                    public void run() {
                        if (cb != null) cb.onResult(rb);
                    }
                });
            }
        }).start();
    }

    public static Bitmap rounded(Bitmap src, float radiusPx) {
        if (src == null) return null;
        String k = shapeKey("r", src, radiusPx);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, 0, src.getWidth(), src.getHeight()), radiusPx, radiusPx, p);
            shaped.put(k, out);
            return out;
        } catch (OutOfMemoryError oom) {
            return null;
        } catch (Exception e) {
            return src;
        }
    }

    /** 圆形裁剪（酷我圆形封面） */
    public static Bitmap circle(Bitmap src) {
        if (src == null) return null;
        String k = shapeKey("c", src, 0);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int w = src.getWidth(), h = src.getHeight();
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            c.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f, p);
            shaped.put(k, out);
            return out;
        } catch (OutOfMemoryError oom) {
            return null;
        } catch (Exception e) {
            return src;
        }
    }


    /** v393：MAC 圆角玻璃封面卡：圆角方图 + 细白边 + 上沿高光。 */
    public static Bitmap macArt(Bitmap src, float radiusPx, int accentColor) {
        if (src == null) return null;
        String k = shapeKey("mac", src, accentColor);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int w = src.getWidth(), h = src.getHeight();
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, 0, w, h), radiusPx, radiusPx, p);
            p.setShader(null);
            // 系统蓝细描边 + 内侧白高光，像 macOS 的圆角封面卡
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, w * 0.007f));
            p.setColor(accentColor);
            float inset = p.getStrokeWidth() / 2f;
            c.drawRoundRect(new RectF(inset, inset, w - inset, h - inset),
                    radiusPx, radiusPx, p);
            p.setStrokeWidth(Math.max(1f, w * 0.003f));
            p.setColor(0x55FFFFFF);
            c.drawRoundRect(new RectF(inset + 2f, inset + 2f, w - inset - 2f, h - inset - 2f),
                    Math.max(0, radiusPx - 2f), Math.max(0, radiusPx - 2f), p);
            shaped.put(k, out);
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    /** 方形封面 + 主题色描边（v360）。 */
    public static Bitmap framed(Bitmap src, float radiusPx, int borderColor) {
        if (src == null) return null;
        String k = shapeKey("fr2", src, borderColor);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int w = src.getWidth(), h = src.getHeight();
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, 0, w, h), radiusPx, radiusPx, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, w * 0.008f));
            p.setColor(borderColor);
            float inset = p.getStrokeWidth() / 2f;
            c.drawRoundRect(new RectF(inset, inset, w - inset, h - inset),
                    radiusPx, radiusPx, p);
            shaped.put(k, out);
            return out;
        } catch (OutOfMemoryError oom) {
            return null;
        } catch (Exception e) {
            return src;
        }
    }

    /**
     * 大播放页旋转胶片：黑胶盘 + 同心纹 + 中央圆形封面 + 主题色外圈。
     * 输出方形透明位图，由 ImageView 以中心为轴旋转。
     */
    public static Bitmap vinyl(Bitmap src, int accentColor) {
        if (src == null) return null;
        String k = shapeKey("v2", src, accentColor);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int srcSize = Math.max(src.getWidth(), src.getHeight());
            if (srcSize <= 0) return src;
            // v274：不再按 320/640 的小图直接生成圆盘。胶片纹理在 640px 里画出来再放大到
            // 240dp 会糊成一片；这里统一画到 900px，中央封面仍用原始封面，纹理单独高清绘制。
            int size = Math.min(960, Math.max(900, srcSize + 240));
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.drawColor(0x00000000);
            float cx = size / 2f;
            float cy = size / 2f;
            float r = size * 0.485f;

            // 盘体：中心略亮的径向渐变，边缘压暗，避免一块死黑
            Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
            disc.setShader(new android.graphics.RadialGradient(
                    cx - r * 0.10f, cy - r * 0.12f, r * 1.05f,
                    new int[]{0xFF27313A, 0xFF141A20, 0xFF070A0D},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, disc);

            // 外沿：暗色倒角 + 主题色细环 + 高光
            Paint bevel = new Paint(Paint.ANTI_ALIAS_FLAG);
            bevel.setStyle(Paint.Style.STROKE);
            bevel.setStrokeWidth(size * 0.012f);
            bevel.setColor(0x66000000);
            c.drawCircle(cx, cy, r - bevel.getStrokeWidth() / 2f, bevel);
            Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(2f, size * 0.0042f));
            rim.setColor((accentColor & 0x00FFFFFF) | 0xB0000000);
            c.drawCircle(cx, cy, r - bevel.getStrokeWidth() - rim.getStrokeWidth(), rim);
            Paint rimShine = new Paint(Paint.ANTI_ALIAS_FLAG);
            rimShine.setStyle(Paint.Style.STROKE);
            rimShine.setStrokeWidth(Math.max(1f, size * 0.0016f));
            rimShine.setColor(0x55FFFFFF);
            c.drawCircle(cx, cy, r - bevel.getStrokeWidth() - rim.getStrokeWidth() * 2.2f, rimShine);

            // 细密同心纹：26 圈浅纹 + 18 圈暗纹，边缘更密，中心留出标签区
            Paint grooveLight = new Paint(Paint.ANTI_ALIAS_FLAG);
            grooveLight.setStyle(Paint.Style.STROKE);
            grooveLight.setStrokeWidth(Math.max(1f, size * 0.0011f));
            grooveLight.setColor(0x22FFFFFF);
            for (int i = 0; i < 26; i++) {
                float f = i / 25f;
                float gr = r * (0.945f - f * 0.47f);
                grooveLight.setColor(i % 3 == 0 ? 0x2EFFFFFF : 0x12FFFFFF);
                c.drawCircle(cx, cy, gr, grooveLight);
            }
            Paint grooveDark = new Paint(Paint.ANTI_ALIAS_FLAG);
            grooveDark.setStyle(Paint.Style.STROKE);
            grooveDark.setStrokeWidth(Math.max(1f, size * 0.0022f));
            grooveDark.setColor(0x30000000);
            for (int i = 0; i < 18; i++) {
                float gr = r * (0.93f - i * 0.026f);
                c.drawCircle(cx, cy, gr, grooveDark);
            }

            // 弧面反光：左上暖白高光 + 右下冷暗部，旋转时能看出盘面厚度
            Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
            sheen.setStyle(Paint.Style.STROKE);
            sheen.setStrokeWidth(r * 0.10f);
            sheen.setColor(0x12FFFFFF);
            c.drawArc(new RectF(cx - r * 0.82f, cy - r * 0.82f,
                    cx + r * 0.82f, cy + r * 0.82f), 205f, 78f, false, sheen);
            Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
            shade.setStyle(Paint.Style.STROKE);
            shade.setStrokeWidth(r * 0.16f);
            shade.setColor(0x26000000);
            c.drawArc(new RectF(cx - r * 0.78f, cy - r * 0.78f,
                    cx + r * 0.78f, cy + r * 0.78f), 20f, 80f, false, shade);

            // 外圈品牌字：YUMI MUSIC / HIGH FIDELITY，跟着盘一起转
            Paint rimText = new Paint(Paint.ANTI_ALIAS_FLAG);
            rimText.setColor((accentColor & 0x00FFFFFF) | 0x99000000);
            rimText.setTextSize(r * 0.072f);
            rimText.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            rimText.setTextAlign(Paint.Align.CENTER);
            android.graphics.Path topPath = new android.graphics.Path();
            topPath.addArc(new RectF(cx - r * 0.86f, cy - r * 0.86f,
                    cx + r * 0.86f, cy + r * 0.86f), 200f, 140f);
            c.drawTextOnPath("YUMI MUSIC", topPath, 0, 0, rimText);
            Paint subText = new Paint(Paint.ANTI_ALIAS_FLAG);
            subText.setColor(0x66FFFFFF);
            subText.setTextSize(r * 0.052f);
            subText.setTextAlign(Paint.Align.CENTER);
            android.graphics.Path bottomPath = new android.graphics.Path();
            bottomPath.addArc(new RectF(cx - r * 0.86f, cy - r * 0.86f,
                    cx + r * 0.86f, cy + r * 0.86f), 20f, 140f);
            c.drawTextOnPath("HIGH FIDELITY", bottomPath, 0, 0, subText);

            // 中央圆形封面（唱片标签），比上一版再放大一点
            Bitmap art = circle(src);
            float artR = r * 0.625f;
            RectF artDst = new RectF(cx - artR, cy - artR, cx + artR, cy + artR);
            Paint ap = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            ap.setFilterBitmap(true);
            c.drawBitmap(art, null, artDst, ap);
            // 封面外圈：暗槽 + 主题色细环 + 白色高光，三层叠出实体唱片的标签边
            Paint artShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
            artShadow.setStyle(Paint.Style.STROKE);
            artShadow.setStrokeWidth(size * 0.014f);
            artShadow.setColor(0x77000000);
            c.drawCircle(cx, cy, artR + artShadow.getStrokeWidth() * 0.45f, artShadow);
            Paint artRim = new Paint(Paint.ANTI_ALIAS_FLAG);
            artRim.setStyle(Paint.Style.STROKE);
            artRim.setStrokeWidth(Math.max(2f, size * 0.0038f));
            artRim.setColor((accentColor & 0x00FFFFFF) | 0xCC000000);
            c.drawCircle(cx, cy, artR, artRim);
            Paint artShine = new Paint(Paint.ANTI_ALIAS_FLAG);
            artShine.setStyle(Paint.Style.STROKE);
            artShine.setStrokeWidth(Math.max(1f, size * 0.0018f));
            artShine.setColor(0x55FFFFFF);
            c.drawCircle(cx, cy, artR - size * 0.0055f, artShine);

            // 中心轴孔：金属内圈 + 主题色小点
            Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
            hole.setColor(0xFF080B0E);
            c.drawCircle(cx, cy, r * 0.042f, hole);
            Paint holeRim = new Paint(Paint.ANTI_ALIAS_FLAG);
            holeRim.setStyle(Paint.Style.STROKE);
            holeRim.setStrokeWidth(Math.max(1f, size * 0.0028f));
            holeRim.setColor(0x88FFFFFF);
            c.drawCircle(cx, cy, r * 0.042f, holeRim);
            Paint spindleDot = new Paint(Paint.ANTI_ALIAS_FLAG);
            spindleDot.setColor((accentColor & 0x00FFFFFF) | 0xDD000000);
            c.drawCircle(cx, cy, r * 0.014f, spindleDot);

            shaped.put(k, out);
            return out;
        } catch (OutOfMemoryError oom) {
            return circle(src);
        } catch (Exception e) {
            return src;
        }
    }

    /** v354：CD 光盘样式：银色盘面 + 细密反光 + 中央封面。 */
    public static Bitmap cd(Bitmap src, int accentColor) {
        if (src == null) return null;
        String k = shapeKey("cd1", src, accentColor);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int srcSize = Math.max(src.getWidth(), src.getHeight());
            if (srcSize <= 0) return src;
            int size = Math.min(960, Math.max(900, srcSize + 240));
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            float cx = size / 2f, cy = size / 2f, r = size * 0.485f;
            Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
            disc.setShader(new android.graphics.RadialGradient(cx - r * 0.12f,
                    cy - r * 0.16f, r * 1.08f,
                    new int[]{0xFFF4F6F7, 0xFFB9C2C8, 0xFF707D86, 0xFF414B53},
                    new float[]{0f, 0.36f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, disc);
            Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(2f, size * 0.006f));
            rim.setColor(0xFFE9EEF1);
            c.drawCircle(cx, cy, r - rim.getStrokeWidth() / 2f, rim);
            Paint thin = new Paint(Paint.ANTI_ALIAS_FLAG);
            thin.setStyle(Paint.Style.STROKE);
            thin.setStrokeWidth(Math.max(1f, size * 0.0016f));
            for (int i = 0; i < 34; i++) {
                float gr = r * (0.93f - i * 0.018f);
                thin.setColor(i % 4 == 0 ? 0x40FFFFFF : 0x22000000);
                c.drawCircle(cx, cy, gr, thin);
            }
            // 彩虹反光扇区
            Paint rainbow = new Paint(Paint.ANTI_ALIAS_FLAG);
            rainbow.setStyle(Paint.Style.STROKE);
            rainbow.setStrokeWidth(r * 0.20f);
            rainbow.setShader(new android.graphics.SweepGradient(cx, cy,
                    new int[]{0x0055CCFF, 0x55FF7AC8, 0x55FFE27A, 0x5555FFB2, 0x0055CCFF},
                    new float[]{0f, 0.18f, 0.36f, 0.55f, 1f}));
            c.drawCircle(cx, cy, r * 0.68f, rainbow);
            Bitmap art = circle(src);
            float artR = r * 0.52f;
            Paint ap = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(art, null, new RectF(cx - artR, cy - artR, cx + artR, cy + artR), ap);
            Paint artRim = new Paint(Paint.ANTI_ALIAS_FLAG);
            artRim.setStyle(Paint.Style.STROKE);
            artRim.setStrokeWidth(Math.max(2f, size * 0.004f));
            artRim.setColor((accentColor & 0x00FFFFFF) | 0xCC000000);
            c.drawCircle(cx, cy, artR, artRim);
            Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
            hole.setColor(0xCC20262B);
            c.drawCircle(cx, cy, r * 0.035f, hole);
            shaped.put(k, out);
            return out;
        } catch (Throwable t) {
            return circle(src);
        }
    }


    /** v424：蓝光黑胶：冷调蓝黑盘体 + 双层青蓝外环 + 冷光高光。 */
    public static Bitmap vinylBlue(Bitmap src, int accentColor) {
        Bitmap base = vinyl(src, 0xFF2F8BFF);
        if (base == null) return null;
        String k = shapeKey("vb", base, accentColor);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int size = base.getWidth();
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            float cx = size / 2f, cy = size / 2f, r = size * 0.485f;
            c.drawBitmap(base, 0f, 0f, null);
            // 冷光外晕，和普通黑胶拉开距离
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeWidth(r * 0.075f);
            glow.setColor(0x552F8BFF);
            c.drawCircle(cx, cy, r * 0.955f, glow);
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Math.max(2f, size * 0.005f));
            ring.setColor((accentColor & 0x00FFFFFF) | 0xEE000000);
            c.drawCircle(cx, cy, r * 0.925f, ring);
            ring.setStrokeWidth(Math.max(1f, size * 0.0025f));
            ring.setColor(0xAA8FD8FF);
            c.drawCircle(cx, cy, r * 0.895f, ring);
            shaped.put(k, out);
            return out;
        } catch (Throwable t) {
            return base;
        }
    }

    /** v424：双环黑胶：普通黑胶外再叠两道主题色细环，像发烧唱机的双圈标识。 */
    public static Bitmap vinylDoubleRing(Bitmap src, int accentColor) {
        Bitmap base = vinyl(src, accentColor);
        if (base == null) return null;
        String k = shapeKey("vdr", base, accentColor);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int size = base.getWidth();
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            float cx = size / 2f, cy = size / 2f, r = size * 0.485f;
            c.drawBitmap(base, 0f, 0f, null);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.5f, size * 0.0035f));
            p.setColor((accentColor & 0x00FFFFFF) | 0xDD000000);
            c.drawCircle(cx, cy, r * 0.905f, p);
            c.drawCircle(cx, cy, r * 0.865f, p);
            p.setStrokeWidth(Math.max(1f, size * 0.0018f));
            p.setColor(0x99FFFFFF);
            c.drawCircle(cx, cy, r * 0.888f, p);
            shaped.put(k, out);
            return out;
        } catch (Throwable t) {
            return base;
        }
    }

    /** v424：磨砂玻璃方卡：圆角方图 + 半透白雾面 + 双层白边。 */
    public static Bitmap frostedGlass(Bitmap src, int accentColor) {
        if (src == null) return null;
        String k = shapeKey("fg", src, accentColor);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int w = src.getWidth(), h = src.getHeight();
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            float radius = Math.min(w, h) * 0.12f;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, 0, w, h), radius, radius, p);
            p.setShader(null);
            // 顶部雾面高光，底部压暗，形成玻璃厚度
            Paint frost = new Paint(Paint.ANTI_ALIAS_FLAG);
            frost.setShader(new android.graphics.LinearGradient(0, 0, 0, h,
                    new int[]{0x55FFFFFF, 0x18FFFFFF, 0x33000000, 0x66000000},
                    new float[]{0f, 0.38f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, 0, w, h), radius, radius, frost);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, w * 0.006f));
            p.setColor(0xCCFFFFFF);
            float inset = p.getStrokeWidth() / 2f;
            c.drawRoundRect(new RectF(inset, inset, w - inset, h - inset),
                    radius, radius, p);
            p.setStrokeWidth(Math.max(1f, w * 0.0025f));
            p.setColor((accentColor & 0x00FFFFFF) | 0xAA000000);
            c.drawRoundRect(new RectF(inset + 2f, inset + 2f, w - inset - 2f, h - inset - 2f),
                    Math.max(0, radius - 2f), Math.max(0, radius - 2f), p);
            shaped.put(k, out);
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    /** v424：宝丽来相纸：白色相框 + 底部宽留白，不旋转。 */
    public static Bitmap polaroid(Bitmap src, int accentColor) {
        if (src == null) return null;
        String k = shapeKey("pol", src, accentColor);
        Bitmap hit = shaped.get(k);
        if (hit != null) return hit;
        try {
            int size = Math.max(src.getWidth(), src.getHeight());
            int side = Math.min(960, Math.max(900, size + 220));
            Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            float pad = side * 0.055f;
            float bottom = side * 0.16f;
            RectF frame = new RectF(pad * 0.55f, pad * 0.45f,
                    side - pad * 0.55f, side - pad * 0.35f);
            Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
            white.setColor(0xFFF4F1E9);
            c.drawRoundRect(frame, side * 0.018f, side * 0.018f, white);
            Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
            shadow.setColor(0x44000000);
            c.drawRoundRect(new RectF(frame.left + side * 0.006f, frame.top + side * 0.009f,
                    frame.right + side * 0.006f, frame.bottom + side * 0.009f),
                    side * 0.02f, side * 0.02f, shadow);
            c.drawRoundRect(frame, side * 0.018f, side * 0.018f, white);
            RectF photo = new RectF(frame.left + pad * 0.55f, frame.top + pad * 0.55f,
                    frame.right - pad * 0.55f, frame.bottom - bottom);
            Paint ap = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            ap.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            c.drawRect(photo, ap);
            Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
            line.setColor((accentColor & 0x00FFFFFF) | 0x66000000);
            line.setStrokeWidth(Math.max(1f, side * 0.003f));
            c.drawLine(photo.left, photo.bottom + side * 0.018f,
                    photo.right, photo.bottom + side * 0.018f, line);
            Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
            txt.setColor(0xFF2B2B2B);
            txt.setTextSize(side * 0.036f);
            txt.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            txt.setTextAlign(Paint.Align.LEFT);
            c.drawText("YUMI  /  MEMORY", photo.left, photo.bottom + side * 0.085f, txt);
            Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
            sub.setColor(0x88333333);
            sub.setTextSize(side * 0.022f);
            c.drawText("POLAROID  ·  ALBUM COVER", photo.left, photo.bottom + side * 0.115f, sub);
            shaped.put(k, out);
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    public interface Callback {
        void onResult(Bitmap bmp);
    }
}
