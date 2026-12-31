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

    void setupSize(int w, int h) {
        act = Robolectric.buildActivity(MainActivity.class).create().start().resume().visible().get();
        v = act.view; assertNotNull(v);
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); cv = new Canvas(bmp);
    }
    void tapAt(float fx, float fy, int w, int h) { touch(MotionEvent.ACTION_DOWN, 0, fx * w, fy * h); touch(MotionEvent.ACTION_UP, 0, fx * w, fy * h); frame(2); }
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
    void lobShot() { touch(MotionEvent.ACTION_DOWN, 0, 0.892f * 2400, 0.44f * 1080); frame(15); touch(MotionEvent.ACTION_UP, 0, 0.892f * 2400, 0.44f * 1080); frame(2); }
    void dribbleTap() { tapBtnAt(0.811f, 0.58f); }

    @Test public void everyScreenAndFullMatch() {
        setup(); frame(3);
        // v0.58: the game opens on the splash card, and a tap takes it to the first-run screen
        assertEquals(GameView.S_SPLASH, v.screen);
        shot("splash");
        tapBtnAt(0.5f, 0.5f);
        assertEquals(GameView.S_WELCOME, v.screen);
        v.meta.setOnboarded(); v.screen = GameView.S_MENU; frame(2);
        assertEquals(GameView.S_MENU, v.screen);
        // each menu screen (3 columns: 0.215 / 0.5 / 0.785, rows 0.44 / 0.57)
        v.screen = GameView.S_LADDER; frame(3);
        v.screen = GameView.S_CHALS; frame(3);
        // a challenge starts on its pre-match guide
        v.startChallenge(0); assertEquals(GameView.S_PRE, v.screen); frame(3);
        tapBtnAt(0.5f, 0.905f); assertEquals(GameView.S_TUT, v.screen); assertEquals(1, v.mode); frame(3);
        tapBtnAt(0.5f, 0.905f); assertEquals(GameView.S_MATCH, v.screen); assertTrue(v.meta.tutorialDone());
        frame(20); v.paused = true; frame(2); tapBtnAt(0.32f, 0.786f); assertEquals(GameView.S_CHALS, v.screen); frame(2);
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
        v.startMatch(0); frame(2); assertEquals(GameView.S_PRE, v.screen); tapBtnAt(0.5f, 0.905f); frame(2); assertEquals(GameView.S_MATCH, v.screen);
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
            if (guard % 55 == 20) dribbleTap(); // dribble
            if (guard % 90 == 45) tap((0.045f + 0.055f * r.nextInt(4)) * 2400, 0.48f * 1080); // power row
            if (guard == 300) { tapBtnAt(0.954f, 0.096f); assertTrue(v.paused); frame(2); tapBtnAt(0.683f, 0.786f); assertFalse(v.paused); }
        }
        if (v.screen == GameView.S_AD) { frame(160); tapBtnAt(0.5f, 0.83f); }
        assertEquals("match should end on result screen", GameView.S_RESULT, v.screen); assertNotNull(v.result);
        frame(5);
        System.out.println("RESULT win=" + v.result.win + " " + v.result.goalsFor + "-" + v.result.goalsAgainst + " coinsNow=" + v.meta.coins() + " guardFrames=" + guard);
        assertTrue(v.liveBtns.size() >= 2);
        // restart, quit via pause
        v.hitButtons(v.liveBtns.get(0).r.centerX(), v.liveBtns.get(0).r.centerY()); frame(2);
        if (v.screen == GameView.S_PRE) { tapBtnAt(0.5f, 0.905f); frame(2); } // "next stage" goes through the pre-match screen
        assertEquals(GameView.S_MATCH, v.screen); frame(30);
        v.paused = true; frame(2); tapBtnAt(0.32f, 0.786f); assertEquals(GameView.S_LADDER, v.screen); frame(2);
        // challenge forced win completes the challenge and pays out
        int coins1 = v.meta.coins(); v.startChallenge(0); frame(2); tapBtnAt(0.5f, 0.905f); frame(5);
        v.sim.t[0].goals = 5; v.sim.winner = 0; v.sim.over = true; frame(3);
        assertEquals(GameView.S_RESULT, v.screen); assertTrue(v.meta.chalDone(0)); assertTrue(v.meta.coins() > coins1);
        // all 12 ladder arenas draw
        for (int o = 0; o < 12; o++) { v.meta.kv.put("ladder", 11); v.startMatch(o); frame(1); tapBtnAt(0.5f, 0.905f); frame(120); assertEquals(GameView.S_MATCH, v.screen); }
        // ad slot: fifth finished match puts a full-page ad between the pitch and the result
        {
            v.meta.kv.put("adStage", 4); v.meta.kv.commit();
            v.startMatch(0); frame(1); tapBtnAt(0.5f, 0.905f); frame(3);
            v.sim.t[0].goals = 2; v.sim.t[1].goals = 0; v.sim.winner = 0; v.sim.over = true; frame(3);
            assertEquals("fifth match should show the ad", GameView.S_AD, v.screen);
            frame(160); tapBtnAt(0.5f, 0.83f); assertEquals(GameView.S_RESULT, v.screen);
            v.meta.kv.put("adStage", 0); v.meta.kv.commit();
        }
        // persistence across activity re-create
        int coins = v.meta.coins(); Activity a2 = Robolectric.buildActivity(MainActivity.class).create().get(); assertEquals(coins, ((MainActivity) a2).meta.coins());
    }
    @Test public void hudAtPhoneWidths() throws Exception {
        new java.io.File("/tmp/shots").mkdirs();
        int[][] sizes = {{960, 540}, {1280, 720}, {1600, 720}, {2400, 1080}};
        for (int[] sz : sizes) {
            setupSize(sz[0], sz[1]);
            v.meta.setOnboarded(); v.meta.setTutorialDone(); v.screen = GameView.S_MENU; frame(2);
            v.meta.kv.put("kmode", 2); v.meta.kv.commit();
            v.startMatch(0); frame(1); tapAt(0.5f, 0.905f, sz[0], sz[1]); frame(3);
            assertEquals("in match at " + sz[0] + "x" + sz[1], GameView.S_MATCH, v.screen);
            v.sim.pause = 0; frame(40);
            // keeper mode 2 with the ball coming at him: the two dive targets are on screen
            Sim.Player o = v.sim.t[1].p[1];
            float[] ky = {30, 38, 44, 50, 54};
            for (int p2 = 0; p2 < ky.length && !v.diveOn; p2++) for (int k = 0; k < 4 && !v.diveOn; k++) {
                o.x = 22; o.y = 30; v.sim.ball.owner = o; v.sim.pause = 0;
                Sim.Player kp = v.sim.t[0].p[Sim.GK]; kp.y = ky[p2]; kp.x = 5; v.sim.active = kp; v.sim.keeperCtl = true; v.sim.keeperMode = 2;
                for (Sim.Player q : v.sim.t[0].p) if (!q.isKeeper()) { q.x = 55; q.y = 40; }
                frame(1);
            }
            assertTrue("keeper is active at " + sz[0] + "x" + sz[1], v.sim.active != null && v.sim.active.isKeeper());
            System.out.println("diveOn at " + sz[0] + "x" + sz[1] + " = " + v.diveOn);
            if (v.diveOn) for (int i = 0; i < 2; i++) assertTrue("dive target " + i + " fully on screen at " + sz[0] + "x" + sz[1] + " x=" + v.dvx[i] + " y=" + v.dvy[i] + " r=" + v.dvr[i],
                    v.dvx[i] - v.dvr[i] >= 0 && v.dvx[i] + v.dvr[i] <= sz[0] && v.dvy[i] - v.dvr[i] >= 0 && v.dvy[i] + v.dvr[i] <= sz[1]);
            shot("hud_" + sz[0] + "x" + sz[1]);
        }
    }
    void shot(String n) throws Exception { frame(1); java.io.FileOutputStream o = new java.io.FileOutputStream("/tmp/shots/" + n + ".png"); bmp.compress(Bitmap.CompressFormat.PNG, 100, o); o.close(); }
    @Test public void screenshots() throws Exception {
        new java.io.File("/tmp/shots").mkdirs(); setup(); frame(3); shot("welcome");
        v.meta.setOnboarded(); v.screen = GameView.S_MENU; frame(3); shot("menu");
        v.screen = GameView.S_CUP; shot("cup0"); v.meta.cupStart(); shot("cup1"); v.meta.kv.put("cupSt", 1); v.meta.kv.commit(); shot("cup2"); v.meta.kv.put("cupSt", 2); v.meta.kv.commit(); shot("cup3"); v.meta.kv.put("cupSt", 4); v.meta.kv.put("cupOut", 0); v.meta.kv.commit(); shot("cup4"); v.meta.kv.put("cupOut", 1); v.meta.kv.commit(); shot("cup5"); v.meta.kv.put("cupSt", 2); v.meta.kv.put("cupOut", 0); v.meta.kv.commit();
        v.screen = GameView.S_LEAGUE; shot("league_intro"); v.meta.leagueStart(); frame(2); shot("league_table");
        v.screen = GameView.S_STATS; shot("stats");
        v.screen = GameView.S_SQUAD; v.tab = 4; shot("identity");
        v.screen = GameView.S_CHALS; shot("chals");
        v.screen = GameView.S_LADDER; shot("ladder");
        v.screen = GameView.S_SQUAD; v.tab = 0; shot("squad_players"); v.tab = 1; shot("squad_formations"); v.tab = 2; shot("squad_powers"); v.tab = 3; shot("squad_look");
        v.meta.setSquadN(10); v.tab = 1; shot("squad_formations_10v10"); v.meta.setSquadN(5);
        v.screen = GameView.S_MISSIONS; shot("missions"); v.screen = GameView.S_SETTINGS; shot("settings");
        v.screen = GameView.S_MENU; frame(2); shot("menu_with_banner");
        v.screen = GameView.S_AD; v.adT = 2.2f; frame(2); shot("ad_countdown"); v.adT = 0; frame(2); shot("ad_interstitial"); v.screen = GameView.S_MENU; frame(1);
        // pre-match guide screen (first match only, separate screen)
        v.startMatch(0); assertEquals(GameView.S_PRE, v.screen); frame(3); shot("pre_match");
        tapBtnAt(0.5f, 0.905f); assertEquals(GameView.S_TUT, v.screen); frame(3); shot("guide");
        tapBtnAt(0.5f, 0.905f); assertEquals(GameView.S_MATCH, v.screen); frame(3); shot("match_intro");
        // open play early in a match (no overlays on the pitch)
        frame(90); shot("match_play");
        v.meta.kv.put("cam", 1); v.meta.kv.commit(); frame(60); shot("match_cam1"); v.meta.kv.put("cam", 2); v.meta.kv.commit(); frame(60); shot("match_cam2");
        v.meta.kv.put("cam", 3); v.meta.kv.commit(); frame(70); shot("match_cam3_high");
        v.meta.kv.put("cam", 4); v.meta.kv.commit(); frame(70); shot("match_cam4_tight");
        v.meta.kv.put("cam", 5); v.meta.kv.commit(); frame(70); shot("match_cam6_side");
        v.meta.kv.put("cam", 6); v.meta.kv.commit(); frame(70); shot("match_cam7_top");
        v.meta.kv.put("cam", 7); v.meta.kv.commit(); frame(70); shot("match_cam8_broadcast");
        v.meta.kv.put("cam", 8); v.meta.kv.commit(); frame(90); shot("match_cam5_auto");
        { v.paused = true; frame(2); shot("pause_menu"); v.paused = false; frame(1); }
        v.meta.kv.put("cam", 0); v.meta.kv.commit(); frame(20);
        // v0.39: the ball out of play becomes a corner / throw-in restart with a banner
        { v.sim.pause = 0; v.sim.kickoffPause = false;
          v.sim.ball.owner = null; v.sim.ball.x = 99.4f; v.sim.ball.y = 18f; v.sim.ball.vx = 40f; v.sim.ball.vy = 0; v.sim.ball.lastTouch = v.sim.t[1].p[2];
          frame(2); assertTrue("corner restart", v.sim.restartType == Sim.R_CORNER); shot("restart_corner"); frame(30); }
        // v0.36: dribble button next to pass and shoot, abilities locked until the first goal
        { v.sim.pause = 0; v.sim.kickoffPause = false; v.sim.restartType = 0; v.sim.t[0].cd[0] = 0;
          shot("hud_abilities_locked");
          int before = v.sim.userPowers; boolean lockedBlocked = v.sim.usePower(0, 0); assertFalse("abilities refuse before a goal", lockedBlocked);
          v.sim.t[0].goals = 1; v.sim.pause = 0; v.sim.t[0].cd[0] = 0; frame(3); v.sim.pause = 0; v.sim.t[0].cd[0] = 0; shot("hud_abilities_unlocked");
          assertTrue("abilities open after a goal", v.sim.usePower(0, 0)); assertTrue(v.sim.userPowers > before);
          Sim.Player dr = v.sim.active;
          if (dr == null || dr.isKeeper()) { dr = v.sim.t[0].p[1]; v.sim.switchTo(dr); }
          v.sim.ball.owner = dr; dr.dribCd = 0; dr.fx = 1; dr.fy = 0;
          dribbleTap(); assertTrue("dribble from the HUD fires", dr.dribCd > 2f); frame(5); shot("dribble_stepover");
          for (Sim.Player q : v.sim.t[1].p) { q.frozen = 0; q.stun = 0; }
        }
        { Sim.Player o = v.sim.t[1].p[4]; o.x = 18; o.y = 24; v.sim.ball.owner = o; v.sim.pause = 0; for (Sim.Player q : v.sim.t[0].p) if (!q.isKeeper()) { q.x = 60; q.y = 50; } frame(3); assertTrue("keeper active p=" + v.sim.pause + " over=" + v.sim.over + " act=" + (v.sim.active == null ? "null" : v.sim.active.role + "@" + v.sim.active.x) + " own=" + (v.sim.ball.owner == null ? "null" : v.sim.ball.owner.team + "@" + v.sim.ball.owner.x) + " g=" + v.sim.t[1].goals, v.sim.active != null && v.sim.active.isKeeper()); shot("match_keeper"); }
        // charge-to-shoot aim UI
        if (v.sim.active != null) { v.sim.ball.owner = v.sim.active; touch(MotionEvent.ACTION_DOWN, 0, 0.905f * 2400, 0.775f * 1080); frame(10); shot("match_charge"); touch(MotionEvent.ACTION_UP, 0, 0.905f * 2400, 0.775f * 1080); }
        v.startMatch(0); frame(2); tapBtnAt(0.5f, 0.905f); frame(5); assertEquals("start tap on pre-match, screen=" + v.screen, GameView.S_MATCH, v.screen); v.sim.pause = 0; frame(150); v.sim.pause = 0; v.sim.kickoffPause = false; v.sim.restartType = 0; v.sim.ball.owner = null; v.sim.ball.noPick = 0; for (Sim.Player q : v.sim.t[1].p) { q.y = 3; q.x = 80; } v.sim.ball.x = 98f; v.sim.ball.y = 30; v.sim.ball.vx = 40; v.sim.ball.vy = 0; frame(12); System.out.println("RECN " + v.recN + " rep " + v.rep + " p " + v.sim.pause); assertTrue("goal scored screen=" + v.screen + " g=" + v.sim.t[0].goals + "-" + v.sim.t[1].goals + " bx=" + v.sim.ball.x + " by=" + v.sim.ball.y + " bz=" + v.sim.ball.z + " over=" + v.sim.over + " time=" + v.sim.time, v.sim.t[0].goals + v.sim.t[1].goals > 0); shot("goal_banner"); frame(40); shot("goal_celebrate"); v.sim.pause = v.repLen * 0.5f; assertTrue("replay on rep=" + v.rep + " recN=" + v.recN + " len=" + v.repLen + " p=" + v.sim.pause + " fl=" + v.sim.goalFlash, v.replaying(v.sim)); shot("goal_replay");
        for (int o : new int[]{0, 1, 2, 3}) { v.meta.kv.put("arenaSel", 5); v.meta.kv.commit(); v.meta.kv.put("ladder", 11); v.startMatch(o); frame(1); tapBtnAt(0.5f, 0.905f); frame(200); for (int k = 0; k < 6; k++) { v.sim.usePower(0, k % 3); } frame(40); shot("match_arena" + o); }
        // lob charge UI
        if (v.sim.active != null) { v.sim.ball.owner = v.sim.active; touch(MotionEvent.ACTION_DOWN, 0, 0.70f * 2400, 0.715f * 1080); frame(10); shot("match_lob"); touch(MotionEvent.ACTION_UP, 0, 0.70f * 2400, 0.715f * 1080); }
        // challenge match (target shown in HUD)
        v.startChallenge(2); frame(1); tapBtnAt(0.5f, 0.905f); frame(200); shot("match_challenge");
        // pre-match settings: pick 10 v 10 on the chips and play it
        v.meta.setSquadN(5); v.meta.setDifficulty(1); v.meta.setMatchLen(90);
        v.startMatch(0); frame(3); shot("pre_match_5v5");
        v.meta.setSquadN(10); v.meta.setDifficulty(3); v.meta.setMatchLen(180); frame(3); shot("pre_match_10v10");
        tapBtnAt(0.5f, 0.905f); assertEquals(GameView.S_MATCH, v.screen); frame(3); shot("match_intro_10v10");
        frame(120); shot("match_10v10");
        assertEquals(10, v.sim.t[0].p.length); assertEquals(10, v.sim.t[1].p.length);
        assertEquals(180f, v.sim.matchLen, 0.01f);
        frame(240); shot("match_10v10_late");
        v.meta.setSquadN(5); v.meta.setDifficulty(1); v.meta.setMatchLen(90); v.meta.kv.commit();
        // result screen
        v.sim.t[0].goals = 2; v.sim.winner = 0; v.sim.over = true; frame(3); shot("result");
        // league match + league result
        v.meta.leagueStart(); v.startLeagueMatch(); frame(2); tapBtnAt(0.5f, 0.905f); frame(3); assertNotNull(v.sim); v.sim.t[0].goals = 3; v.sim.t[1].goals = 1; v.sim.winner = 0; v.sim.over = true; frame(3); shot("result_league"); v.screen = GameView.S_LEAGUE; frame(2); shot("league_table_played");
    }
}

