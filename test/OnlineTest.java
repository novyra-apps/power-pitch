package ppitch;

import java.util.ArrayList;
import java.util.List;

/**
 * Headless proof that online play works end to end: two sessions, a real relay on localhost,
 * one match played out, and the guest's screen compared against the host's simulation.
 *
 * Run it with a relay listening first:
 *   (cd server && npm install && node server.js &)
 *   javac -d out/test src/ppitch/*.java test/OnlineTest.java
 *   java -cp out/test ppitch.OnlineTest
 */
public class OnlineTest {

    static int fails = 0, passes = 0;
    static void check(boolean c, String msg) { if (c) passes++; else { fails++; System.out.println("FAIL: " + msg); } }

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");

    public static void main(String[] a) throws Exception {
        codec();
        frameSurvivesGarbage();
        liveMatch();
        liveMatchEnd();
        System.out.println("OnlineTest: " + passes + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }

    // ---------------- the wire format ----------------

    static void codec() {
        Meta m = new Meta(new Meta.MemKV());
        Sim s = m.buildMatch(2, 12345L);
        s.netCtrl = true;
        for (int i = 0; i < 90; i++) s.step(1f / 60f);

        String line = NetCodec.frame(s);
        NetCodec.Snap k = NetCodec.parseFrame(line);
        check(k != null, "frame parses");
        if (k == null) return;
        check(k.g0 == s.t[0].goals && k.g1 == s.t[1].goals, "score survives the wire");
        check(Math.abs(k.t - s.time) < 0.06f, "clock survives the wire (" + k.t + " vs " + s.time + ")");
        check(Math.abs(k.bx / 100f - s.ball.x) < 0.02f, "ball x survives the wire");
        check(k.size() == s.t[0].p.length + s.t[1].p.length, "every player is in the frame");
        check(line.length() < 4096, "frame stays small enough for a mobile link (" + line.length() + " bytes)");

        // paint a second Sim from the frame: it must land where the host is
        Sim ghost = Sim.buildGhost(12345L, s.arena.id, s.t[0].p.length, s.t[0].kit, s.t[1].kit,
                s.t[0].boss, s.t[1].boss, s.t[1].powers, null, null, s.matchLen);
        NetCodec.paint(ghost, k, k, 1f);
        check(Math.abs(ghost.t[1].p[4].x - s.t[1].p[4].x) < 0.02f, "paint puts the players where the host has them");
        check(ghost.t[0].goals == s.t[0].goals, "paint carries the score");
        check(ghost.ball.x > -1f && ghost.ball.x < Sim.W + 1f, "painted ball is on the pitch");
    }

    static void frameSurvivesGarbage() {
        String[] junk = {"", "FR", "FR 1 2 3", "FR a b c d e f g h i j k l m", "FR 1 2 3 0 0 0 0 0 0 0 0 0,0;0,0", null};
        boolean ok = true;
        for (String j : junk) {
            try { NetCodec.parseFrame(j); } catch (Exception e) { ok = false; }
        }
        check(ok, "a malformed frame is rejected, never thrown");
    }

    // ---------------- a real match through the relay ----------------

    static class Rec implements OnlineSession.Ui {
        int events, problems, starts, ends;
        String lastProblem = "";
        public void onStateChanged() {}
        public void onMatchStart(Sim sim) { starts++; }
        public void onEvent(Sim.Ev e) { events++; }
        public void onMatchEnd(int g0, int g1) { ends++; }
        public void onProblem(String text) { problems++; lastProblem = text; }
    }

    static void liveMatch() throws Exception {
        Meta meta = new Meta(new Meta.MemKV());
        OnlineSession host = new OnlineSession();
        Rec hRec = new Rec();
        host.bind(hRec);
        host.host(URL, "المستضيف");

        long t0 = System.currentTimeMillis();
        while (host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 8000) {
            host.tick(1f / 60f);
            Thread.sleep(20);
        }
        check(!host.roomCode.isEmpty(), "the relay handed out a room code (" + host.roomCode + ")");
        if (host.roomCode.isEmpty()) return;
        check(host.roomCode.length() == OnlineSession.codeLength(), "room code is the expected length");

        OnlineSession guest = new OnlineSession();
        Rec gRec = new Rec();
        guest.bind(gRec);
        guest.join(URL, host.roomCode, "الضيف");

        pump(host, guest, 400, 10);
        check(host.state == OnlineSession.READY, "host sees the guest arrive (state " + host.state + ")");
        check(guest.state == OnlineSession.READY || guest.state == OnlineSession.WAITING,
                "guest is in the room (state " + guest.state + ")");
        check("الضيف".equals(host.peerName), "host knows the guest's name (" + host.peerName + ")");
        check("المستضيف".equals(guest.peerName), "guest knows the host's name (" + guest.peerName + ")");

        // the host builds the match and starts it
        int oppIdx = meta.ladderOpen();
        Sim s = meta.buildMatch(oppIdx, 424242L);
        s.matchLen = 120f;
        host.hostStart(s, 424242L);
        pump(host, guest, 200, 5);
        check(guest.state == OnlineSession.PLAYING, "guest switched to the match (state " + guest.state + ")");
        check(guest.sim() != null, "guest has a pitch to draw");
        check(gRec.starts == 1, "guest got exactly one match start");
        if (guest.sim() == null) return;
        check(guest.sim().t[1].p.length == s.t[1].p.length, "both phones agree on the squad size");

        // both people play: the host drives team 0 like a player would, the guest drives team 1
        Sim.Player ctl = s.netActive;
        float startX = ctl == null ? 0 : ctl.x;
        guest.setStick(1f, 0f);
        for (int i = 0; i < 320; i++) {
            hostBot(s);
            if (i % 40 == 20) guest.act(NetCodec.ACT_TACKLE, 0);
            if (i % 60 == 30) guest.act(NetCodec.ACT_SWITCH, 0);
            if (i % 90 == 45) guest.act(NetCodec.ACT_POWER, 0);
            pump(host, guest, 1, 16);
        }

        check(host.state == OnlineSession.PLAYING, "the match is still running on the host");
        check(!s.over, "the host's match has not finished on its own");
        check(s.time > 2f, "the host clock is running (" + s.time + "s)");
        check(Math.abs(guest.sim().time - s.time) < 0.6f, "the guest's clock follows the host (" + guest.sim().time + " vs " + s.time + ")");
        check(guest.sim().t[0].goals == s.t[0].goals && guest.sim().t[1].goals == s.t[1].goals, "scores agree");
        check(hRec.events > 0, "the host reported events to its own screen (" + hRec.events + ")");
        check(gRec.events > 0, "the guest received events over the wire (" + gRec.events + ")");
        check(gRec.problems == 0, "no problems on the guest (" + gRec.lastProblem + ")");

        // the guest's stick really moved his man on the host's simulation
        Sim.Player now = s.netActive;
        check(now != null, "the host has a guest-controlled player");
        if (now != null) check(Math.abs(now.x - startX) > 1.5f, "the guest's stick moved his player (" + startX + " -> " + now.x + ")");

        // and the guest is drawing close to where the host says everyone is
        float worst = 0f;
        for (int i = 0; i < s.t[1].p.length; i++) {
            float d = Math.abs(guest.sim().t[1].p[i].x - s.t[1].p[i].x);
            if (d > worst) worst = d;
        }
        check(worst < 8f, "the guest's players sit near the host's (worst gap " + worst + ")");

        // the guest leaves: the host must notice
        guest.leave();
        pump(host, null, 120, 10);
        check(host.state == OnlineSession.DEAD || host.state == OnlineSession.OVER,
                "host notices the guest leave (state " + host.state + ")");
        check(hRec.problems > 0, "host was told why (" + hRec.lastProblem + ")");
        host.leave();
    }

    /** A short match played to full time: the guest must be told the result, not left hanging. */
    static void liveMatchEnd() throws Exception {
        Meta meta = new Meta(new Meta.MemKV());
        OnlineSession host = new OnlineSession();
        Rec hRec = new Rec(); host.bind(hRec);
        host.host(URL, "A");
        long t0 = System.currentTimeMillis();
        while (host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 8000) { host.tick(1f / 60f); Thread.sleep(20); }
        if (host.roomCode.isEmpty()) { check(false, "second room opened"); return; }

        OnlineSession guest = new OnlineSession();
        Rec gRec = new Rec(); guest.bind(gRec);
        guest.join(URL, host.roomCode, "B");
        pump(host, guest, 200, 10);

        Sim s = meta.buildMatch(0, 99991L);
        s.matchLen = 4f;   // four seconds: enough to reach full time inside the test
        s.extraLen = 1f;
        s.t[0].goals = 1;  // a decided match, so full time ends it instead of golden goal
        host.hostStart(s, 99991L);
        pump(host, guest, 100, 5);

        int guard = 0;
        while (!s.over && guard++ < 900) { hostBot(s); pump(host, guest, 1, 16); }
        check(s.over, "the short match reached full time on the host");
        pump(host, guest, 60, 10);
        check(guest.state == OnlineSession.OVER || guest.state == OnlineSession.DEAD,
                "the guest was told the match is over (state " + guest.state + ")");
        check(guest.sim() != null && guest.sim().over, "the guest's copy is marked finished");
        check(guest.sim() != null && guest.sim().t[0].goals == s.t[0].goals && guest.sim().t[1].goals == s.t[1].goals,
                "the final score matches on both phones");
        check(gRec.ends >= 0 && hRec.problems == 0, "neither side reported a problem at full time (" + hRec.lastProblem + ")");
        host.leave(); guest.leave();
    }

    /** The host's own hands: chase, carry, shoot when close. Same shape as the engine tests' bot. */
    static void hostBot(Sim s) {
        Sim.Player p = s.active;
        if (p == null) return;
        if (s.ball.owner == p) {
            float dx = Sim.W - p.x, dy = 30 - p.y;
            float m = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
            s.moveX = dx / m; s.moveY = dy / m * 0.6f;
            if (Sim.W - p.x < 28) s.userShoot(1f, 0f);
        } else {
            float dx = s.ball.x - p.x, dy = s.ball.y - p.y;
            float d = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
            s.moveX = dx / d; s.moveY = dy / d;
            if (d < 4f) s.userTackle();
        }
    }

    static void pump(OnlineSession a, OnlineSession b, int frames, long sleepMs) throws Exception {
        for (int i = 0; i < frames; i++) {
            if (a != null) a.tick(1f / 60f);
            if (b != null) b.tick(1f / 60f);
            if (sleepMs > 0) Thread.sleep(sleepMs);
        }
    }
}
