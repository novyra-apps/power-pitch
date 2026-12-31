package ppitch;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Keeps the app in the foreground for as long as a room is open.
 *
 * A phone that switches apps (or turns the screen off) may have its process frozen, and a frozen
 * process cannot answer the relay or take a dropped socket back: the other player then waits for a
 * "ready" that never comes. A foreground service with a quiet notification stops that, and the
 * session keeps ticking from here too, so the room survives the player looking away.
 */
public class NetKeepService extends Service {

    static final String CHANNEL = "pp-room";
    static final int NOTE_ID = 4711;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        public void run() {
            GameView.onlineAwayTick();
            handler.postDelayed(this, 250);
        }
    };

    public static void open(Context c) {
        if (c == null) return;
        try {
            Intent i = new Intent(c, NetKeepService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) { }
    }

    public static void close(Context c) {
        if (c == null) return;
        try { c.stopService(new Intent(c, NetKeepService.class)); } catch (Exception ignored) { }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) nm.createNotificationChannel(
                        new NotificationChannel(CHANNEL, "الغرفة المفتوحة", NotificationManager.IMPORTANCE_LOW));
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
            b.setContentTitle("هاتريك").setContentText("غرفتك مفتوحة — ارجع للعبة")
             .setSmallIcon(android.R.drawable.ic_menu_compass).setOngoing(true);
            startForeground(NOTE_ID, b.build());
        } catch (Exception ignored) { }
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 250);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
