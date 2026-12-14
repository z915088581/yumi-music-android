package yumi.music;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.widget.ProgressBar;
import android.widget.RemoteViews;

/**
 * 通知栏用的进度条：普通 ProgressBar 的 tint 只能写在 XML 里，
 * 而通知卡要去掉自带底板，颜色必须跟着系统深浅色走。
 */
@RemoteViews.RemoteView
public class TintProgressBar extends ProgressBar {

    public TintProgressBar(Context context) {
        super(context);
    }

    public TintProgressBar(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public TintProgressBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    /** RemoteViews 通过 setInt 调用，色值同 TextView 的 0xAARRGGBB。 */
    public void setTintColor(int color) {
        setProgressTintList(ColorStateList.valueOf(color));
        setProgressBackgroundTintList(ColorStateList.valueOf(
                (color & 0x00FFFFFF) | 0x33000000));
    }
}
