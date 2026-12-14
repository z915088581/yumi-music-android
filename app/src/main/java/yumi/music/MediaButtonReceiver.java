package yumi.music;
import yumi.music.model.*;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** 媒体按键（方向盘）接收器：按方控协议与按键映射转发给播放服务 */
public class MediaButtonReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent.getAction();
        if (!new yumi.music.store.SkinStore(context).isCtrlOn()) return;
        yumi.music.store.WheelStore w = new yumi.music.store.WheelStore(context);
        int proto = w.protocol();
        int key = -1;

        if (yumi.music.store.WheelStore.ACTION_CUSTOM.equals(a)) {
            String c = intent.getStringExtra("cmd");
            if ("next".equals(c)) key = 1;
            else if ("prev".equals(c)) key = 2;
            else if ("toggle".equals(c)) key = 0;
        } else if ("android.intent.action.MEDIA_BUTTON".equals(a)) {
            KeyEvent ev = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (ev == null || ev.getAction() != KeyEvent.ACTION_DOWN) return;
            int code = ev.getKeyCode();
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    || code == KeyEvent.KEYCODE_HEADSETHOOK
                    || code == KeyEvent.KEYCODE_MEDIA_PLAY
                    || code == KeyEvent.KEYCODE_MEDIA_PAUSE) key = 0;
            else if (code == KeyEvent.KEYCODE_MEDIA_NEXT) key = 1;
            else if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) key = 2;
            if (proto == 1) {
                if (key == 1) key = 2;
                else if (key == 2) key = 1;
            }
        }
        if (key < 0) return;

        if (!MusicService.claimMediaKey()) return;

        int act = w.actionOf(key);
        Intent cmd = new Intent(context, MusicService.class);
        cmd.setAction(act == 0 ? MusicService.CMD_TOGGLE
                : (act == 1 ? MusicService.CMD_NEXT : MusicService.CMD_PREV));
        try {
            androidx.core.content.ContextCompat.startForegroundService(context, cmd);
        } catch (Throwable t) {
            YLog.log("wheel cmd: " + t);
        }
    }
}
