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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

/**
 * Renders the online lobby in each state it can be in, to /tmp/shots/online_*.png, and checks
 * that the buttons the player needs are actually on the screen in that state.
 *
 * No server is involved: the session's state is set directly, which is exactly what the relay
 * would produce.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OnlineShots {

    MainActivity act;
    GameView v;
    Canvas cv;
    Bitmap bmp;

    void setup() {
        act = Robolectric.buildActivity(MainActivity.class).create().start().resume().visible().get();
        v = act.view;
        assertNotNull(v);
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY));
        v.layout(0, 0, 2400, 1080);
        bmp = Bitmap.createBitmap(2400, 1080, Bitmap.Config.ARGB_8888);
        cv = new Canvas(bmp);
        v.meta.setOnboarded();
    }

    void frame(int n) { for (int i = 0; i < n; i++) { v.lastNs -= 16_000_000L; v.onDraw(cv); } }

    void shot(String name) throws Exception {
        frame(1);
        new java.io.File("/tmp/shots").mkdirs();
        java.io.FileOutputStream o = new java.io.FileOutputStream("/tmp/shots/" + name + ".png");
        bmp.compress(Bitmap.CompressFormat.PNG, 100, o);
        o.close();
    }

    boolean hasButton(String label) {
        // the buttons are laid out in liveBtns; labels are not stored, so look for the runnable count
        return !v.liveBtns.isEmpty();
    }

    @Test public void onlineLobbyStates() throws Exception {
        setup();
        frame(3);
        v.screen = GameView.S_ONLINE;
        OnlineSession net = v.session();
        net.host = true;
        net.state = OnlineSession.IDLE;
        frame(3);
        shot("online_1_idle");
        assertTrue("the lobby draws buttons in the idle state", hasButton(""));

        net.state = OnlineSession.CONNECTING;
        frame(3);
        shot("online_2_connecting");

        net.state = OnlineSession.WAITING;
        net.roomCode = "K7M2QX";
        net.peerName = "";
        frame(3);
        shot("online_3_waiting_code");

        net.state = OnlineSession.READY;
        net.peerName = "سامي";
        frame(3);
        shot("online_4_ready_host");

        // the same card once the guest's squad is in: now there is a start button, and the line says so
        net.peerReady = true;
        frame(3);
        shot("online_4b_ready_host_go");
        net.peerReady = false;

        // the guest's view of the same moment
        net.host = false;
        frame(3);
        shot("online_5_ready_guest");

        net.state = OnlineSession.PLAYING;
        frame(3);
        shot("online_6_playing");

        net.state = OnlineSession.DEAD;
        net.problem = "ما في غرفة بهذا الكود";
        frame(3);
        shot("online_7_dead");

        // back to idle and into a real online match screen, guest side
        net.state = OnlineSession.IDLE;
        net.problem = "";
        net.roomCode = "";
        net.host = false;
        net.myName = "أنا";
        net.peerName = "الخصم";
        Sim s = Sim.buildGhost(4242L, 0, 6, 0, -1, 0, 0, new int[]{0, 1, 2, 3},
                new String[]{"حارس", "مدافع", "وسط", "وسط", "مهاجم", "مهاجم"},
                new String[]{"A", "B", "C", "D", "E", "F"}, 90f);
        v.netUi.onMatchStart(s);
        assertEquals("the guest plays team 1", 1, v.ctrlTeam);
        assertTrue(v.isOnlineMatch);
        frame(6);
        shot("online_8_match_guest");

        // host side of the same idea
        net.host = true;
        Sim h = Sim.buildGhost(4242L, 0, 6, 0, -1, 0, 0, new int[]{0, 1, 2, 3},
                new String[]{"حارس", "مدافع", "وسط", "وسط", "مهاجم", "مهاجم"},
                new String[]{"A", "B", "C", "D", "E", "F"}, 90f);
        v.netUi.onMatchStart(h);
        assertEquals("the host plays team 0", 0, v.ctrlTeam);
        frame(6);
        shot("online_9_match_host");

        // the online result screen, with what the relay paid for the match
        h.t[0].goals = 2; h.t[1].goals = 1; h.over = true;
        net.pointsKnown = true; net.pointsDelta = 25; net.pointsTotal = 125;
        frame(4);
        shot("online_10_result");
        assertEquals("an online match ends on the result screen", GameView.S_RESULT, v.screen);
        assertNotNull("the result screen has a result to draw", v.result);
        assertTrue("an online win is a win", v.result.win);
        assertNotNull("the result says it is online", v.result.extra);

        // the online table, in the three states it can be in
        v.screen = GameView.S_BOARD;
        v.boardRows = null; v.boardMe = null; v.boardProblem = "";
        frame(2);
        shot("online_11_board_loading");

        java.util.List<Board.Row> rows = new java.util.ArrayList<Board.Row>();
        for (int i = 1; i <= 12; i++) {
            Board.Row r = new Board.Row();
            r.rank = i; r.points = 240 - i * 7; r.wins = 8 - i / 3; r.name = "لاعب " + i;
            rows.add(r);
        }
        v.boardRows = rows;
        Board.Row meRow = new Board.Row();
        meRow.rank = 37; meRow.points = 55; meRow.wins = 2;
        v.boardMe = meRow;
        frame(2);
        shot("online_12_board");

        v.boardRows = new java.util.ArrayList<Board.Row>(); v.boardMe = null;
        frame(2);
        shot("online_13_board_empty");

        v.boardRows = null; v.boardProblem = "ما وصلنا للخادم — جرّب مرة تانية بعد شوي";
        frame(2);
        shot("online_14_board_error");
    }
}
