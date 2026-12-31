package ppitch;

/**
 * Headless proof that online play works end to end: two sessions, a real relay, one match played
 * out, the two phones' fingerprints compared, and a tampered phone caught and voided.
 *
 *   node server/server.js &
 *   java -cp out/test -Drelay=ws://127.0.0.1:8080/ws ppitch.OnlineTest
 */
public class OnlineTest {

    static int fails = 0, passes = 0;
    static void check(boolean c, String msg) { if (c) passes++; else { fails++; System.out.println("FAIL: " + msg); } }

    static final String URL = System.getProperty("relay", "ws://127.0.0.1:8080/ws");

    public static void main(String[] a) throws Exception {
        codec();
        inputSignSurvives();
        frameSurvivesGarbage();
        teamSetupSurvivesTheWire();
        liveMatch();
        liveVoid();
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

        String line = NetCodec.frame(s, 1234);
        NetCodec.Snap k = NetCodec.parseFrame(line);
        check(k != null, "frame parses");
        if (k == null) return;
        check(k.tick == 1234, "the frame carries its tick");
        check(k.g0 == s.t[0].goals && k.g1 == s.t[1].goals, "score survives the wire");
        check(Math.abs(k.t - s.time) < 0.06f, "clock survives the wire");
        check(Math.abs(k.bx / 100f - s.ball.x) < 0.02f, "ball x survives the wire");
        check(k.size() == s.t[0].p.length + s.t[1].p.length, "every player is in the frame");
        check(line.length() < 4096, "frame stays small enough for a mobile link (" + line.length() + " bytes)");

        Sim ghost = Sim.buildGhost(12345L, s.arena.id, s.t[0].p.length, s.t[0].kit, s.t[1].kit,
                s.t[0].boss, s.t[1].boss, s.t[1].powers, null, null, s.matchLen);
        NetCodec.paint(ghost, k, k, 1f);
        check(Math.abs(ghost.t[1].p[4].x - s.t[1].p[4].x) < 0.02f, "paint puts the players where the host has them");
        check(ghost.t[0].goals == s.t[0].goals, "paint carries the score");
    }

    /** A stick pushed left must arrive left: the sign has to survive the wire. */
    static void inputSignSurvives() {
        check("-0.87".equals(OnlineSession.round2(-0.87f)), "a negative stick keeps its sign (" + OnlineSession.round2(-0.87f) + ")");
        check("0.87".equals(OnlineSession.round2(0.87f)), "a positive stick keeps its sign (" + OnlineSession.round2(0.87f) + ")");
        check("0.50".equals(OnlineSession.round2(0.5f)), "a short decimal is padded (" + OnlineSession.round2(0.5f) + ")");
        check("-0.05".equals(OnlineSession.round2(-0.05f)), "a small negative keeps its sign (" + OnlineSession.round2(-0.05f) + ")");
        check("0.00".equals(OnlineSession.round2(0f)), "a still stick is zero (" + OnlineSession.round2(0f) + ")");
        check(Float.parseFloat(OnlineSession.round2(-0.87f)) == OnlineSession.round2f(-0.87f), "the wire value is the stepped value");
        check(OnlineSession.round2f(0.8734f) == Float.parseFloat(OnlineSession.round2(0.8734f)), "rounding matches the wire for a long decimal");
    }

    static void frameSurvivesGarbage() {
        String[] junk = {"", "FR", "FR 1 2 3", "FR a b c d e f g h i j k l m n", "FR 1 2 3 0 0 0 0 0 0 0 0 0 0,0;0,0", null};
        boolean ok = true;
        for (String j : junk) {
            try { NetCodec.parseFrame(j); } catch (Exception e) { ok = false; }
        }
        check(ok, "a malformed frame is rejected, never thrown");
    }

    /** The squad a phone sends must rebuild into exactly the same eleven on the other side. */
    static void teamSetupSurvivesTheWire() {
        Meta a = new Meta(new Meta.MemKV());
        a.kv.put("sqn", 8);
        a.kv.put("form", 2);
        a.kv.put("kitSel", 3);
        Sim mine = new Sim(7L, Sim.Arena.of(0));
        a.buildMyTeam(mine, 0);
        NetCodec.TeamSetup k = NetCodec.fromSim(mine, 0);
        String wire = NetCodec.encodeTeam(k);
        NetCodec.TeamSetup back = NetCodec.decodeTeam(wire);
        check(back != null, "a squad survives the wire");
        if (back == null) return;
        check(back.n == 8, "squad size survives");
        check(back.kit == 3, "kit survives");
        check(back.form == 2, "shape survives");
        Sim theirs = new Sim(7L, Sim.Arena.of(0));
        NetCodec.applyTeam(theirs, 1, back);
        boolean same = theirs.t[1].p.length == mine.t[0].p.length;
        for (int i = 0; same && i < mine.t[0].p.length; i++) {
            Sim.Player x = mine.t[0].p[i], y = theirs.t[1].p[i];
            if (x.role != y.role || Math.abs(x.spd - y.spd) > 0.001f || !x.name.equals(y.name)) same = false;
        }
        check(same, "the rebuilt squad has the same players, roles, names and strength");
        check(wire.length() < 700, "a squad fits in one message (" + wire.length() + " bytes)");
    }

    // ---------------- live matches ----------------

    static class Rec implements OnlineSession.Ui {
        int events, problems, starts, ends;
        String lastProblem = "";
        public void onStateChanged() {}
        public void onMatchStart(Sim sim) { starts++; }
        public void onEvent(Sim.Ev e) { events++; }
        public void onMatchEnd(int g0, int g1) { ends++; }
        public void onProblem(String text) { problems++; lastProblem = text; }
    }

    static class Pair {
        Meta meta = new Meta(new Meta.MemKV());
        Meta metaB = new Meta(new Meta.MemKV());   // the guest is a second phone, with its own device id
        OnlineSession host = new OnlineSession();
        OnlineSession guest = new OnlineSession();
        Rec hRec = new Rec(), gRec = new Rec();
        String code;
    }

    /** Opens a room, joins it, and gets both sides to READY with their squads exchanged. */
    static Pair ready() throws Exception {
        Pair p = new Pair();
        p.host.bind(p.hRec, p.meta);
        p.host.host(URL, "المستضيف");
        long t0 = System.currentTimeMillis();
        while (p.host.roomCode.isEmpty() && System.currentTimeMillis() - t0 < 15000) { p.host.tick(1f / 60f); Thread.sleep(20); }
        check(!p.host.roomCode.isEmpty(), "the relay handed out a room code (" + p.host.roomCode + ")");
        if (p.host.roomCode.isEmpty()) return null;
        p.code = p.host.roomCode;

        p.guest.bind(p.gRec, p.metaB);
        p.guest.join(URL, p.code, "الضيف");
        pump(p.host, p.guest, 400, 10);
        check(p.host.state == OnlineSession.READY, "host sees the guest arrive");
        check(p.host.peerReady, "host received the guest's squad");
        check("الضيف".equals(p.host.peerName), "host knows the guest's name");
        check("المستضيف".equals(p.guest.peerName), "guest knows the host's name");
        return p;
    }

    static void liveMatch() throws Exception {
        Pair p = ready();
        if (p == null) return;
        p.host.hostStart();
        pump(p.host, p.guest, 200, 5);
        check(p.guest.state == OnlineSession.PLAYING, "guest switched to the match (state " + p.guest.state + ")");
        check(p.guest.sim() != null && p.guest.shadow() != null, "guest has a picture and a referee");
        Sim s = p.host.sim();
        check(s != null, "host has a match");
        if (s == null) return;
        check(Math.abs(s.t[0].p.length - p.guest.shadow().t[0].p.length) < 0.001f, "both phones line up the same squads");

        Sim.Player ctl = s.netActive;
        float startX = ctl == null ? 0 : ctl.x;
        p.guest.setStick(1f, 0f);
        for (int i = 0; i < 340; i++) {
            hostBot(s);
            if (i % 40 == 20) p.guest.act(NetCodec.ACT_TACKLE, 0);
            if (i % 60 == 30) p.guest.act(NetCodec.ACT_SWITCH, 0);
            if (i % 90 == 45) p.guest.act(NetCodec.ACT_POWER, 0);
            pump(p.host, p.guest, 1, 12);
        }

        check(p.host.state == OnlineSession.PLAYING, "the match is still running on the host (state " + p.host.state + " hostWhy=" + p.host.problem + " guestWhy=" + p.guest.problem + ")");
        check(s.time > 3f, "the host clock is running (" + s.time + "s)");
        check(Math.abs(p.guest.sim().time - s.time) < 0.6f, "the guest's picture follows the host's clock");
        check(p.guest.sim().t[0].goals == s.t[0].goals && p.guest.sim().t[1].goals == s.t[1].goals, "scores agree");
        check(p.hRec.events > 0, "the host reported events to its own screen (" + p.hRec.events + ")");
        check(p.gRec.events > 0, "the guest received events over the wire (" + p.gRec.events + ")");
        check(p.hRec.problems == 0 && p.gRec.problems == 0, "no problems on either side (host=" + p.host.problem + " guest=" + p.guest.problem + ")");
        check(p.host.verified() && p.guest.verified(), "the two phones' fingerprints agreed (host=" + p.host.problem + " guest=" + p.guest.problem + " shadow=" + p.guest.shadow().time + " vs " + s.time + ")");
        check(Math.abs(p.guest.shadow().time - s.time) < 1.5f, "the referee is within a second of the host (" + p.guest.shadow().time + " vs " + s.time + ")");

        Sim.Player now = s.netActive;
        if (now != null) check(Math.abs(now.x - startX) > 1.5f, "the guest's stick moved his player (" + startX + " -> " + now.x + ")");

        float worst = 0f;
        for (int i = 0; i < s.t[1].p.length; i++) worst = Math.max(worst, Math.abs(p.guest.sim().t[1].p[i].x - s.t[1].p[i].x));
        check(worst < 8f, "the guest's picture sits near the host's (worst gap " + worst + ")");

        p.guest.leave();
        pump(p.host, null, 120, 10);
        check(p.host.state == OnlineSession.VOID || p.host.state == OnlineSession.DEAD || p.host.state == OnlineSession.OVER,
                "host notices the guest leave (state " + p.host.state + ")");
        p.host.leave();
    }

    /** A phone that changes its own copy must not be able to keep the match alive. */
    static void liveVoid() throws Exception {
        Pair p = ready();
        if (p == null) return;
        p.host.hostStart();
        pump(p.host, p.guest, 120, 5);
        if (p.guest.shadow() == null) { check(false, "the referee exists for the void test"); return; }
        p.guest.setStick(0.2f, 0f);
        for (int i = 0; i < 90; i++) { hostBot(p.host.sim()); pump(p.host, p.guest, 1, 10); }
        check(p.guest.state == OnlineSession.PLAYING && p.host.state == OnlineSession.PLAYING, "the honest match is running before the tamper");

        p.guest.shadow().t[1].goals += 1;   // the guest quietly rewrites its own copy
        int guard = 0;
        while (guard++ < 260 && p.guest.state != OnlineSession.VOID) { hostBot(p.host.sim()); pump(p.host, p.guest, 1, 10); }
        check(p.guest.state == OnlineSession.VOID, "the tampered phone is caught (state " + p.guest.state + ")");
        check(p.guest.verified() == false, "and its match no longer counts as verified");
        pump(p.host, null, 120, 10);
        check(p.host.state == OnlineSession.VOID, "the host voids it too (state " + p.host.state + ")");
        p.host.leave(); p.guest.leave();
    }

    /** Full time must reach both phones. */
    static void liveMatchEnd() throws Exception {
        Pair p = ready();
        if (p == null) return;
        p.host.hostStart();
        pump(p.host, p.guest, 120, 5);
        Sim s = p.host.sim();
        if (s == null) { check(false, "host match exists"); return; }
        p.guest.setStick(0f, 0f);
        for (int i = 0; i < 60; i++) { hostBot(s); pump(p.host, p.guest, 1, 10); }
        // jump the host to the last second with a decided score, so full time is a few ticks away
        s.t[0].goals = 2; s.t[1].goals = 1;
        // a real match has already played its half-time break by now; jump the clock the way it would be
        s.halfSent = true; s.pause = 0f; s.kickoffPause = false;
        s.time = s.matchLen - 0.02f;
        int guard = 0;
        while (guard++ < 120 && p.host.state == OnlineSession.PLAYING) pump(p.host, p.guest, 1, 10);
        check(p.host.state == OnlineSession.OVER, "the host reached full time (state " + p.host.state + ")");
        pump(p.host, p.guest, 60, 10);
        check(p.guest.state == OnlineSession.OVER, "the guest was told the match is over (state " + p.guest.state + ")");
        pump(p.host, p.guest, 40, 10);
        check(p.host.pointsKnown, "the winner was paid (note: " + p.host.pointsNote + ")");
        check(p.host.pointsDelta == 25, "a win is +25 (" + p.host.pointsDelta + ")");
        check(p.guest.pointsKnown, "the loser was counted too (note: " + p.guest.pointsNote + ")");
        check(p.guest.pointsDelta == -15, "a loss is -15 (" + p.guest.pointsDelta + ")");
        check(p.guest.pointsTotal >= 0, "the total never goes below zero (" + p.guest.pointsTotal + ")");
        check(p.guest.sim() != null && p.guest.sim().over, "the guest's picture is marked finished");
        check(p.guest.sim() != null && p.guest.sim().t[0].goals == 2 && p.guest.sim().t[1].goals == 1, "the final score reached the guest");
        p.host.leave(); p.guest.leave();
    }

    /** The host's own hands: chase, carry, shoot when close. */
    static void hostBot(Sim s) {
        if (s == null) return;
        Sim.Player p = s.active;
        if (p == null) return;
        if (s.ball.owner == p) {
            float dx = Sim.W - p.x, dy = 30 - p.y;
            float m = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
            s.moveX = dx / m; s.moveY = dy / m * 0.6f;
        } else {
            float dx = s.ball.x - p.x, dy = s.ball.y - p.y;
            float d = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
            s.moveX = dx / d; s.moveY = dy / d;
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
