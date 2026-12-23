package ppitch;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.MotionEvent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SmokeTest {
    MainActivity act; GameView v; Canvas cv; Bitmap bmp;

    void setup() {
        act = Robolectric.buildActivity(MainActivity.class).create().start().resume().visible().get();
        v = act.view; assertNotNull(v);
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY));
        v.layout(0, 0, 2400, 1080);
        bmp = Bitmap.createBitmap(2400, 1080, Bitmap.Config.ARGB_8888); cv = new Canvas(bmp);
    }
    void frame(int n) { for (int i = 0; i < n; i++) { v.lastNs -= 16_000_000L; v.onDraw(cv); } }
    void touch(int action, int id, float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(t, t, action, x, y, 0); v.onTouchEvent(e); e.recycle();
    }
    void drag(float x, float y) { long t = SystemClock.uptimeMillis(); MotionEvent m = MotionEvent.obtain(t, t, MotionEvent.ACTION_MOVE, x, y, 0); v.onTouchEvent(m); m.recycle(); }
    void tap(float x, float y) { touch(MotionEvent.ACTION_DOWN, 0, x, y); touch(MotionEvent.ACTION_UP, 0, x, y); frame(2); }
    void tapBtnAt(float fx, float fy) { tap(fx * 2400, fy * 1080); }
    void chargeShot() { touch(MotionEvent.ACTION_DOWN, 0, 0.905f * 2400, 0.775f * 1080); frame(18); touch(MotionEvent.ACTION_UP, 0, 0.905f * 2400, 0.775f * 1080); frame(2); }
    void lobShot() { touch(MotionEvent.ACTION_DOWN, 0, 0.82f * 2400, 0.55f * 1080); frame(15); touch(MotionEvent.ACTION_UP, 0, 0.82f * 2400, 0.55f * 1080); frame(2); }

    @Test public void everyScreenAndFullMatch() {
        setup(); frame(3);
        assertEquals(GameView.S_WELCOME, v.screen);
        v.meta.setOnboarded(); v.screen = GameView.S_MENU; frame(2);
        assertEquals(GameView.S_MENU, v.screen);
        // each menu screen (3 columns: 0.215 / 0.5 / 0.785, rows 0.44 / 0.57)
        v.screen = GameView.S_LADDER; frame(3);
        v.screen = GameView.S_CHALS; frame(3);
        // a challenge starts on its pre-match guide
        v.startChallenge(0); assertEquals(GameView.S_TUT, v.screen); assertEquals(1, v.mode); frame(3);
        tapBtnAt(0.5f, 0.905f); assertEquals(GameView.S_MATCH, v.screen); assertTrue(v.meta.tutorialDone());
        frame(20); v.paused = true; frame(2); tapBtnAt(0.5f, 0.57f); assertEquals(GameView.S_CHALS, v.screen); frame(2);
        v.screen = GameView.S_SQUAD; frame(3);
        for (int t = 0; t < 3; t++) { v.tab = t; frame(3); for (int i = 0; i < v.liveBtns.size(); i++) { GameView.Btn b = v.liveBtns.get(i); v.hitButtons(b.r.centerX(), b.r.centerY()); frame(1); } }
        v.screen = GameView.S_MISSIONS; frame(3);
        for (int i = 0; i < v.liveBtns.size(); i++) { GameView.Btn b = v.liveBtns.get(i); v.hitButtons(b.r.centerX(), b.r.centerY()); frame(1); }
        v.screen = GameView.S_SETTINGS; frame(3);
        for (int i = 0; i < v.liveBtns.size(); i++) { GameView.Btn b = v.liveBtns.get(i); v.hitButtons(b.r.centerX(), b.r.centerY()); frame(1); }
        v.screen = GameView.S_MENU; frame(1);
        // ad placeholder
        assertTrue(v.meta.giftReady()); int c0 = v.meta.coins(); assertTrue(v.meta.claimGift()); assertEquals(c0 + 50, v.meta.coins()); assertFalse(v.meta.giftReady());
        // match: no in-match overlay anymore (guide was already completed above)
        v.startMatch(0); frame(2); assertEquals(GameView.S_MATCH, v.screen);
        int guard = 0; java.util.Random r = new java.util.Random(1); boolean joyHeld = false;
        while (v.screen == GameView.S_MATCH && guard++ < 60 * 400) {
            frame(1);
            int ph = guard % 40;
            if (ph == 0) { touch(MotionEvent.ACTION_DOWN, 0, 300, 700); joyHeld = true; }
            else if (joyHeld && ph < 15) drag(300 + ph * 12, 700 - ph * 7);
            else if (joyHeld && ph == 15) { touch(MotionEvent.ACTION_UP, 0, 480, 605); joyHeld = false; }
            if (guard % 50 == 25) chargeShot(); // shoots with ball, tackles without
            if (guard % 70 == 35) lobShot(); // lob with ball
            if (guard % 60 == 30) tapBtnAt(0.81f, 0.85f); // pass with ball, switch without
            if (guard % 90 == 45) tap((0.045f + 0.055f * r.nextInt(4)) * 2400, 0.48f * 1080); // power row
            if (guard == 300) { tapBtnAt(0.954f, 0.096f); assertTrue(v.paused); frame(2); tapBtnAt(0.5f, 0.41f); assertFalse(v.paused); }
        }
        assertEquals("match should end on result screen", GameView.S_RESULT, v.screen); assertNotNull(v.result);
        frame(5);
        System.out.println("RESULT win=" + v.result.win + " " + v.result.goalsFor + "-" + v.result.goalsAgainst + " coinsNow=" + v.meta.coins() + " guardFrames=" + guard);
        assertTrue(v.liveBtns.size() >= 2);
        // restart, quit via pause
        v.hitButtons(v.liveBtns.get(0).r.centerX(), v.liveBtns.get(0).r.centerY()); assertEquals(GameView.S_MATCH, v.screen); frame(30);
        v.paused = true; frame(2); tapBtnAt(0.5f, 0.57f); assertEquals(GameView.S_LADDER, v.screen); frame(2);
        // challenge forced win completes the challenge and pays out
        int coins1 = v.meta.coins(); v.startChallenge(0); frame(5);
        v.sim.t[0].goals = 5; v.sim.winner = 0; v.sim.over = true; frame(3);
        assertEquals(GameView.S_RESULT, v.screen); assertTrue(v.meta.chalDone(0)); assertTrue(v.meta.coins() > coins1);
        // all 12 ladder arenas draw
        for (int o = 0; o < 12; o++) { v.meta.kv.put("ladder", 11); v.startMatch(o); frame(120); assertEquals(GameView.S_MATCH, v.screen); }
        // persistence across activity re-create
        int coins = v.meta.coins(); Activity a2 = Robolectric.buildActivity(MainActivity.class).create().get(); assertEquals(coins, ((MainActivity) a2).meta.coins());
    }
    void shot(String n) throws Exception { frame(1); java.io.FileOutputStream o = new java.io.FileOutputStream("/tmp/shots/" + n + ".png"); bmp.compress(Bitmap.CompressFormat.PNG, 100, o); o.close(); }
    @Test public void screenshots() throws Exception {
        new java.io.File("/tmp/shots").mkdirs(); setup(); frame(3); shot("welcome");
        v.meta.setOnboarded(); v.screen = GameView.S_MENU; frame(3); shot("menu");
        v.screen = GameView.S_CUP; shot("cup0"); v.meta.cupStart(); shot("cup1"); v.meta.kv.put("cupSt", 1); v.meta.kv.commit(); shot("cup2"); v.meta.kv.put("cupSt", 2); v.meta.kv.commit(); shot("cup3"); v.meta.kv.put("cupSt", 4); v.meta.kv.put("cupOut", 0); v.meta.kv.commit(); shot("cup4"); v.meta.kv.put("cupOut", 1); v.meta.kv.commit(); shot("cup5"); v.meta.kv.put("cupSt", 2); v.meta.kv.put("cupOut", 0); v.meta.kv.commit();
        v.screen = GameView.S_LEAGUE; shot("league_intro"); v.meta.leagueStart(); frame(2); shot("league_table");
        v.screen = GameView.S_STATS; shot("stats");
        v.screen = GameView.S_SQUAD; v.tab = 3; shot("identity");
        v.screen = GameView.S_CHALS; shot("chals");
        v.screen = GameView.S_LADDER; shot("ladder");
        v.screen = GameView.S_SQUAD; v.tab = 0; shot("squad_players"); v.tab = 1; shot("squad_powers"); v.tab = 2; shot("squad_look");
        v.screen = GameView.S_MISSIONS; shot("missions"); v.screen = GameView.S_SETTINGS; shot("settings");
        // pre-match guide screen (first match only, separate screen)
        v.startMatch(0); assertEquals(GameView.S_TUT, v.screen); frame(3); shot("guide");
        tapBtnAt(0.5f, 0.905f); assertEquals(GameView.S_MATCH, v.screen); frame(3); shot("match_intro");
        // open play early in a match (no overlays on the pitch)
        frame(30); shot("match_play");
        v.meta.kv.put("cam", 1); v.meta.kv.commit(); frame(60); shot("match_cam1"); v.meta.kv.put("cam", 2); v.meta.kv.commit(); frame(60); shot("match_cam2"); v.meta.kv.put("cam", 0); v.meta.kv.commit(); frame(20);
        { Sim.Player o = v.sim.t[1].p[4]; o.x = 18; o.y = 24; v.sim.ball.owner = o; v.sim.pause = 0; for (Sim.Player q : v.sim.t[0].p) if (!q.isKeeper()) { q.x = 60; q.y = 50; } frame(3); assertTrue("keeper active p=" + v.sim.pause + " over=" + v.sim.over + " act=" + (v.sim.active == null ? "null" : v.sim.active.role + "@" + v.sim.active.x) + " own=" + (v.sim.ball.owner == null ? "null" : v.sim.ball.owner.team + "@" + v.sim.ball.owner.x) + " g=" + v.sim.t[1].goals, v.sim.active != null && v.sim.active.isKeeper()); shot("match_keeper"); }
        // charge-to-shoot aim UI
        if (v.sim.active != null) { v.sim.ball.owner = v.sim.active; touch(MotionEvent.ACTION_DOWN, 0, 0.905f * 2400, 0.775f * 1080); frame(10); shot("match_charge"); touch(MotionEvent.ACTION_UP, 0, 0.905f * 2400, 0.775f * 1080); }
        v.startMatch(0); frame(5); v.sim.pause = 0; frame(150); v.sim.ball.owner = null; for (Sim.Player q : v.sim.t[1].p) { q.y = 3; q.x = 80; } v.sim.ball.x = 98f; v.sim.ball.y = 30; v.sim.ball.vx = 40; v.sim.ball.vy = 0; frame(12); System.out.println("RECN " + v.recN + " rep " + v.rep + " p " + v.sim.pause); assertTrue("goal scored", v.sim.t[0].goals + v.sim.t[1].goals > 0); shot("goal_banner"); frame(40); shot("goal_celebrate"); v.sim.pause = v.repLen * 0.5f; assertTrue("replay on rep=" + v.rep + " recN=" + v.recN + " len=" + v.repLen + " p=" + v.sim.pause + " fl=" + v.sim.goalFlash, v.replaying(v.sim)); shot("goal_replay");
        for (int o : new int[]{0, 1, 2, 3}) { v.meta.kv.put("arenaSel", 5); v.meta.kv.commit(); v.meta.kv.put("ladder", 11); v.startMatch(o); frame(200); for (int k = 0; k < 6; k++) { v.sim.usePower(0, k % 3); } frame(40); shot("match_arena" + o); }
        // lob charge UI
        if (v.sim.active != null) { v.sim.ball.owner = v.sim.active; touch(MotionEvent.ACTION_DOWN, 0, 0.70f * 2400, 0.715f * 1080); frame(10); shot("match_lob"); touch(MotionEvent.ACTION_UP, 0, 0.70f * 2400, 0.715f * 1080); }
        // challenge match (target shown in HUD)
        v.startChallenge(2); frame(200); shot("match_challenge");
        // result screen
        v.sim.t[0].goals = 2; v.sim.winner = 0; v.sim.over = true; frame(3); shot("result");
        // league match + league result
        v.meta.leagueStart(); v.startLeagueMatch(); frame(3); assertNotNull(v.sim); v.sim.t[0].goals = 3; v.sim.t[1].goals = 1; v.sim.winner = 0; v.sim.over = true; frame(3); shot("result_league"); v.screen = GameView.S_LEAGUE; frame(2); shot("league_table_played");
    }
}

