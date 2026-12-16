package yumi.music;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * v421：崩溃恢复弹窗。
 *
 * 运行在 AndroidManifest 中声明的 :crash 独立进程，所有界面用代码创建，
 * 不加载皮肤、不读取播放器状态、不依赖主界面，尽量保证主程序崩溃时它仍然可用。
 */
public class CrashActivity extends Activity {

    private static final int BG = 0xFFF3F4F7;
    private static final int CARD = 0xFFFFFFFF;
    private static final int TEXT = 0xFF1C1C1E;
    private static final int SUB = 0xFF6E6E73;
    private static final int BLUE = 0xFF0A84FF;
    private static final int RED = 0xFFFF453A;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 崩溃页是独立进程，比主进程活得久：在这里把堆栈推到开发侧可读的固定位置，
        // 这样启动即闪退时也能拿到具体是哪一行，不用让用户手动导日志。
        try {
            final String crash = CrashHandler.readCrash(this);
            if (crash != null && crash.length() > 0) {
                new Thread(new Runnable() {
                    public void run() {
                        try { CrashLog.pushCloud(CrashActivity.this, crash); } catch (Throwable ignored) { }
                    }
                }, "yumi-crash-push").start();
            }
        } catch (Throwable ignored) {
        }
        try {
            applyWindow();
            setContentView(buildRoot());
        } catch (Throwable t) {
            try {
                TextView tv = new TextView(this);
                tv.setText("YUMI 遇到问题\n\n崩溃恢复界面加载失败，请重新打开应用。");
                tv.setTextSize(18);
                tv.setTextColor(TEXT);
                tv.setGravity(Gravity.CENTER);
                tv.setPadding(dp(24), dp(24), dp(24), dp(24));
                setContentView(tv);
            } catch (Throwable ignored) {
            }
        }
    }

    private void applyWindow() {
        try {
            Window w = getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
            if (Build.VERSION.SDK_INT >= 21) {
                w.setStatusBarColor(BG);
                w.setNavigationBarColor(BG);
            }
            if (Build.VERSION.SDK_INT >= 23) {
                w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
        } catch (Throwable ignored) {
        }
    }

    private View buildRoot() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(30), dp(28), dp(26));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 顶部小标
        TextView kicker = new TextView(this);
        kicker.setText("YUMI MUSIC  ·  崩溃恢复");
        kicker.setTextSize(11);
        kicker.setTextColor(SUB);
        if (Build.VERSION.SDK_INT >= 21) {
            kicker.setLetterSpacing(0.08f);
        }
        root.addView(kicker, lp(-2, -2, 0, 18));

        // 红色圆点 + 标题
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = new TextView(this);
        dot.setText("!");
        dot.setTextSize(18);
        dot.setTypeface(Typeface.DEFAULT_BOLD);
        dot.setTextColor(Color.WHITE);
        dot.setGravity(Gravity.CENTER);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setColor(RED);
        dotBg.setShape(GradientDrawable.OVAL);
        dot.setBackgroundDrawable(dotBg);
        titleRow.addView(dot, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView title = new TextView(this);
        title.setText("应用遇到了问题");
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(12);
        titleRow.addView(title, tlp);
        root.addView(titleRow, lp(-2, -2, 0, 8));

        TextView subtitle = new TextView(this);
        subtitle.setText("主程序已停止，但恢复入口仍可正常使用。\n你可以先下载一个历史版本，再重新打开 YUMI。");
        subtitle.setTextSize(14);
        subtitle.setLineSpacing(dp(3), 1.0f);
        subtitle.setTextColor(SUB);
        root.addView(subtitle, lp(-2, -2, 0, 22));

        // 详情卡片
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        TextView cardLabel = new TextView(this);
        cardLabel.setText("崩溃信息");
        cardLabel.setTextSize(12);
        cardLabel.setTypeface(Typeface.DEFAULT_BOLD);
        cardLabel.setTextColor(TEXT);
        card.addView(cardLabel, lp(-2, -2, 0, 8));

        String crash = CrashHandler.readCrash(this);
        if (TextUtils.isEmpty(crash)) crash = "未记录到堆栈。";
        TextView detail = new TextView(this);
        detail.setText(crash);
        detail.setTextSize(10.5f);
        detail.setTextColor(0xFF8A8A8E);
        detail.setTypeface(Typeface.MONOSPACE);
        detail.setLineSpacing(0, 1.05f);
        detail.setTextIsSelectable(true);
        ScrollView detailScroll = new ScrollView(this);
        detailScroll.setVerticalScrollBarEnabled(true);
        detailScroll.addView(detail);
        card.addView(detailScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150)));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(CARD);
        cardBg.setCornerRadius(dp(16));
        cardBg.setStroke(dp(1), 0xFFE5E5EA);
        card.setBackgroundDrawable(cardBg);
        root.addView(card, lp(-1, -2, 0, 22));

        // 主按钮：历史版本
        Button history = new Button(this);
        history.setText("下载历史版本");
        history.setTextSize(16);
        history.setTypeface(Typeface.DEFAULT_BOLD);
        history.setTextColor(Color.WHITE);
        history.setAllCaps(false);
        GradientDrawable blue = new GradientDrawable();
        blue.setColor(BLUE);
        blue.setCornerRadius(dp(14));
        history.setBackgroundDrawable(blue);
        history.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(CrashActivity.this, CrashHistoryActivity.class));
                } catch (Throwable t) {
                    // 历史页启动失败时仍停在弹窗，不让恢复入口一起消失。
                }
            }
        });
        root.addView(history, lp(-1, dp(52), 0, 10));

        // 次按钮：重启
        Button restart = new Button(this);
        restart.setText("重新打开 YUMI");
        restart.setTextSize(15);
        restart.setTextColor(TEXT);
        restart.setAllCaps(false);
        GradientDrawable white = new GradientDrawable();
        white.setColor(CARD);
        white.setCornerRadius(dp(14));
        white.setStroke(dp(1), 0xFFD9D9DE);
        restart.setBackgroundDrawable(white);
        restart.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    Intent i = new Intent(CrashActivity.this, yumi.music.app.YumiActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(i);
                    finish();
                } catch (Throwable ignored) {
                }
            }
        });
        root.addView(restart, lp(-1, dp(48), 0, 10));

        TextView exit = new TextView(this);
        exit.setText("退出恢复界面");
        exit.setTextSize(13);
        exit.setTextColor(SUB);
        exit.setGravity(Gravity.CENTER);
        exit.setPadding(dp(12), dp(10), dp(12), dp(10));
        exit.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finish();
                try {
                    Process.killProcess(Process.myPid());
                } catch (Throwable ignored) {
                }
            }
        });
        root.addView(exit, lp(-1, -2, 0, 8));

        TextView footer = new TextView(this);
        footer.setText("恢复页面运行在独立进程，不会随主程序崩溃退出。");
        footer.setTextSize(10.5f);
        footer.setTextColor(0xFF9A9AA0);
        footer.setGravity(Gravity.CENTER);
        root.addView(footer, lp(-1, -2, 18, 0));

        return scroll;
    }

    private LinearLayout.LayoutParams lp(int width, int height, int top, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.topMargin = top;
        p.bottomMargin = bottom;
        return p;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
