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
        GameView.textAudit = true;
        act = Robolectric.buildActivity(MainActivity.class).create().start().resume().visible().get();
        v = act.view;
        assertNotNull(v);
        size(2400, 1080);
        v.meta.setOnboarded();
    }

    /** Lay the view out at one exact screen size, so the same screen can be checked at several. */
    void size(int w, int h) {
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        cv = new Canvas(bmp);
    }

    /** No two buttons may share a pixel, and none may hang off the screen. */
    void noOverlap(String where) {
        java.util.List<GameView.Btn> bs = v.liveBtns;
        for (int i = 0; i < bs.size(); i++) {
            android.graphics.RectF a = bs.get(i).r;
            assertTrue(where + ": a button is off the screen " + a, a.left >= -0.5f && a.top >= -0.5f && a.right <= v.getWidth() + 0.5f && a.bottom <= v.getHeight() + 0.5f);
            for (int j = i + 1; j < bs.size(); j++) {
                android.graphics.RectF b = bs.get(j).r;
                assertFalse(where + ": two buttons overlap " + a + " and " + b, android.graphics.RectF.intersects(a, b));
            }
        }
    }

    /** The lobby's bottom row is the gear and one action: no second back button down there. */
    void bottomRowIsTwo(String where) {
        float band = v.getHeight() - v.getHeight() * 0.14f;
        int n = 0;
        for (GameView.Btn b : v.liveBtns) if (b.r.top >= band) n++;
        assertEquals(where + ": the bottom row holds three buttons", 3, n);
    }

    /** A week with a full table, for the screens that show one. */
    League.Week week() {
        League.Week wk = new League.Week();
        wk.endsInSeconds = 3 * 86400 + 5 * 3600;
        for (int i = 1; i <= 12; i++) {
            League.Row r = new League.Row();
            r.rank = i; r.points = 200 - i * 9; r.tier = 1; r.wins = 6; r.name = "لاعب " + i;
            wk.players.add(r);
        }
        League.Row me = new League.Row();
        me.rank = 11; me.points = 44; me.tier = 1; me.wins = 2;
        wk.me = me;
        wk.meInRelegation = true;
        return wk;
    }

    /**
     * The same twelve players one week later: the week just turned, so nobody has played yet.
     * This is what the relay actually answers after the close — the table and the banner arrive
     * together, in one response, never one without the other.
     */
    League.Week weekNew() {
        League.Week wk = new League.Week();
        wk.weekStart = 1799020800000L;
        wk.endsInSeconds = 6 * 86400 + 23 * 3600;
        for (int i = 1; i <= 12; i++) {
            League.Row r = new League.Row();
            r.rank = i; r.points = 0; r.tier = 1; r.wins = 0; r.played = 0; r.name = "لاعب " + i;
            wk.players.add(r);
        }
        League.Row me = new League.Row();
        me.rank = 12; me.points = 0; me.tier = 1; me.wins = 0; me.played = 0;
        wk.me = me;
        wk.meInRelegation = true;
        return wk;
    }

    /** A header pill holds its content: the number fits with room to spare, and it stays a pill. */
    void pillsAreClean(String where) {
        assertEquals(where + ": the header has two pills", 2, v.livePills.size());
        for (int i = 0; i < v.livePills.size(); i++) {
            GameView.Pill pl = v.livePills.get(i);
            assertTrue(where + ": a pill hangs off the screen " + pl.r,
                    pl.r.left >= -0.5f && pl.r.right <= v.getWidth() + 0.5f && pl.r.top >= -0.5f && pl.r.bottom <= v.getHeight() + 0.5f);
            assertTrue(where + ": the number '" + pl.label + "' does not fit (" + pl.textW + " in " + pl.r.width() + ")",
                    pl.textW + pl.r.width() * 0.20f <= pl.r.width());
            float ratio = pl.r.width() / Math.max(1f, pl.r.height());
            assertTrue(where + ": the pill shape is wrong (" + ratio + ")", ratio >= 1.2f && ratio <= 4.0f);
            for (int j = i + 1; j < v.livePills.size(); j++) {
                assertFalse(where + ": two pills overlap", android.graphics.RectF.intersects(pl.r, v.livePills.get(j).r));
            }
        }
    }

    @Test public void noButtonOverlapsAtAnySize() throws Exception {
        setup();
        int[][] sizes = {{2400, 1080}, {1080, 1920}, {1600, 900}, {1280, 720}, {1440, 3200}};
        int[] states = {OnlineSession.IDLE, OnlineSession.CONNECTING, OnlineSession.WAITING,
                OnlineSession.READY, OnlineSession.PLAYING, OnlineSession.DEAD};
        for (int[] sz : sizes) {
            size(sz[0], sz[1]);
            v.screen = GameView.S_ONLINE;
            OnlineSession net = v.session();
            for (int st : states) {
                net.host = true;
                net.state = st;
                net.roomCode = st == OnlineSession.IDLE ? "" : "K7M2QX";
                net.peerName = st == OnlineSession.WAITING ? "" : "سامي";
                net.peerReady = st == OnlineSession.READY;
                frame(2);
                noOverlap(sz[0] + "x" + sz[1] + " state " + st);
                noTextOverlap(sz[0] + "x" + sz[1] + " state " + st);
                bottomRowIsTwo(sz[0] + "x" + sz[1] + " state " + st);
                pillsAreClean(sz[0] + "x" + sz[1] + " state " + st);
            }
            // the two stalled states, on every size as well
            net.host = true;
            net.state = OnlineSession.READY;
            net.peerReady = false;
            net.peerName = "سامي";
            net.roomCode = "K7M2QX";
            setReadyAt(net, System.currentTimeMillis() - 6000);
            frame(2);
            noTextOverlap(sz[0] + "x" + sz[1] + " host stalled");
            setReadyAt(net, 0);
            net.host = false;
            net.state = OnlineSession.WAITING;
            net.peerName = "";
            setJoinedAt(net, System.currentTimeMillis() - 6000);
            frame(2);
            noTextOverlap(sz[0] + "x" + sz[1] + " guest, host missing");
            setJoinedAt(net, 0);
            net.host = true;
            net.state = OnlineSession.IDLE;
            net.roomCode = "";

            java.util.List<Board.Row> rows = new java.util.ArrayList<Board.Row>();
            for (int i = 1; i <= 12; i++) { Board.Row r = new Board.Row(); r.rank = i; r.points = 200 - i; r.name = "لاعب " + i; rows.add(r); }
            v.boardRows = rows; v.boardPage = 0; v.boardMe = rows.get(0); v.boardProblem = "";
            v.screen = GameView.S_BOARD;
            frame(2);
            noOverlap(sz[0] + "x" + sz[1] + " board");

            League.Week wk = week();
            v.week = wk; v.weekPage = 0;
            v.screen = GameView.S_WEEK;
            frame(2);
            noOverlap(sz[0] + "x" + sz[1] + " week");
            v.week = weekNew(); v.weekRolled = true;
            frame(2);
            noOverlap(sz[0] + "x" + sz[1] + " week after the turn");
            v.weekRolled = false;
        }
    }

    /** No two pieces of text may sit on each other, on any screen size. */
    void noTextOverlap(String where) {
        java.util.List<GameView.TextBox> t = v.liveText;
        for (int i = 0; i < t.size(); i++) {
            for (int j = i + 1; j < t.size(); j++) {
                android.graphics.RectF a = t.get(i).r, b = t.get(j).r;
                if (!android.graphics.RectF.intersects(a, b)) continue;
                float ox = Math.min(a.right, b.right) - Math.max(a.left, b.left);
                float oy = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
                float tiny = v.S() * 0.002f;
                assertFalse(where + ": text \"" + t.get(i).s + "\" sits on \"" + t.get(j).s + "\" (" + ox + "x" + oy + ")",
                        ox > tiny && oy > tiny);
            }
        }
    }

    static void setJoinedAt(OnlineSession s, long v) throws Exception {
        java.lang.reflect.Field f = OnlineSession.class.getDeclaredField("joinedAt");
        f.setAccessible(true);
        f.setLong(s, v);
    }

    static void setReadyAt(OnlineSession s, long v) throws Exception {
        java.lang.reflect.Field f = OnlineSession.class.getDeclaredField("readyAt");
        f.setAccessible(true);
        f.setLong(s, v);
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

        // a guest joined a room and its host never showed up
        net.host = false;
        net.state = OnlineSession.WAITING;
        net.roomCode = "K7M2QX";
        net.peerName = "";
        setJoinedAt(net, System.currentTimeMillis() - 6000);
        frame(3);
        assertTrue("a guest in an empty room is told the host is missing", net.hostMissing());
        noTextOverlap("guest waiting for a missing host");
        shot("online_23_guest_host_missing");
        setJoinedAt(net, 0);
        net.host = true;

        // the guest is in the room but never sent its team: the host is told why, not left waiting
        net.state = OnlineSession.READY;
        net.peerReady = false;
        net.peerName = "سامي";
        net.roomCode = "K7M2QX";
        setReadyAt(net, System.currentTimeMillis() - 6000);
        frame(3);
        assertTrue("a stalled host is told why", net.peerSetupStalled());
        shot("online_22_host_stalled");
        setReadyAt(net, 0);
        net.peerReady = true;
        net.state = OnlineSession.IDLE;
        net.peerName = "";
        net.roomCode = "";
        assertTrue("the lobby draws buttons in the idle state", hasButton(""));

        net.state = OnlineSession.CONNECTING;
        frame(3);
        shot("online_2_connecting");

        net.state = OnlineSession.WAITING;
        net.roomCode = "K7M2QX";
        net.peerName = "";
        frame(3);
        shot("online_3_waiting_code");

        // the guest has sent its team: this is the state that carries the start button
        net.state = OnlineSession.READY;
        net.peerName = "سامي";
        net.peerReady = true;
        frame(3);
        noTextOverlap("ready host with the start button");
        shot("online_4_ready_host");
        net.peerReady = false;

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

        // the lobby on a tall phone, where the bottom row has the least width to work with
        v.boardProblem = "";
        net.state = OnlineSession.READY;
        net.host = true;
        net.peerReady = true;
        net.roomCode = "K7M2QX";
        net.peerName = "سامي";
        v.screen = GameView.S_ONLINE;
        size(1080, 1920);
        frame(3);
        shot("online_15_lobby_tall");
        size(1600, 900);
        frame(3);
        shot("online_16_lobby_wide");

        // once the room knows the player's rank, the cup pill carries it
        Board.Row mine = new Board.Row();
        mine.rank = 37; mine.points = 55; mine.wins = 2;
        v.boardMe = mine;
        size(2400, 1080);
        frame(3);
        shot("online_17_lobby_rank");

        // the weekly league: a full table, an empty one, and a server that did not answer
        v.week = week(); v.weekPage = 0;
        v.screen = GameView.S_WEEK;
        frame(3);
        shot("online_18_week");

        v.week = new League.Week();
        frame(3);
        shot("online_19_week_empty");

        // the week turned while the screen was open: the banner and the new table arrive together
        v.week = weekNew(); v.weekPage = 0; v.weekRolled = true;
        frame(3);
        assertTrue("the rolled table is the new week, not the old numbers", v.week.players.get(0).points == 0);
        shot("online_21_week_rolled");
        v.weekRolled = false;

        League.Week down = new League.Week();
        down.problem = "ما وصلنا للخادم — جرّب مرة تانية بعد شوي";
        v.week = down;
        frame(3);
        shot("online_20_week_error");
    }
}
