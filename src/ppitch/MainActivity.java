package ppitch;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

public class MainActivity extends Activity {
    GameView view; Sfx sfx; Meta meta;

    static class PrefsKV implements Meta.KV {
        final SharedPreferences sp; final SharedPreferences.Editor ed;
        PrefsKV(SharedPreferences s) { sp = s; ed = s.edit(); }
        public int get(String k, int d) { return sp.getInt(k, d); }
        public void put(String k, int v) { ed.putInt(k, v); }
        public String getStr(String k, String d) { return sp.getString(k, d); }
        public void putStr(String k, String v) { ed.putString(k, v); }
        public void commit() { ed.apply(); }
    }

    public void promptTeamName() {
        runOnUiThread(new Runnable() {
            public void run() {
                final android.widget.EditText input = new android.widget.EditText(MainActivity.this);
                input.setText(meta.teamName());
                input.setHint("اكتب اسم الفريق هنا");
                new android.app.AlertDialog.Builder(MainActivity.this)
                        .setTitle("تعديل اسم الفريق")
                        .setView(input)
                        .setPositiveButton("حفظ", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                String name = input.getText().toString();
                                if (!name.trim().isEmpty()) {
                                    meta.setCustomTeamName(name);
                                    if (view != null) view.invalidate();
                                }
                            }
                        })
                        .setNegativeButton("إلغاء", null)
                        .show();
            }
        });
    }

    public void promptRoomCode(final GameView gv) {
        runOnUiThread(new Runnable() {
            public void run() {
                final android.widget.EditText input = new android.widget.EditText(MainActivity.this);
                input.setHint("كود الغرفة (٦ خانات، مثل K7M2QX)");
                input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
                new android.app.AlertDialog.Builder(MainActivity.this)
                        .setTitle("انضمام لغرفة")
                        .setView(input)
                        .setPositiveButton("اتصال", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                String code = input.getText().toString().trim();
                                if (!code.isEmpty()) {
                                    gv.startJoining(code);
                                }
                            }
                        })
                        .setNegativeButton("إلغاء", null)
                        .show();
            }
        });
    }

    /** Sends the room code wherever the player wants: WhatsApp, a message, anywhere. */
    public void shareRoomCode(final String code) {
        if (code == null || code.isEmpty()) return;
        runOnUiThread(new Runnable() {
            public void run() {
                try {
                    android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(android.content.Intent.EXTRA_TEXT,
                            "تعال نلعب هاتريك أونلاين — كود الغرفة: " + code);
                    send.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(android.content.Intent.createChooser(send, "شارك كود الغرفة")
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) { }
            }
        });
    }

    /** The relay address, editable on the phone so a new server never needs a new build. */
    public void promptServerUrl(final GameView gv) {
        runOnUiThread(new Runnable() {
            public void run() {
                final android.widget.EditText input = new android.widget.EditText(MainActivity.this);
                String now = meta.kv.getStr(NetConfig.KEY, "");
                input.setText(now == null ? "" : now);
                input.setHint("فاضي = الخادم الافتراضي · مثال: power-pitch-relay.onrender.com");
                input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
                new android.app.AlertDialog.Builder(MainActivity.this)
                        .setTitle("عنوان خادم اللعب")
                        .setView(input)
                        .setPositiveButton("حفظ", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                NetConfig.set(meta, input.getText().toString());
                                if (view != null) view.invalidate();
                            }
                        })
                        .setNegativeButton("إلغاء", null)
                        .show();
            }
        });
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        meta = new Meta(new PrefsKV(getSharedPreferences("powerpitch", MODE_PRIVATE)));
        sfx = new Sfx(this); sfx.sfxOn = meta.sfx(); sfx.musicOn = meta.music();
        view = new GameView(this, meta, sfx);
        setContentView(view);
        hideBars();
        applyFrameRate(meta.frameTarget());
    }
    /** Ask the display for a frame rate: the window's preferred refresh rate is the portable way in. */
    void applyFrameRate(int rate) {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.preferredRefreshRate = rate;
            getWindow().setAttributes(lp);
        } catch (Throwable t) { /* some devices refuse a rate; play continues at the panel's own speed */ }
    }
    void hideBars() { getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION); }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }
    private final android.os.Handler away = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable awayTick = new Runnable() {
        public void run() {
            if (view != null) view.netTickAway();
            away.postDelayed(this, 100);
        }
    };

    @Override protected void onResume() {
        super.onResume();
        sfx.startMusic();
        away.removeCallbacks(awayTick);
    }

    @Override protected void onPause() {
        super.onPause();
        sfx.pauseMusic();
        if (view != null) view.onPause2();
        // the app is in the background: keep the online session ticking so a dropped socket
        // comes back on its own instead of being found dead when the player returns
        away.removeCallbacks(awayTick);
        away.postDelayed(awayTick, 100);
    }
    @Override protected void onDestroy() { super.onDestroy(); if (view != null) view.leaveOnline(); sfx.release(); }
    @Override public void onBackPressed() {
        if (view != null && view.screen == GameView.S_MATCH) { view.paused = true; return; }
        if (view != null && view.screen == GameView.S_ONLINE) { view.leaveOnline(); return; }
        if (view != null && view.screen != GameView.S_MENU) { view.screen = GameView.S_MENU; return; }
        super.onBackPressed();
    }
}

