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
        String command = null;

        if (yumi.music.store.WheelStore.ACTION_CUSTOM.equals(a)) {
            String c = intent.getStringExtra("cmd");
            if ("next".equals(c)) key = 1;
            else if ("prev".equals(c)) key = 2;
            else if ("toggle".equals(c)) key = 0;
        } else if ("android.intent.action.MEDIA_BUTTON".equals(a)) {
            KeyEvent ev = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (ev == null) return;
            command = MusicService.commandForKey(ev.getKeyCode());
            if (command == null || !MusicService.claimMediaKey(ev)) return;
            if (MusicService.CMD_TOGGLE.equals(command)) key = 0;
            else if (MusicService.CMD_NEXT.equals(command)) key = 1;
            else if (MusicService.CMD_PREV.equals(command)) key = 2;
            if (proto == 1) {
                if (key == 1) key = 2;
                else if (key == 2) key = 1;
            }
        }
        if (key >= 0) {
            int act = w.actionOf(key);
            command = act == 0 ? MusicService.CMD_TOGGLE
                    : (act == 1 ? MusicService.CMD_NEXT : MusicService.CMD_PREV);
        }
        if (command == null) return;
        Intent cmd = new Intent(context, MusicService.class);
        cmd.setAction(command);
        try {
            androidx.core.content.ContextCompat.startForegroundService(context, cmd);
        } catch (Throwable t) {
            YLog.log("wheel cmd: " + t);
        }
    }
}
