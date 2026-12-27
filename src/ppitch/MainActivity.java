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
        public void commit() { ed.apply(); }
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
    @Override protected void onResume() { super.onResume(); sfx.startMusic(); }
    @Override protected void onPause() { super.onPause(); sfx.pauseMusic(); if (view != null) view.onPause2(); }
    @Override protected void onDestroy() { super.onDestroy(); sfx.release(); }
    @Override public void onBackPressed() { if (view != null && view.screen == GameView.S_MATCH) { view.paused = true; } else if (view != null && view.screen != GameView.S_MENU) { view.screen = GameView.S_MENU; } else super.onBackPressed(); }
}

